"""Replay read-only WebUI fixtures inside an isolated, migrated Linux replica."""
import argparse
import hashlib
import json
import math
import statistics
import subprocess
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("container")
parser.add_argument("--runs", type=int, default=50)
parser.add_argument("--category", type=int)
parser.add_argument("--scenario", choices=["all", "default", "index", "category", "library"], default="all")
parser.add_argument("--load", choices=["idle", "downloads", "updates", "both"], default="idle")
args = parser.parse_args()
if args.runs < 2:
    parser.error("at least two warm runs required")
docker = ["docker", "exec", "-i", args.container]
root = Path(__file__).resolve().parent


def sample():
    files = ["cpu.stat", "memory.current", "memory.swap.current", "io.stat"]
    raw = subprocess.check_output(docker + ["sh", "-c",
        "cd /sys/fs/cgroup && for f in " + " ".join(files) +
        "; do echo ====; cat $f || exit 1; done"], text=True)
    return dict(zip(files, (part.strip() for part in raw.split("====")[1:])))


def query(body):
    raw = subprocess.check_output(docker + [
        "curl", "-fsS", "--max-time", "90", "-w", "\\n%{time_total}",
        "-H", "Content-Type: application/json", "--data-binary", "@-",
        "http://127.0.0.1:4567/api/graphql"], input=body)
    result, elapsed = raw.rsplit(b"\n", 1)
    data = json.loads(result)
    if data.get("errors") or not data.get("data"):
        raise RuntimeError("GraphQL failed; inspect replica locally")
    return float(elapsed) * 1000, data["data"]


def measure(label, payload):
    body = json.dumps(payload, sort_keys=True).encode()
    start = sample()
    first, data = query(body)
    times = []
    changes = 0
    for _ in range(args.runs):
        elapsed, current = query(body)
        times.append(elapsed)
        changes += current != data
    print(json.dumps(dict(scenario=label, load=args.load, sha256=hashlib.sha256(body).hexdigest(),
                          first_ms=first, median_ms=statistics.median(times),
                          p95_ms=sorted(times)[math.ceil(.95 * len(times))-1],
                          runs=args.runs, changed=changes, before=start, after=sample(),
                          nodes=len(data["mangas"]["nodes"]))), flush=True)
    return data


grid = json.loads((root / "GET_LIBRARY_GRID.json").read_text())
if args.scenario in ("default", "all"):
    measure("default", grid)
if args.scenario in ("index", "all"):
    index = measure("index", json.loads((root / "GET_LIBRARY_INDEX.json").read_text()))
    if args.scenario == "all" and args.category is None:
        categories = [c["id"] for c in index["categories"]["nodes"] if not c["isDefaultCategory"]]
        if categories:
            args.category = min(categories)
if args.scenario == "category" and args.category is None:
    parser.error("--category is required for an isolated category run")
if args.scenario in ("category", "all") and args.category is not None:
    grid["variables"]["filter"]["categoryId"] = {"isNull": False, "in": [args.category]}
    measure("category", grid)
if args.scenario in ("library", "all"):
    del grid["variables"]["filter"]["categoryId"]
    measure("library", grid)
