"""Adds up, from an atrace of moving between rooms, what the background photos cost.
Usage: photo-cost.py trace.txt pid name"""
import collections
import re
import sys

path, pid, name = sys.argv[1:4]
line = re.compile(r"^\s*(.+?)-(\d+)\s+\(\s*(-+|\d+)\)\s+\[\d+\].*?\s(\d+\.\d+): tracing_mark_write: (.*)$")
open_, total, count, longest = collections.defaultdict(list), collections.Counter(), collections.Counter(), collections.Counter()
frames = collections.defaultdict(list)
stamps = []
for raw in open(path, errors="ignore"):
    m = line.match(raw)
    if not m:
        continue
    _, tid, tgid, at, what = m.groups()
    stamps.append(float(at))
    if what.startswith("B|"):
        _, p, label = what.split("|", 2)
        open_[tid].append((float(at), p, label.strip()))
    elif what.startswith("E") and open_[tid]:
        start, p, label = open_[tid].pop()
        if p != pid:
            continue
        ms = (float(at) - start) * 1000
        kind = None
        if label.startswith("Choreographer#doFrame"):
            frames["main thread"].append(ms)
        elif label.startswith("DrawFrames"):
            frames["drawing thread"].append(ms)
        if re.search(r"decodeBitmap|photo opened", label):
            kind = "photos opened"
        elif re.search(r"[Uu]pload.*[Tt]exture|Texture upload|HardwareBitmapUploader", label):
            size = re.search(r"(\d+)\s*x\s*(\d+)", label)
            if size and int(size[1]) * int(size[2]) < 1_000_000:
                continue  # an icon, not a photo
            kind = "photo handed to the graphics chip"
        elif label == "photo sent ahead":
            kind = "sent ahead, off to the side"
        if kind:
            count[kind] += 1
            total[kind] += ms
            longest[kind] = max(longest[kind], ms)
span = max(stamps) - min(stamps) if stamps else 0
print(f"{name}, {span:.0f} s: " + ("; ".join(f"{k}: {count[k]} times, {total[k]:.0f} ms in all, longest {longest[k]:.0f} ms" for k in sorted(count)) or "no photo work"))
for who, all_ in sorted(frames.items()):
    all_.sort()
    print(f"   {who}: {len(all_)} frames, middle {all_[len(all_) // 2]:.1f} ms, slowest tenth from {all_[len(all_) * 9 // 10]:.1f} ms, worst {all_[-1]:.0f} ms")
