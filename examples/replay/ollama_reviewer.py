#!/usr/bin/env python3
"""Replay reviewer backed by a local model through Ollama (free, runs on your laptop).

  ollama pull qwen2.5-coder:7b
  replayers:
    - id: local-llm
      type: command-replay
      command: [python3, examples/replay/ollama_reviewer.py]
      env: { OLLAMA_MODEL: "qwen2.5-coder:7b" }
      timeout: 10m

Uses only the Python standard library. Swap the HTTP call for any other model API the same way.
"""
import json
import os
import sys
import urllib.request

HOST = os.environ.get("OLLAMA_HOST", "http://localhost:11434")
MODEL = os.environ.get("OLLAMA_MODEL", "qwen2.5-coder:7b")

PROMPT = """You are reviewing a pull request. Report only real defects (bugs, crashes, security, data loss,
concurrency, resource leaks) -- no style comments. Answer with JSON only, in this exact shape:
{{"findings": [{{"path": "<file>", "line": <new-side line number>, "severity": "critical|high|medium|low",
"category": "<one word>", "summary": "<one sentence>"}}]}}
Return {{"findings": []}} if you find nothing.

Title: {title}
Description: {body}

Diff:
{diff}
"""

def main():
    pr = json.load(sys.stdin)
    diff = "\n".join(f"--- {f['path']}\n{f.get('patch', '')}" for f in pr.get("files", []) if f.get("patch"))
    prompt = PROMPT.format(title=pr.get("title", ""), body=(pr.get("body") or "")[:2000], diff=diff)
    req = urllib.request.Request(f"{HOST}/api/generate", method="POST",
                                 headers={"Content-Type": "application/json"},
                                 data=json.dumps({"model": MODEL, "prompt": prompt, "stream": False,
                                                  "format": "json", "options": {"temperature": 0}}).encode())
    with urllib.request.urlopen(req, timeout=600) as res:
        text = json.load(res).get("response", "")
    try:
        out = json.loads(text)
    except json.JSONDecodeError:
        out = {"findings": []}
    if isinstance(out, list):
        out = {"findings": out}
    json.dump({"findings": out.get("findings", [])}, sys.stdout)

if __name__ == "__main__":
    main()
