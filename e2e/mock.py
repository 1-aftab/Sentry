import json,os,time
from http.server import *
OK=('gemini-3.6-flash','gemini-3.5-flash-lite','gemini-flash-lite-latest','gemini-3.8-live','gemini-9-flash')
class H(BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def out(self,code,o):
        try: b=json.dumps(o).encode(); self.send_response(code); self.send_header('content-length',str(len(b))); self.end_headers(); self.wfile.write(b)
        except Exception: pass
    def do_GET(self):
        d=lambda m:{"name":"models/"+m,"supportedGenerationMethods":["bidiGenerateContent" if 'live' in m else "generateContent"]}
        m=self.path.split('?')[0].split('/models')[1].strip('/')
        if not m: self.out(200,{"models":[d(x) for x in OK]})
        elif m in OK: self.out(200,d(m))
        else: self.out(404,{"error":{"code":404}})
    def do_POST(self):
        body=json.loads(self.rfile.read(int(self.headers['content-length'])))
        if '/chat/completions' in self.path:
            m=open('bmode').read().strip() if os.path.exists('bmode') else ''
            with open('backup.jsonl','a') as f: f.write(json.dumps({"t":time.time(),"path":self.path,"auth":self.headers['authorization'],"body":body})+"\n")
            if m=='limit':
                b=b'{"error":{"message":"Rate limit reached"}}'; self.send_response(429); self.send_header('retry-after','600'); self.send_header('content-length',str(len(b))); self.end_headers(); self.wfile.write(b); return
            time.sleep(20 if m=='hang' else .8); new=body['messages'][1]['content'].split('new_messages')[-1].lower()
            tag="".join(chr(97+int(c)) for c in str(int(time.time()*1000)%100000))
            self.out(200,{"choices":[{"message":{"content":json.dumps({"action":"reply","reason":"test","reply":'I promise I will pay you' if 'promise' in new else 'Backup says ok '+tag})}}]}); return
        model=self.path.split('/models/')[1].split(':')[0]; prompt=body['contents'][-1]['parts'][0]['text']; stream='stream' in self.path
        mode=open('mode').read().strip() if os.path.exists('mode') else ''
        tag="".join(chr(97+int(c)) for c in str(int(time.time()*1000)%100000)); part=lambda t:{"candidates":[{"content":{"parts":[{"text":t}]}}]}
        code=200; out=part("AI says ok "+tag)
        if mode=='daily' and model=='gemini-3.5-flash-lite' or mode=='dailyall':
            code=429; out={"error":{"code":429,"details":[{"violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier","quotaValue":"20"}]}]}}
        if mode=='minute': code=429; out={"error":{"code":429,"details":[{"violations":[{"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier"}]},{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"45s"}]}}
        if mode=='down': code=500; out={"error":{"code":500}}
        if mode=='badkey': code=400; out={"error":{"code":400,"details":[{"reason":"API_KEY_INVALID"}]}}
        if mode=='gone': code=404; out={"error":{"code":404}}
        if code==200 and 'responseSchema' in str(body):
            new=str(json.loads(prompt)['new_messages']).lower(); a,r='reply','AI says ok '+tag
            if 'papa kya' in new: a,r='deflect',''
            if 'accident ho' in new: a,r='ignore_and_alert',''
            if 'promise' in new: r='I promise I will pay you'
            out=part('no idea' if 'garbage' in new or mode=='garbage' else json.dumps({"action":a,"reason":"test reason","reply":r}))
        time.sleep(6 if mode=='gslow' else 20 if mode=='hang' else .1 if mode=='minute' else 1.0)
        with open('prompts.jsonl','a') as f: f.write(json.dumps({"t":time.time(),"model":model,"code":code,"prompt":prompt,"system":str(body.get('systemInstruction','')),"stream":stream})+"\n")
        if stream and code==200:
            try:
                self.send_response(200); self.send_header('content-type','text/event-stream')
                if mode=='cut': self.send_header('content-length','99999')
                self.end_headers()
                for i,t in enumerate(("Chat answer ","part two ","finished "+tag)):
                    if mode=='cut' and i==2: break
                    self.wfile.write(('data: '+json.dumps(part(t))+'\r\n\r\n').encode()); self.wfile.flush(); time.sleep(2 if mode=='slow' else .7)
            except Exception: pass
            self.close_connection=True; return
        self.out(code,out)
ThreadingHTTPServer(('0.0.0.0',8080),H).serve_forever()
