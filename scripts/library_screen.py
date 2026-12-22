"""Measure navigation to a clickable library card in a fresh browser context."""
import argparse
from pathlib import Path
import json
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright

parser = argparse.ArgumentParser()
parser.add_argument("url", help="Library URL of the isolated replica")
parser.add_argument("--selector", default='a[href*="/manga/"]:visible')
parser.add_argument("--channel")
parser.add_argument("--assets", type=Path)
parser.add_argument("--runs", type=int, default=3)
args = parser.parse_args()
origin = urlsplit(args.url).netloc
with sync_playwright() as playwright:
    browser = playwright.chromium.launch(channel=args.channel)
    for i in range(args.runs):
        context = browser.new_context(service_workers="block")
        def serve(route):
            url = urlsplit(route.request.url)
            if url.netloc != origin:
                return route.abort()
            if args.assets and not url.path.startswith("/api/"):
                path = (args.assets / url.path.lstrip("/")).resolve()
                if path.is_relative_to(args.assets.resolve()) and path.is_file():
                    return route.fulfill(path=path)
                if route.request.is_navigation_request():
                    return route.fulfill(path=args.assets / "index.html")
            return route.continue_()

        context.route("**/*", serve)
        page = context.new_page()
        page.set_default_timeout(90000)
        page.goto(args.url, wait_until="domcontentloaded")
        page.locator(args.selector).first.click(trial=True)
        print(json.dumps({"run": i + 1, "usable_ms": page.evaluate("performance.now()")}))
        context.close()
    browser.close()
