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


def ask(engine, system, prompt, variant):
    """One message in a fresh conversation. "phone" sends it the way the app's Kotlin code does:
    a system instruction plus the message as text content."""
    sampler = litert_lm.SamplerConfig(top_k=1, top_p=1.0, temperature=0.1, seed=7)
    if variant == "phone":
        conv = engine.create_conversation(system_message=system, sampler_config=sampler)
        msg = {"role": "user", "content": [{"type": "text", "text": prompt}]}
    elif variant == "string":
        conv = engine.create_conversation(system_message=system, sampler_config=sampler)
        msg = prompt
    else:  # "inline": no system message, the instructions go first in the user turn
        conv = engine.create_conversation(sampler_config=sampler)
        msg = {"role": "user", "content": [{"type": "text", "text": system + "\n\n" + prompt}]}
    try:
        return text_of(conv.send_message(msg))
    finally:
        conv.close()


def main():
    prompts_path, model_path, out_path = sys.argv[1:4]
    prompts = json.load(open(prompts_path))
    results = []
    started = time.time()
    os.makedirs("/tmp/litert-cache", exist_ok=True)
    with litert_lm.Engine(model_path, backend=litert_lm.Backend.CPU(), max_num_tokens=1536, cache_dir="/tmp/litert-cache") as engine:
        print(f"Model loaded in {time.time() - started:.1f}s", flush=True)
        # Probe: does the message reach the model the way the phone sends it?
        variant = "phone"
        for v in ("phone", "string", "inline"):
            a = ask(engine, prompts[0]["system"], prompts[0]["prompt"], v)
            print(f"PROBE {v}: {a[:200]!r}", flush=True)
            if v == "phone" and "{" in a:
                break
            if "{" in a and variant == "phone":
                variant = v
        print(f"VARIANT {variant}", flush=True)
        if variant == "phone" and "{" not in a:
            print("NO_VARIANT_WORKS: this LiteRT-LM version doesn't pass the message to this model file", flush=True)
            json.dump([], open(out_path, "w"))
            return
        for p in prompts:
            t0 = time.time()
            try:
                answer, error = ask(engine, p["system"], p["prompt"], variant), None
            except Exception as e:  # noqa: BLE001
                answer, error = "", f"{type(e).__name__}: {e}"
            ms = int((time.time() - t0) * 1000)
            print(f"[{ms:>6} ms] {p['name']}: {answer[:400]!r}{' ERROR ' + error if error else ''}", flush=True)
            results.append({"name": p["name"], "output": answer, "ms": ms, "error": error, "variant": variant})
    json.dump(results, open(out_path, "w"), indent=1)


if __name__ == "__main__":
    main()
