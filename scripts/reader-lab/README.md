# Reader and cover benchmark on Orange Pi

The experiment runs outside Suwayomi. It needs no change to the server, WebUI, extension API, database schema or production configuration. It does not install a proxy or resize the user's downloads.

## Decision

Keep the existing reader and lazy loading. Investigate the time before the WebUI requests covers, starting with the first GraphQL request, library index, grid and rendering between those events. Precomputed 320 px previews merit a separate test on a bandwidth-limited client. Avoid synchronous conversion on the first request.

The original flow returned the 36 sampled pages and 24 covers byte for byte. We found no evidence that server-side image conversion was the CPU bottleneck in that flow. The resizing cost below belongs to the experimental gallery. We did not introduce a Rust process. That would require an additional ARM64 build, codec updates, packaging, health checks and memory accounting. Revisit only after measuring an actual CPU-bound conversion workload. Include the original upload, temporary file I/O, response transfer and both processes' peak memory in any comparison through Suwayomi's HTTP conversion option.

## Reproduce

Use a Linux ARM64 Docker host with Python 3.10+, Bash and JDK 21. The server image must support the Orange Pi startup script, curl and a JAR mounted at /opt/server.jar. The browser image must include Python, Selenium, Chromium and a matching chromedriver under /usr/bin. Use trusted images already on the host. For the recorded run the browser image used Python 3.11, Selenium 4.51, Chromium 156 and Pillow 12.2. Pillow can be supplied as an extracted ARM64 wheel via PILLOW_DIR. With no local JDK, compile CoverQueries.java with javac --release 21 on another host and place the class next to run.sh.

Use absolute paths, a private scratch volume with sufficient free space and an offline H2 snapshot from the same library as the downloads. The runner copies database.mv.db and settings/migrations.xml. Supply a trusted static WebUI build with a revision file. The benchmark expects anonymous access in the isolated replica and an existing library with downloaded chapters. Never point it at an active database. Only local filesystem copies enter the containers. The server uses Docker network none, and the disposable headless browser shares only that network namespace. Chromium runs without its internal sandbox here, so use only trusted offline fixtures. Do not expose either container.

```bash
export SERVER_IMAGE=your-local-orange-pi-image
export BROWSER_IMAGE=your-local-chromium-image
export SERVER_JAR=/path/to/server.jar
export SNAPSHOT=/path/to/offline-backup
export DOWNLOADS=/path/to/downloads
export WEBUI=/path/to/webUI
export TMPDIR=/path/to/private-scratch
bash scripts/reader-lab/run.sh
```

The runner uses temporary copies, stops the server before the read-only SQL test and removes the container and temporary directory on exit. If forcibly interrupted, check for the matching reader container and suwayomi-reader temporary directory. Keep raw logs and manifests private. Run the unit tests in the browser environment with `python3 -B scripts/reader-lab/test_gallery.py -v`.

## Measurements

December 17, 2026, Orange Pi 4 Pro, NVMe, release/orangepi at ecf6f93b, WebUI-Pi 737f9d75, H2 backup from December 14. The server used two CPUs, a 1,350 MiB container, 768 MiB heap and library instrumentation. KCEF was disabled. The client container shared one CPU and 680 MiB between Chromium and the test proxy. This is a constrained local browser, with no WAN or Wi-Fi latency. Server memory snapshots before the two scenarios were approximately 513 and 511 MiB. Swap snapshots were 0 and 2.9 MiB.

### Real WebUI

| Event from navigation start | First visit | Repeat |
|---|---:|---:|
| First cover request | 25,195 ms | 12,978 ms |
| First visible card image load | 26,292 ms | 13,065 ms |
| Grid GraphQL duration | 6,876 ms | 2,779 ms |
| Cover cache hits observed by Chromium | 0/8 | 8/8 |

Both visits recorded 16 GraphQL resource entries, 12 card links and eight visible cover loads. No repeated cover URLs or offscreen cover loads were observed before the sampling cutoff three seconds after the first visible load. An earlier run also spent over 95% of the first-cover wait before requesting a cover. First load measures a DOM event, not a complete paint or interactivity. The WebUI byte counters returned zero even on the first visit, so only use the controlled gallery for byte comparisons.

### Isolated gallery and reader

The gallery is an external test page, separate from the WebUI. It fetches originals through Suwayomi's HTTP API, verifies them against fixtures before timing and uses fresh browser URLs with no-store on each pass. The API and filesystem may already be warm. The reader decodes one page at a time. Cover requests start together. Completion includes decoding and two animation frames. Times are observations from one complete run in fixed order, not production forecasts.

| Scenario | First / repeat completion (ms) | HTTP body bytes per pass | First / repeat server fetches |
|---|---:|---:|---:|
| 36 original pages | 12,835 / 10,081 | 38,163,256 | 36 / 36 |
| 24 original covers | 3,776 / 3,991 | 12,534,846 | 24 / 24 |
| First 12 covers only | 2,002 / 2,379 | 3,932,995 | 12 / 12 |
| Original covers with external cache | 4,421 / 5,777 | 12,534,846 | 24 / 0 |
| WebP up to 320 px, cached | 4,620 / 1,049 | 716,904 | 24 / 0 |
| WebP up to 480 px, cached | 4,979 / 1,717 | 1,191,860 | 24 / 0 |

The original reader's first decoded page took 780 and 155 ms. HTTP p95 was 293 and 167 ms. The gallery's 320 px option reduced response bytes by 94.3% but still fetched all 12.53 MB from the server on the first pass. The 480 px reduction was 90.5%. Conversion used roughly three CPU seconds per first pass at either size. Peak proxy process RSS reached 35.6 MiB before conversion, 238.3 MiB through 320 px and 328.0 MiB through 480 px. These are cumulative high-water marks, not independent per-size memory estimates. No browser or JVM memory is included in that RSS.

The in-memory cache uses simulated profiles and checks that a second profile causes a fresh upstream request. It has no authentication or production invalidation policy. The reader never resizes pages. The gallery avoids enlarging small covers, skips animated inputs and keeps the original when WebP increases size. Visual quality and production authorization require separate validation before adoption.

### Cover SQL

CoverQueries runs two representative prepared statements directly on the stopped replica using 120 library IDs, one warm-up pass and five measured passes. Membership lookup had a median of 126.8 µs and p95 of 286.4 µs. Source and thumbnail timestamp lookup had a median of 58.3 µs and p95 of 648.0 µs. These 600 samples per statement exclude ORM work, connection waits, HTTP and stale cover refreshes. Do not attribute the time before the first cover request to these statements.

The original upstream and the Pi fork shared the same page conversion, thumbnail and archive provider implementations at the inspected revisions. The run exercised the Pi JAR, not a second upstream binary. No changes to the core are required to remove this lab.
