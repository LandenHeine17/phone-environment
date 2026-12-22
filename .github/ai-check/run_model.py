"""Runs the app's exact prompts through a LiteRT-LM model on the CI runner's CPU.

Same settings as ExtractService on the phone: the system message, top-k 1, temperature 0.1,
seed 7, a fresh conversation for every message.
Usage: run_model.py prompts.json model.litertlm outputs.json
"""
import json
import os
import sys
import time

import litert_lm


def text_of(message):
    parts = []
    try:
        for c in message.contents:
            j = c.to_json() if hasattr(c, "to_json") else {}
            if isinstance(j, dict) and j.get("text"):
                parts.append(j["text"])
    except Exception:  # noqa: BLE001
        pass
    if not parts and isinstance(message, dict):
        content = message.get("content")
        if isinstance(content, str):
            parts.append(content)
        elif isinstance(content, list):
            parts.extend(x.get("text", "") for x in content if isinstance(x, dict))
    return "".join(parts)


def main():
    prompts_path, model_path, out_path = sys.argv[1:4]
    prompts = json.load(open(prompts_path))
    results = []
    started = time.time()
    os.makedirs("/tmp/litert-cache", exist_ok=True)
    with litert_lm.Engine(model_path, backend=litert_lm.Backend.CPU(), max_num_tokens=1536, cache_dir="/tmp/litert-cache") as engine:
        print(f"Model loaded in {time.time() - started:.1f}s", flush=True)
        for p in prompts:
            t0 = time.time()
            try:
                conv = engine.create_conversation(
                    system_message=p["system"],
                    sampler_config=litert_lm.SamplerConfig(top_k=1, top_p=1.0, temperature=0.1, seed=7),
                )
                try:
                    answer = text_of(conv.send_message(p["prompt"]))
                finally:
                    conv.close()
                error = None
            except Exception as e:  # noqa: BLE001
                answer, error = "", f"{type(e).__name__}: {e}"
            ms = int((time.time() - t0) * 1000)
            print(f"[{ms:>6} ms] {p['name']}: {answer[:200]!r}{' ERROR ' + error if error else ''}", flush=True)
            results.append({"name": p["name"], "output": answer, "ms": ms, "error": error})
    json.dump(results, open(out_path, "w"), indent=1)


if __name__ == "__main__":
    main()
