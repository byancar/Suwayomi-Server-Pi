# Optional grid cover previews

Use the WebUI build from perf/grid-cover-previews with this overlay.
Start from the orangepi directory after Suwayomi has populated the
downloads/thumbnails directory. Set DOWNLOADS_DIR to the host downloads
directory if it differs from the default.

```sh
docker compose -f compose.yaml -f compose.previews.yaml up -d --build --no-deps previews preview-edge
```

Open http://127.0.0.1:4568 on the host or use an SSH tunnel. Keep the
existing authentication and TLS boundary in front of this loopback listener.
The normal port remains available. To remove only the optional services run

```sh
docker compose -f compose.yaml -f compose.previews.yaml rm -sf previews preview-edge
```

The worker scans read-only thumbnails once a minute after each pass.
It holds up to 48 MiB of encoded previews in RAM and rebuilds on restart.
Only smaller static WebP results are kept. Images over 8 MiB or 12 MP,
animated images and images with embedded color profiles use the original.
Requests with preview=320 use the derivative only after the server supplies
matching bytes with the caller's credentials. A failed lookup can cause a
second GET. The gateway does not cache authorization or expose the cache.
Use same-origin cookie or Authorization authentication.

Check the grid in browser network tools for image/webp and compare bytes
with port 4567. This targets client transfer size. The original still crosses
the Docker network and startup queries are unchanged. Measure latency and
memory on your library before enabling it for regular use.

Run python -B -m unittest -v here with the Dockerfile's Pillow version.
