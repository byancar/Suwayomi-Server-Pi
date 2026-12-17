#!/usr/bin/env bash
# Run on the ARM64 host. Supply only trusted offline inputs.
set -euo pipefail
umask 077
: "${SERVER_IMAGE:?Orange Pi image with /opt/start.sh}"
: "${BROWSER_IMAGE:?ARM64 image with Chromium, chromedriver, selenium and Pillow}"
: "${SERVER_JAR:?Matching Java 21 server JAR}"
: "${SNAPSHOT:?Stopped H2 backup directory}"
: "${DOWNLOADS:?Local downloads directory}"
: "${WEBUI:?Built WebUI directory with revision}"
lab=$(cd -- "$(dirname -- "$0")" && pwd)
work=$(mktemp -d "${TMPDIR:-/tmp}/suwayomi-reader.XXXXXXXX")
name="reader-${work##*.}"
id="$(id -u):$(id -g)"
cleanup() {
    if [[ -n ${container:-} ]]; then
        docker rm -f "$container" >/dev/null || return 1
    fi
    [[ "$work" == */suwayomi-reader.???????? ]] && rm -rf -- "$work"
}
trap cleanup EXIT
mkdir -p "$work/data/settings" "$work/classes"
cp "$SNAPSHOT/database.mv.db" "$work/data/"
cp "$SNAPSHOT/settings/migrations.xml" "$work/data/settings/"
cp -r "$WEBUI" "$work/data/webUI"
test -f "$work/data/webUI/revision"
jar=(-v "$SERVER_JAR:/opt/server.jar:ro")
if [[ -f "$lab/CoverQueries.class" ]]; then
    cp "$lab/CoverQueries.class" "$work/classes/"
else
    javac --release 21 -d "$work/classes" "$lab/CoverQueries.java"
fi
docker run --rm --user "$id" --network none --memory 450m \
    -v "$work/data:/data" "${jar[@]}" --entrypoint java "$SERVER_IMAGE" \
    -Xmx256m -cp /opt/server.jar org.h2.tools.Shell \
    -url 'jdbc:h2:/data/database;IFEXISTS=TRUE' -user '' -password '' \
    -sql "CALL CSVWRITE('/data/pages.csv','SELECT m.id,m.title,m.\"SOURCE\",c.name,c.scanlator,c.source_order FROM chapter c JOIN manga m ON c.manga=m.id WHERE c.is_downloaded AND c.source_order>0 ORDER BY c.id')"
python3 -B "$lab/prepare.py" "$DOWNLOADS" "$work/data/pages.csv" "$work/data/downloads"
container=$(docker run -d --name "$name" --network none --user "$id" --memory 1350m --cpus 2 \
    -v "$work/data:/data" "${jar[@]}" -e JAVA_HEAP=768m -e WEBVIEW=false \
    -e JAVA_TOOL_OPTIONS="-Dsuwayomi.tachidesk.config.server.webUIFlavor=CUSTOM -Dsuwayomi.libraryProbe=true" \
    "$SERVER_IMAGE")
for _ in {1..100}; do
    if docker exec "$container" curl -fsS localhost:4567/health >/dev/null 2>&1; then break; fi
    sleep 1
done
docker exec "$container" curl -fsS localhost:4567/health >/dev/null
extras=()
if [[ -n ${PILLOW_DIR:-} ]]; then
    extras=(-v "$PILLOW_DIR:/pillow:ro" -e PYTHONPATH=/pillow)
fi
for test in gallery browser; do
    docker exec "$container" cat /sys/fs/cgroup/memory.current /sys/fs/cgroup/memory.swap.current
    docker run --rm --user "$id" --network "container:$container" --cpus 1 --memory 680m \
        --shm-size=120m -e HOME=/tmp -v "$lab:/lab:ro" "${extras[@]}" \
        -v "$work/data/downloads:/fixtures:ro" --entrypoint python3 "$BROWSER_IMAGE" -Bu "/lab/$test.py"
done
docker stop -t 45 "$container" >/dev/null
docker run --rm --network none --user "$id" --memory 450m -v "$work/data:/data:ro" \
    "${jar[@]}" -v "$work/classes:/classes:ro" --entrypoint java "$SERVER_IMAGE" \
    -Xmx240m -cp /opt/server.jar:/classes CoverQueries
