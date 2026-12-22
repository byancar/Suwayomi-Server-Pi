"""Read LibraryProbe logs on stdin. Retain only aggregate metrics."""
import collections
import re
import statistics
import sys

requests = collections.defaultdict(list)
loaders = collections.defaultdict(list)
slow = collections.Counter()
for line in sys.stdin:
    if "library_batch " not in line and "library_slow " not in line:
        continue
    fields = dict(re.findall(r"(\w+)=(\w+)", line))
    if "loader" not in fields:
        continue
    name = fields["loader"]
    if "library_slow " in line:
        slow[name] += 1
        continue
    requests[fields["request"]].append((int(fields["startNs"]), int(fields["endNs"])))
    loaders[name].append((int(fields["durationNs"]), int(fields["queries"]), int(fields["acquireNs"])))


def union_ns(intervals):
    end = None
    total = 0
    for a, b in sorted(intervals):
        total += b - a if end is None else max(0, b - max(a, end))
        end = b if end is None else max(end, b)
    return total


if requests:
    print("requests", len(requests), "median_active_ms",
          round(statistics.median(map(union_ns, requests.values())) / 1e6, 3))
for name, rows in sorted(loaders.items()):
    duration, count, acquire = zip(*rows)
    print(name, "batches", len(rows), "median_ms", round(statistics.median(duration)/1e6, 3),
          "queries", sum(count), "median_acquire_ms", round(statistics.median(acquire)/1e6, 3),
          "slow", slow[name])
print("slow_outside_batch", slow["null"])
