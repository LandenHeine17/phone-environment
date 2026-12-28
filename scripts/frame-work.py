"""How long the app worked on each frame, before handing it to the graphics side, from `dumpsys gfxinfo framestats`."""
import sys

rows, header, seen = [], None, set()
for line in open(sys.argv[1], errors="replace"):
    cells = line.strip().rstrip(",").split(",")
    if "IntendedVsync" in cells:
        header = cells
    elif header and len(cells) == len(header) and cells[0].isdigit():
        f = dict(zip(header, map(int, cells)))
        if f["Flags"] or f["IntendedVsync"] in seen:
            continue
        seen.add(f["IntendedVsync"])
        rows.append((f["SyncQueued"] - f["HandleInputStart"]) / 1e6)
rows.sort()
if not rows:
    sys.exit(f"{sys.argv[2]}: no frames")
at = lambda p: rows[min(len(rows) - 1, int(len(rows) * p))]
late = sum(r > 8.3 for r in rows)
print(f"{sys.argv[2]}: {len(rows)} frames, usual {at(.5):.1f} ms, slowest tenth over {at(.9):.1f} ms, longest {rows[-1]:.0f} ms, {late} longer than a 120 Hz frame")
