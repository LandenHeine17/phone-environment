"""Picks a small, openly licensed (not gated) LiteRT-LM model to stand in for Gemma 3 1B, and
reads the published size and SHA-256 of the Gemma file (metadata only, nothing is downloaded).

Gemma's own file sits behind Google's license on Hugging Face, which only Landen can accept, so
the CI check runs the app's exact prompts through a stand-in of about the same size instead.
Prints KEY=value lines for $GITHUB_OUTPUT.
"""
import json
import sys
import urllib.request

API = "https://huggingface.co/api/models/"
PREFERRED = [
    "litert-community/Qwen2.5-1.5B-Instruct",
    "litert-community/Qwen2.5-0.5B-Instruct",
    "litert-community/Qwen3-0.6B",
    "litert-community/SmolLM2-1.7B-Instruct",
]


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "phone-env-ai-check"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)


def info(repo):
    try:
        return get(API + repo + "?blobs=true")
    except Exception as e:  # noqa: BLE001
        print(f"# {repo}: {e}", file=sys.stderr)
        return None


def files(model):
    out = []
    for s in model.get("siblings", []):
        name = s.get("rfilename", "")
        if name.endswith(".litertlm"):
            out.append((name, s.get("size") or (s.get("lfs") or {}).get("size") or 0, (s.get("lfs") or {}).get("sha256")))
    return out


def file_date(repo, name):
    """When a file last changed (its last commit), from the repo's file listing."""
    try:
        for f in get(f"https://huggingface.co/api/models/{repo}/tree/main?expand=true"):
            if f.get("path") == name:
                return ((f.get("lastCommit") or {}).get("date")) or ""
    except Exception as e:  # noqa: BLE001
        print(f"# tree {repo}: {e}", file=sys.stderr)
    return ""


# The phone runs LiteRT-LM 0.16.1 (Aug 19, 2026). Model files exported after it may use a chat
# format it can't read, so the stand-in is taken from the repo as it was before then.
BEFORE = "2026-08-19"


def revision_before(repo):
    """The repo's last commit before [BEFORE], or "main"."""
    try:
        for c in get(f"https://huggingface.co/api/models/{repo}/commits/main"):
            if (c.get("date") or "")[:10] < BEFORE:
                return c.get("id") or "main"
    except Exception as e:  # noqa: BLE001
        print(f"# commits {repo}: {e}", file=sys.stderr)
    return "main"


def files_at(repo, rev):
    out = []
    try:
        for f in get(f"https://huggingface.co/api/models/{repo}/tree/{rev}"):
            name = f.get("path", "")
            if name.endswith(".litertlm"):
                out.append((name, (f.get("lfs") or {}).get("size") or f.get("size") or 0, None))
    except Exception as e:  # noqa: BLE001
        print(f"# tree {repo}@{rev}: {e}", file=sys.stderr)
    return out


def main():
    gemma = info("litert-community/Gemma3-1B-IT")
    if gemma:
        print(f"GEMMA_GATED={gemma.get('gated')}")
        print(f"GEMMA_FILE_DATE={file_date('litert-community/Gemma3-1B-IT', 'gemma3-1b-it-int4.litertlm')}")
        for name, size, sha in files(gemma):
            if name == "gemma3-1b-it-int4.litertlm":
                print(f"GEMMA_SIZE={size}")
                print(f"GEMMA_SHA256={sha or ''}")
    candidates = list(PREFERRED)
    try:
        listing = get("https://huggingface.co/api/models?author=litert-community&limit=200")
        for m in listing:
            mid = m.get("id") or m.get("modelId")
            if mid and mid not in candidates and "instruct" in mid.lower():
                candidates.append(mid)
    except Exception as e:  # noqa: BLE001
        print(f"# listing failed: {e}", file=sys.stderr)
    for repo in candidates:
        m = info(repo)
        if not m or m.get("gated"):
            continue
        rev = revision_before(repo)
        fs = [f for f in files_at(repo, rev) if 100_000_000 < f[1] < 2_200_000_000]
        if not fs:
            continue
        # Prefer a plain CPU file: no "web", no GPU-only or NPU builds.
        fs.sort(key=lambda f: (any(t in f[0].lower() for t in ("web", "gpu", "npu", "qualcomm", "mediatek", "sm8")), f[1]))
        name, size, _ = fs[0]
        print(f"MODEL_REPO={repo}")
        print(f"MODEL_FILE={name}")
        print(f"MODEL_REV={rev}")
        print(f"MODEL_SIZE={size}")
        return
    print("MODEL_REPO=")


if __name__ == "__main__":
    main()
