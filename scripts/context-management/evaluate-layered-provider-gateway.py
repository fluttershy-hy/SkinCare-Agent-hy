#!/usr/bin/env python3
"""Loopback pass-through for cloud HTTPS proxy access. Never records credentials or alters model requests."""
import json, os, time, threading, pathlib, requests
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
root=pathlib.Path(os.environ.get('LAYERED_GATEWAY_DIR','target/context-evaluation/layered-wire'));root.mkdir(parents=True,exist_ok=True)
key=os.environ['SKINCARE_LLM_API_KEY'];url='https://api.deepseek.com/v1/chat/completions'
lock=threading.Lock();started=time.monotonic();counts={'calls':0,'input':0,'output':0}
class Handler(BaseHTTPRequestHandler):
 def log_message(self,*args): pass
 def do_POST(self):
  with lock:
   if counts['calls']>=38 or counts['input']>=100000 or counts['output']>=12000 or time.monotonic()-started>600:
    self.send_response(429);self.end_headers();return
   counts['calls']+=1;call=counts['calls']
  body=json.loads(self.rfile.read(int(self.headers.get('Content-Length','0'))));began=time.monotonic();event={'call':call,'requestModel':body.get('model'),'maxOutput':body.get('max_tokens'),'thinking':body.get('thinking')}
  try:
   response=requests.post(url,headers={'Authorization':'Bearer '+key},json=body,timeout=25);payload=response.content
   try:data=response.json()
   except ValueError:data={}
   usage=data.get('usage') or {};event.update(status=response.status_code,usage=usage,finishReason=(data.get('choices') or [{}])[0].get('finish_reason'))
   with lock:
    counts['input']+=usage.get('prompt_tokens',0);counts['output']+=usage.get('completion_tokens',0)
   self.send_response(response.status_code);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(payload)));self.end_headers();self.wfile.write(payload)
  except Exception as error:
   event['errorType']=type(error).__name__
   try:self.send_response(502);self.end_headers()
   except Exception:pass
  finally:
   event['latencyMs']=round((time.monotonic()-began)*1000)
   with lock:
    with (root/'calls.jsonl').open('a') as f:f.write(json.dumps(event,ensure_ascii=False)+'\n')
server=ThreadingHTTPServer(('127.0.0.1',0),Handler);(root/'port').write_text(str(server.server_port));print('Loopback gateway ready',flush=True);server.serve_forever()
