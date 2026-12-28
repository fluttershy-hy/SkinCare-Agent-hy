#!/usr/bin/env python3
"""Transparent loopback bridge using inherited HTTPS proxy/CA; records usage, never credentials."""
import json,os,time,threading,pathlib,urllib.request,urllib.error,ssl
from http.server import ThreadingHTTPServer,BaseHTTPRequestHandler
root=pathlib.Path(os.environ['LIVE_DIALOGUE_DIR']);root.mkdir(parents=True,exist_ok=True)
log=(root/'wire.jsonl').open('x');key=os.environ['SKINCARE_LLM_API_KEY']
ca=os.environ.get('SSL_CERT_FILE') or os.environ.get('REQUESTS_CA_BUNDLE');ctx=ssl.create_default_context(cafile=ca)
started=time.monotonic();lock=threading.Lock();state={};totals={'calls':0,'input':0,'output':0}
class Handler(BaseHTTPRequestHandler):
 def log_message(self,*args):pass
 def respond(self,status,payload):
  self.send_response(status);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(payload)));self.end_headers();self.wfile.write(payload)
 def do_POST(self):
  global state
  raw=self.rfile.read(int(self.headers.get('Content-Length','0')))
  if self.path=='/control':
   with lock:state=json.loads(raw)
   self.respond(200,b'{}');return
  if self.path!='/v1/chat/completions':self.respond(404,b'{}');return
  with lock:
   if totals['calls']>=288 or totals['input']>=1000000 or totals['output']>=80000 or time.monotonic()-started>=1800:
    self.respond(429,b'{"error":{"message":"Evaluation hard budget reached"}}');return
   totals['calls']+=1;event={**state,'call':totals['calls']}
  body=json.loads(raw);began=time.monotonic();event.update(model=body.get('model'),maxOutput=body.get('max_tokens'),thinking=body.get('thinking'))
  request=urllib.request.Request('https://api.deepseek.com/v1/chat/completions',data=raw,headers={'Authorization':'Bearer '+key,'Content-Type':'application/json'},method='POST')
  try:
   try:
    with urllib.request.urlopen(request,context=ctx,timeout=25) as response:status=response.status;payload=response.read()
   except urllib.error.HTTPError as error:status=error.code;payload=error.read()
   try:data=json.loads(payload)
   except ValueError:data={}
   usage=data.get('usage') or {};event.update(status=status,usage=usage,finishReason=(data.get('choices') or [{}])[0].get('finish_reason'))
   with lock:
    totals['input']+=usage.get('prompt_tokens',0);totals['output']+=usage.get('completion_tokens',0)
   self.respond(status,payload)
  except Exception as error:
   event['errorType']=type(error).__name__
   try:self.respond(502,b'{"error":{"message":"Upstream transport failed"}}')
   except Exception:pass
  finally:
   event['latencyMs']=round((time.monotonic()-began)*1000)
   with lock:log.write(json.dumps(event,ensure_ascii=False)+'\n');log.flush()
server=ThreadingHTTPServer(('127.0.0.1',0),Handler);(root/'port').write_text(str(server.server_port));print('Dialogue gateway ready',flush=True);server.serve_forever()
