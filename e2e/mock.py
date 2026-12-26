#!/usr/bin/env python3
"""A stand-in for Gemini on 10.0.2.2:8080. Two answers, chosen by what was asked."""
import json, re
from http.server import BaseHTTPRequestHandler, HTTPServer

LOG = open("prompts.jsonl", "a", encoding="utf-8")
ASKED = open("asked.txt", "a", encoding="utf-8")


def decide(body):
    text = json.dumps(body, ensure_ascii=False)
    LOG.write(text[:4000] + "\n")
    LOG.flush()
    try:
        parts = body.get("contents") or []
        said = " ".join(str(p.get("parts", [{}])[0].get("text", "")) for p in parts)
        ASKED.write(said.replace("\n", " ") + "\n")
        ASKED.flush()
    except Exception:
        pass
    low = text.lower()
    if "milte hain" in low or "milenge" in low:
        # A plan: the only honest answer needs the owner's own schedule, so he is asked.
        return {"action": "reply", "reason": "a plan for later", "reply": "haan pakka, kal 6 baje milte hain",
                "needs": "when he is free tomorrow"}
    return {"action": "reply", "reason": "a short friendly answer", "reply": "theek hai, baad mein baat karte hain", "needs": ""}


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _send(self, obj, code=200):
        raw = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        if "models" in self.path:
            self._send({"models": [
                {"name": "models/gemini-3.5-flash-lite", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.6-flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-flash-lite-latest", "supportedGenerationMethods": ["generateContent"]},
            ]})
        else:
            self._send({})

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        body = json.loads(self.rfile.read(n) or b"{}")
        if "embedContent" in self.path:
            return self._send({"embedding": {"values": [0.0] * 8}})
        answer = json.dumps(decide(body))
        self._send({
            "candidates": [{"content": {"parts": [{"text": answer}], "role": "model"}, "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 10, "totalTokenCount": 20},
        })


if __name__ == "__main__":
    HTTPServer(("0.0.0.0", 8080), H).serve_forever()
