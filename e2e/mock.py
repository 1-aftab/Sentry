import json,os,time
from http.server import *
class H(BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def do_POST(self):
        body=json.loads(self.rfile.read(int(self.headers['content-length'])))
        model=self.path.split('/models/')[1].split(':')[0]; prompt=body['contents'][-1]['parts'][0]['text']
        mode=open('mode').read().strip() if os.path.exists('mode') else ''
        code=200; out={"candidates":[{"content":{"parts":[{"text":"AI says ok "+"".join(chr(97+int(c)) for c in str(int(time.time()*1000)%100000))}]}}]}
        if mode=='daily' and model=='gemini-3.5-flash':
            code=429; out={"error":{"code":429,"details":[{"violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier","quotaValue":"20"}]}]}}
        if mode=='down': code=500; out={"error":{"code":500}}
        time.sleep(1.0)
        with open('prompts.jsonl','a') as f: f.write(json.dumps({"t":time.time(),"model":model,"code":code,"prompt":prompt})+"\n")
        try:
            b=json.dumps(out).encode(); self.send_response(code); self.send_header('content-length',str(len(b))); self.end_headers(); self.wfile.write(b)
        except Exception: pass
ThreadingHTTPServer(('0.0.0.0',8080),H).serve_forever()
