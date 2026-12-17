'''Disposable loopback-only experiment. Never proxy authenticated production traffic.'''
import io
import json
import random
import re
import resource
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from PIL import Image, ImageOps
from browser import chromium

ROOT = Path('/fixtures')
API = 'http://127.0.0.1:4567'
Image.MAX_IMAGE_PIXELS = 20_000_000


def fetch(path):
    with urllib.request.urlopen(API + path, timeout=20) as response:
        data = response.read(16 * 1024**2 + 1)
        if len(data) > 16 * 1024**2 or response.status != 200:
            raise ValueError('Invalid fixture response')
        return data, response.headers.get_content_type()


def select():
    routes = json.loads((ROOT / 'routes.json').read_text())
    pages = []
    for path, name in routes:
        if not re.fullmatch(r'/api/v1/manga/\d+/chapter/\d+/page/\d+', path):
            raise ValueError('Invalid route')
        file = (ROOT / name).resolve()
        if not file.is_relative_to(ROOT) or fetch(path)[0] != file.read_bytes():
            raise ValueError('Page mismatch')
        pages.append(path)
    covers = []
    files = sorted((ROOT / 'thumbnails').iterdir())
    random.Random(4107).shuffle(files)
    rejected = 0
    for file in files:
        if not file.stem.isdigit() or file.is_symlink() or file.suffix.lower() not in {'.jpg', '.webp', '.png'}:
            continue
        path = f'/api/v1/manga/{file.stem}/thumbnail'
        try:
            if fetch(path)[0] != file.read_bytes():
                rejected += 1
                continue
        except OSError:
            rejected += 1
            continue
        covers.append(path)
        if len(covers) == 24:
            break
    if len(covers) != 24 or not pages:
        raise ValueError('Insufficient verified fixtures')
    print(json.dumps(dict(verified_pages=len(pages), verified_covers=len(covers), rejected=rejected)), flush=True)
    return covers, pages


def resize(data, mime, width):
    with Image.open(io.BytesIO(data)) as im:
        if im.width <= width or getattr(im, 'is_animated', False):
            return data, mime
        oriented = ImageOps.exif_transpose(im)
        oriented.thumbnail((width, oriented.height), Image.Resampling.LANCZOS)
        out = io.BytesIO()
        oriented.save(out, format='WEBP', quality=82, method=2)
        if out.tell() >= len(data):
            return data, mime
        return out.getvalue(), 'image/webp'


class Gallery:
    def __init__(self, routes, width, cache):
        self.routes = routes
        self.width = width
        self.cache = {} if cache else None
        self.cpu = []
        self.source_bytes = []
        self.lock = threading.Lock()

    def get(self, profile, index):
        key = profile, index
        if self.cache is not None and key in self.cache:
            return self.cache[key]
        original = fetch(self.routes[index])
        self.source_bytes.append(len(original[0]))
        result = original
        if self.width:
            with self.lock:
                start = time.process_time()
                result = resize(*original, self.width)
                self.cpu.append((time.process_time() - start) * 1000)
        if self.cache is not None:
            self.cache[key] = result
        return result


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        if self.path == '/':
            body, mime = b'<!doctype html><body></body>', 'text/html'
        else:
            match = re.fullmatch(r'/sample/(a|b)/(\d+)', self.path.split('?')[0])
            if not match or int(match[2]) >= len(self.server.gallery.routes):
                return self.send_error(404)
            try:
                body, mime = self.server.gallery.get(match[1], int(match[2]))
            except Exception:
                return self.send_error(502)
        self.send_response(200)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'private, no-store')
        self.end_headers()
        self.wfile.write(body)


MEASURE = '''
const [n,step,done]=arguments;
(async()=>{
  document.body.replaceChildren();
  performance.clearResourceTimings();
  const times=[], start=performance.now();
  for(let i=0;i<n;i+=step){
    await Promise.all(Array.from({length:Math.min(n-i,step)},async(_,offset)=>{
      const img=new Image();
      img.width=180;
      img.src='/sample/a/'+(i+offset)+'?run='+performance.now();
      if (step === 1) document.body.replaceChildren();
      document.body.append(img);
      await img.decode();
      times.push(performance.now()-start);
    }));
  }
  await new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(r)));
  const entries=performance.getEntriesByType('resource').filter(e=>e.name.includes('/sample/'));
  const ms=entries.map(e=>e.duration).sort((a,b)=>a-b);
  done({count:entries.length,bytes:entries.reduce((v,e)=>v+e.encodedBodySize,0),
        first:Math.round(times[0]),paint:Math.round(performance.now()-start),
        p95:Math.round(ms[Math.ceil(.95*ms.length)-1])});
})().catch(()=>done({error:true}));
'''


def measure(browser, server, name, routes, width=0, cache=False, visible=None):
    gallery = server.gallery = Gallery(routes, width, cache)
    n = visible or len(routes)
    for run in range(2):
        gallery.cpu.clear()
        gallery.source_bytes.clear()
        start = time.process_time()
        result = browser.execute_async_script(MEASURE, n, 1 if name == 'reader' else n)
        if result.get('count') != n or not result['bytes']:
            raise ValueError(f'Image load failed: {name}, run={run}, {result}, origin={len(gallery.source_bytes)}')
        print(json.dumps(dict(case=name, run=run, **result, upstream=len(gallery.source_bytes),
                              source_bytes=sum(gallery.source_bytes), resize_ms=round(sum(gallery.cpu)),
                              proxy_cpu_ms=round(1000*(time.process_time()-start)),
                              peak_kib=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss)), flush=True)
    if cache:
        gallery.get('b', 0)
        if len(gallery.source_bytes) != 1:
            raise ValueError('Profile isolation failure')


if __name__ == '__main__':
    covers, pages = select()
    ThreadingHTTPServer.request_queue_size = 64
    with ThreadingHTTPServer(('127.0.0.1', 0), Handler) as server, chromium() as browser:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        browser.set_script_timeout(100)
        browser.get('http://127.0.0.1:%d/' % server.server_port)
        measure(browser, server, 'reader', pages)
        measure(browser, server, 'eager', covers)
        measure(browser, server, 'visible', covers, visible=12)
        measure(browser, server, 'cache', covers, cache=True)
        for width in (320, 480):
            measure(browser, server, str(width), covers, width=width, cache=True)
        server.shutdown()
