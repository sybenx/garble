#!/usr/bin/env python3
"""Pick-one-from-a-list eval for Garble's on-device model (website step repair, shortcut pick).

usage: gar/eval/pick/run-pick.py <model.gguf> [--job web|shortcuts|all] [--mode index|label|all]
                                 [--split dev|test|all] [--port 8093] [--out DIR]

Starts ONE llama-server (LLAMA_SERVER, default ~/.cache/gar/llama.cpp/bin/llama-server) with
--jinja, runs every case through /v1/chat/completions with a GBNF grammar, and always stops the
server on exit. Modes (the output is constrained either way, as it would ship):
  index  numbered list, the model writes one number; 0 means none of these
  label     the model writes the chosen item's exact text, or "none"
  lastnone  like index, but "none of these" is the last number (small models favor option 0)
  pick      label without none (always picks; used as stage 1 of verify)
  verify    pick, then a second call "does <pick> do <goal>?" read as P(yes) from logprobs;
            below --threshold means none
Prints accuracy on positives, correct "none" on negatives, false picks (a pick on a negative, or
the wrong item on a positive), and latency. Writes a JSON report per (job, mode) to --out.
Split: cases alternate dev/test in file order (even index dev). Tune on dev only.
"""
import argparse, json, os, signal, statistics, subprocess, sys, time, urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
SYSTEM = {
    "web": ("You repair a recorded website step. The page changed, so find the element that does "
            "the same thing as the goal. Labels may be reworded (\"Clock In\" may now be \"Start shift\"). "
            "If no element does it, answer none. Never pick an element that does something else."),
    "shortcuts": ("You match a spoken request to one of the phone's app shortcuts. Pick the shortcut "
                  "that does what was asked. If none does exactly that, answer none. Never pick a "
                  "shortcut that does something else."),
}


