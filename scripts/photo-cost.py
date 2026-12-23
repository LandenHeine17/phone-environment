"""Adds up, from an atrace of moving between rooms, what the background photos cost.
Usage: photo-cost.py trace.txt pid name"""
import collections
import re
import sys

path, pid, name = sys.argv[1:4]
line = re.compile(r"^\s*(.+?)-(\d+)\s+\(\s*(-+|\d+)\)\s+\[\d+\].*?\s(\d+\.\d+): tracing_mark_write: (.*)$")
open_, total, count, longest = collections.defaultdict(list), collections.Counter(), collections.Counter(), collections.Counter()
seen = collections.Counter()
for raw in open(path, errors="ignore"):
    m = line.match(raw)
    if not m:
        continue
    _, tid, tgid, at, what = m.groups()
    if what.startswith("B|"):
        _, p, label = what.split("|", 2)
        open_[tid].append((float(at), p, label.strip()))
    elif what.startswith("E") and open_[tid]:
        start, p, label = open_[tid].pop()
        if p != pid:
            continue
        ms = (float(at) - start) * 1000
        seen[re.sub(r"\d+", "#", label)[:40]] += 1
        kind = None
        if re.search(r"decodeBitmap|ImageDecoder|BitmapFactory|decodeStream", label):
            kind = "photos opened"
        elif re.search(r"[Uu]pload.*[Tt]exture|Texture upload|HardwareBitmapUploader", label):
            size = re.search(r"(\d+)\s*x\s*(\d+)", label)
            if size and int(size[1]) * int(size[2]) < 1_000_000:
                continue  # an icon, not a photo
            kind = "photo handed to the graphics chip"
        if kind:
            count[kind] += 1
            total[kind] += ms
            longest[kind] = max(longest[kind], ms)
print(f"{name}: " + ("; ".join(f"{k}: {count[k]} times, {total[k]:.0f} ms in all, longest {longest[k]:.0f} ms" for k in sorted(count)) or "no photo work"))
print("   seen: " + ", ".join(f"{k} {n}" for k, n in seen.most_common(45)), file=sys.stderr)
