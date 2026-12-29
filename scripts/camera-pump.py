"""Keeps both pretend webcams going without a break (the emulator loses one that stops), and switches to
whatever clip cam/now.json asks for: a list of ffmpeg input options, with the filters last."""
import json, os, subprocess, time

SIZE = 640 * 480 * 2
RAW = ["-f", "rawvideo", "-pix_fmt", "yuyv422"]
out = subprocess.Popen(["ffmpeg", "-loglevel", "error", *RAW, "-s", "640x480", "-r", "15", "-i", "-",
                        "-map", "0:v", "-f", "v4l2", "/dev/video0", "-map", "0:v", "-f", "v4l2", "/dev/video1"], stdin=subprocess.PIPE)
last, asked, src, due = bytes([128]) * SIZE, None, None, time.time()
while True:
    try: want = json.load(open("cam/now.json"))
    except Exception: want = asked
    if want != asked:
        asked = want
        if src: src.kill()
        src = subprocess.Popen(["ffmpeg", "-loglevel", "error", *want[:-1], "-an", "-vf", want[-1], *RAW, "-"], stdout=subprocess.PIPE)
        print("showing", want, flush=True)
    if src:
        frame = src.stdout.read(SIZE)
        if len(frame) == SIZE: last = frame
    out.stdin.write(last); out.stdin.flush()
    due = max(due + 1 / 15, time.time() - 1); time.sleep(max(0, due - time.time()))