def gbnf_str(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


def build(job, case, items, mode):
    ask = f"Goal: {case['goal']}" if job == "web" else f"Request: {case['say']}"
    if mode == "lastnone":
        lines = [f"{i}. {t}" for i, t in enumerate(items, 1)] + [f"{len(items)+1}. none of these"]
        user = f"{ask}\n\nOptions:\n" + "\n".join(lines) + "\n\nAnswer with the option number only. /no_think"
        grammar = "root ::= " + " | ".join(gbnf_str(str(i)) for i in range(1, len(items) + 2))
    elif mode == "pick":
        user = f"{ask}\n\nOptions:\n" + "\n".join(f"- {t}" for t in items) + \
            "\n\nAnswer with the best option copied exactly. /no_think"
        grammar = "root ::= " + " | ".join(gbnf_str(t) for t in items)
    elif mode == "index":
        lines = ["0. none of these"] + [f"{i}. {t}" for i, t in enumerate(items, 1)]
        user = f"{ask}\n\nOptions:\n" + "\n".join(lines) + "\n\nAnswer with the option number only. /no_think"
        grammar = "root ::= " + " | ".join(gbnf_str(str(i)) for i in range(len(items) + 1))
    else:
        user = f"{ask}\n\nOptions:\n" + "\n".join(f"- {t}" for t in items) + \
            "\n- none\n\nAnswer with the chosen option copied exactly, or none. /no_think"
        grammar = "root ::= " + " | ".join(gbnf_str(t) for t in items + ["none"])
    return user, grammar


def parse(out, items, mode):
    out = out.strip()
    if mode == "lastnone":
        n = int(out) if out.isdigit() else -1
        return items[n - 1] if 1 <= n <= len(items) else (None if n == len(items) + 1 else "BAD")
    if mode == "pick":
        return out if out in items else "BAD"
    if mode == "index":
        n = int(out) if out.isdigit() else -1
        return None if n == 0 else (items[n - 1] if 1 <= n <= len(items) else "BAD")
    return None if out == "none" else (out if out in items else "BAD")


def ask_model(port, system, user, grammar, logprobs=False):
    body = {"messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
            "temperature": 0, "max_tokens": 1 if logprobs else 64, "cache_prompt": False,
            "chat_template_kwargs": {"enable_thinking": False}}
    if grammar: body["grammar"] = grammar
    if logprobs: body.update(logprobs=True, top_logprobs=20)
    return post(port, body)


def p_yes(r):
    """P(yes) / (P(yes) + P(no)) from the first generated token's top logprobs (unconstrained)."""
    import math
    top = r["choices"][0]["logprobs"]["content"][0]["top_logprobs"]
    y = sum(math.exp(t["logprob"]) for t in top if t["token"].strip().lower() == "yes")
    n = sum(math.exp(t["logprob"]) for t in top if t["token"].strip().lower() == "no")
    return y / (y + n) if y + n else 0.0


def load(job):
    d = json.loads((HERE / f"{job}.json").read_text())
    out = []
    for i, c in enumerate(d["cases"]):
        items = d["pages"][c["page"]] if job == "web" else d["shortcuts"]
        if c["answer"] is not None:
            assert c["answer"] in items, c
        out.append(dict(c, items=items, split="dev" if i % 2 == 0 else "test", n=i))
    return out


def post(port, body, timeout=120):
    req = urllib.request.Request(f"http://127.0.0.1:{port}/v1/chat/completions",
                                 json.dumps(body).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("model")
    ap.add_argument("--job", default="all")
    ap.add_argument("--mode", default="all")
    ap.add_argument("--split", default="all")
    ap.add_argument("--port", type=int, default=8093)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--threshold", type=float, default=0.5, help="verify: min P(yes) to keep the pick")
    ap.add_argument("--out", default=str(HERE / "build"))
    a = ap.parse_args()
    jobs = ["web", "shortcuts"] if a.job == "all" else [a.job]
    modes = ["index", "label", "lastnone", "verify"] if a.mode == "all" else a.mode.split(",")
    server = os.environ.get("LLAMA_SERVER", os.path.expanduser("~/.cache/gar/llama.cpp/bin/llama-server"))
    outdir = Path(a.out); outdir.mkdir(parents=True, exist_ok=True)
    mname = Path(a.model).stem
    log = open(outdir / f"{mname}.server.log", "w")
    proc = subprocess.Popen([server, "-m", a.model, "--port", str(a.port), "-c", "4096", "-t", str(a.threads),
                             "--jinja", "-np", "1"], stdout=log, stderr=subprocess.STDOUT)

    def stop(*_):
        if proc.poll() is None:
            proc.terminate()
            try: proc.wait(10)
            except subprocess.TimeoutExpired: proc.kill()
    signal.signal(signal.SIGTERM, lambda *_: (stop(), sys.exit(1)))
    try:
        for _ in range(240):
            try:
                urllib.request.urlopen(f"http://127.0.0.1:{a.port}/health", timeout=2)
                break
            except Exception:
                if proc.poll() is not None: sys.exit("llama-server died, see server.log")
                time.sleep(0.5)
        for job in jobs:
            cases = [c for c in load(job) if a.split == "all" or c["split"] == a.split]
            for mode in modes:
                rows = []
                for c in cases:
                    t = time.time()
                    stage1 = "pick" if mode == "verify" else mode
                    user, grammar = build(job, c, c["items"], stage1)
                    r = ask_model(a.port, SYSTEM[job], user, grammar)
                    out = r["choices"][0]["message"]["content"]
                    got = parse(out, c["items"], stage1)
                    if mode == "verify" and got not in (None, "BAD"):
                        what = f"the goal \"{c['goal']}\"" if job == "web" else f"the request \"{c['say']}\""
                        q = (f"Does clicking {got} do {what}? Answer yes only if it does that exact thing, "
                             f"not just something related. /no_think") if job == "web" else (
                             f"Does the shortcut \"{got}\" do {what}? Answer yes only if it does that exact "
                             f"thing, not just something related. /no_think")
                        v = ask_model(a.port, "Answer yes or no.", q, None, logprobs=True)
                        py = p_yes(v)
                        out += f" / p_yes={py:.3f}"
                        if py < a.threshold:
                            got = None
                    dt = time.time() - t
                    rows.append(dict(n=c["n"], split=c["split"], ask=c.get("goal") or c.get("say"), page=c.get("page"),
                                     answer=c["answer"], got=got, raw=out, ok=got == c["answer"], s=round(dt, 3),
                                     prompt_tokens=r.get("usage", {}).get("prompt_tokens")))
                report(job, mode, mname, rows)
                (outdir / f"{mname}-{job}-{mode}-{a.split}.json").write_text(json.dumps(rows, indent=1))
    finally:
        stop()


def report(job, mode, mname, rows):
    print(f"\n== {mname} / {job} / {mode} ==")
    for split in ["dev", "test", "all"]:
        rs = [r for r in rows if split == "all" or r["split"] == split]
        if not rs: continue
        pos = [r for r in rs if r["answer"] is not None]
        neg = [r for r in rs if r["answer"] is None]
        pos_ok = sum(r["ok"] for r in pos)
        pos_wrong = sum(r["got"] is not None and not r["ok"] for r in pos)
        pos_none = sum(r["got"] is None for r in pos)
        neg_ok = sum(r["ok"] for r in neg)
        print(f"  {split:4} n={len(rs):3}  overall {sum(r['ok'] for r in rs)/len(rs):5.1%}  "
              f"picks {pos_ok}/{len(pos)} (wrong item {pos_wrong}, said none {pos_none})  "
              f"none {neg_ok}/{len(neg)} (false picks {len(neg)-neg_ok})")
    lat = [r["s"] for r in rows]
    tok = [r["prompt_tokens"] or 0 for r in rows]
    print(f"  latency median {statistics.median(lat):.2f}s  max {max(lat):.2f}s  prompt tokens median {statistics.median(tok):.0f}")
    for r in rows:
        if not r["ok"]:
            print(f"  MISS [{r['split']}] {r['ask']!r} ({r['page'] or ''}) want {r['answer']!r} got {r['got']!r}")


if __name__ == "__main__":
    main()
