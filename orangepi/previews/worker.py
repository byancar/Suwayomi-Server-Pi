import hashlib
import io
import logging
import re
import threading
import time
from http.client import HTTPConnection, HTTPException
from pathlib import Path

from PIL import Image, ImageOps

LIMIT = 8 << 20
Image.MAX_IMAGE_PIXELS = 12_000_000
cache = {}


def preview(data):
    with Image.open(io.BytesIO(data), formats=("JPEG", "PNG", "WEBP")) as image:
        if (image.width <= 320 or image.width * image.height > Image.MAX_IMAGE_PIXELS
                or getattr(image, "is_animated", False) or image.info.get("icc_profile")):
            return None
        image = ImageOps.exif_transpose(image)
        if image.width <= 320 or image.height > image.width * 5:
            return None
        image = image.convert("RGBA" if image.has_transparency_data else "RGB")
        image.thumbnail((320, 1600), Image.Resampling.LANCZOS)
        output = io.BytesIO()
        image.save(output, "WEBP", quality=82, method=2)
        return output.getvalue() if output.tell() < len(data) else None


def scan(folder, previous):
    current = {}
    total = 0
    for path in folder.iterdir():
        if not re.fullmatch(r"\d+(?:\.(?:jpg|jpeg|webp|png))?", path.name, re.I):
            continue
        try:
            if path.is_symlink() or not path.is_file():
                continue
            stat = path.stat()
            if not 0 < stat.st_size <= LIMIT:
                continue
            key = (path, stat.st_mtime_ns, stat.st_size, stat.st_ino)
            if key in previous:
                entry = previous[key]
            else:
                with path.open("rb") as source:
                    data = source.read(LIMIT + 1)
                if len(data) != stat.st_size:
                    continue
                entry = hashlib.sha256(data).digest(), preview(data)
                time.sleep(0.05)
            digest, result = entry
            if result:
                total += len(result)
                if total > 48 << 20:
                    break
                cache[digest] = result
            current[key] = entry
        except Exception:
            logging.warning("Skipping unreadable cover")
    for digest in cache.keys() - {item[0] for item in current.values()}:
        cache.pop(digest, None)
    return current


def generate():
    previous = {}
    while True:
        try:
            previous = scan(Path("/covers"), previous)
        except OSError:
            logging.warning("Cover directory unavailable")
        time.sleep(60)


def application(env, start):
    def fallback():
        # The edge retries the unmodified request against Suwayomi.
        start("502 Bad Gateway", [])
        return []

    path = env["PATH_INFO"]
    if not cache or not re.fullmatch(r"/api/v1/manga/[0-9]+/thumbnail", path):
        return fallback()
    conn = HTTPConnection("suwayomi", 4567, timeout=10)
    try:
        headers = {name: env["HTTP_" + name.upper()] for name in ("Authorization", "Cookie", "Host")
                   if "HTTP_" + name.upper() in env}
        conn.request("GET", path + "?" + env["QUERY_STRING"], headers=headers)
        response = conn.getresponse()
        mime = response.getheader("Content-Type", "").split(";")[0].lower()
        if (response.status != 200 or mime not in ("image/jpeg", "image/png", "image/webp")
                or response.getheader("Set-Cookie") or response.getheader("Content-Encoding")):
            return fallback()
        data = response.read(LIMIT + 1)
        if len(data) > LIMIT:
            return fallback()
        result = cache.get(hashlib.sha256(data).digest())
        start("200 OK", [("Content-Type", "image/webp" if result else mime),
                         ("Cache-Control", "private, no-store"),
                         ("X-Content-Type-Options", "nosniff")])
        return [result or data]
    except (OSError, HTTPException, ValueError):
        return fallback()
    finally:
        conn.close()


if __name__ == "__main__":
    from waitress import serve

    threading.Thread(target=generate, daemon=True).start()
    serve(application, listen="*:8080", threads=3)
