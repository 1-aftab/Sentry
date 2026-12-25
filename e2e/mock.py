import json,os,time
from http.server import *

# Answers for the app like Gemini does, so a phone can be tested without a real key.
OK = ('gemini-3.6-flash', 'gemini-3.5-flash-lite', 'gemini-flash-lite-latest', 'gemini-3.8-live', 'gemini-9-flash')


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def out(self, code, o):
        try:
            b = json.dumps(o).encode()
            self.send_response(code)
            self.send_header('content-length', str(len(b)))
            self.end_headers()
            self.wfile.write(b)
        except Exception:
            pass

    def do_GET(self):
        def d(m):
            return {"name": "models/" + m, "supportedGenerationMethods": ["bidiGenerateContent" if 'live' in m else "generateContent"]}
        m = self.path.split('?')[0].split('/models')[1].strip('/')
        if not m:
            self.out(200, {"models": [d(x) for x in OK]})
        elif m in OK:
            self.out(200, d(m))
        else:
            self.out(404, {"error": {"code": 404}})

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers['content-length'])))
        if '/chat/completions' in self.path:
            with open('backup.jsonl', 'a') as f:
                f.write(json.dumps({"t": time.time(), "body": body}) + "\n")
            self.out(200, {"choices": [{"message": {"content": json.dumps(
                {"action": "reply", "reason": "backup", "reply": "backup answer", "needs": ""})}}]})
            return
        model = self.path.split('/models/')[1].split(':')[0]
        prompt = body['contents'][-1]['parts'][0]['text']
        tag = "".join(chr(97 + int(c)) for c in str(int(time.time() * 1000) % 100000))
        part = lambda t: {"candidates": [{"content": {"parts": [{"text": t}]}}]}

        def clean(t):
            return "".join(ch for ch in t.lower() if ch.isalnum() or ch in " '?").strip()

        if 'responseSchema' in str(body):
            new = json.dumps(json.loads(prompt)['new_messages']).lower()
            action, reply, needs = 'reply', 'theek hai ' + tag, ''
            # A fact the AI does not know, so Sentry has to ask the owner.
            if 'free fire' in new:
                action, reply, needs = 'reply', 'let me check and tell you', 'whether he still plays Free Fire'
            if 'papa kya' in new:
                action, reply = 'deflect', ''
            if 'accident ho' in new:
                action, reply = 'ignore_and_alert', ''
            out = part(json.dumps({"action": action, "reason": "test reason", "reply": reply, "needs": needs}))
        else:
            # A plain text request, such as a chat summary.
            out = part("They talked about college and exams " + tag)
        with open('prompts.jsonl', 'a') as f:
            f.write(json.dumps({"t": time.time(), "model": model, "prompt": prompt, "body": body}) + "\n")
        self.out(200, out)


ThreadingHTTPServer(('0.0.0.0', 8080), H).serve_forever()
