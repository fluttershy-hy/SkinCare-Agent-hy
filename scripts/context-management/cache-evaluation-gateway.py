#!/usr/bin/env python3
"""Loopback-only live evaluation recorder. Never persists credentials or upstream response headers."""
import os,json,time,pathlib,threading,requests,hashlib
from http.server import ThreadingHTTPServer,BaseHTTPRequestHandler
ROOT=pathlib.Path(os.getenv('CACHE_EVAL_DIR','docs/context-management/evaluation/cache-round1'));ROOT.mkdir(parents=True,exist_ok=True)
BASE=os.getenv('SKINCARE_LLM_BASE_URL','https://api.deepseek.com').rstrip('/')
assert BASE.startswith('https://api.deepseek.com') and BASE.split('/')[2]=='api.deepseek.com'
URL=BASE+('/chat/completions' if BASE.endswith('/v1') else '/v1/chat/completions')
KEY=os.environ['SKINCARE_LLM_API_KEY'];state={};lock=threading.Lock();calls=0;inputs=0;outputs=0;started=time.monotonic();last_main={}
class Handler(BaseHTTPRequestHandler):
 def log_message(self,*args): pass
 def reply(self,status,body):
  raw=json.dumps(body,ensure_ascii=False).encode();self.send_response(status);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(raw)));self.end_headers();self.wfile.write(raw)
 def do_POST(self):
  global calls,inputs,outputs,state
  data=json.loads(self.rfile.read(int(self.headers.get('Content-Length','0'))))
  if self.path=='/control':state=data;self.reply(200,{'ok':True});return
  with lock:
   if calls>=int(os.getenv('CACHE_EVAL_MAX_CALLS','500')) or inputs>=2000000 or outputs>=150000 or time.monotonic()-started>3600:self.reply(429,{'error':{'message':'Evaluation hard budget reached'}});return
   calls+=1;cid=calls
  role='SUMMARY' if any(str(m.get('content','')).startswith('[HISTORY_SUMMARY_V2]') for m in data.get('messages',[])) or str(data.get('messages',[{}])[0].get('content','')).startswith('将历史分类为九项结构化摘要') else 'MAIN'
  # Same cap across groups, including disabled baseline. Keep summary cap from production policy.
  if role=='MAIN':data['max_tokens']=min(data.get('max_tokens',1024),1024)
  st=time.monotonic();row={**state,'call':cid,'role':role,'request_sha256':hashlib.sha256(json.dumps(data,ensure_ascii=False,sort_keys=True).encode()).hexdigest(),'messages':len(data.get('messages',[])),'tool_results':sum(m.get('role')=='tool' for m in data.get('messages',[])),'thinking':data.get('thinking')}
  if role=='SUMMARY':
   source=next((m['content'].split('\n',1)[1] for m in data['messages'] if m.get('role')=='user' and str(m.get('content','')).startswith('SUMMARY_SOURCES\n')),None)
   row['summary_request_sources']=json.loads(source if source is not None else data['messages'][1]['content'])
   previous=last_main.get((row.get('strategy'),row.get('case')))
   n=len(previous['messages']) if previous else 0
   row['previous_main_messages']=n
   row['prefix_messages_equal']=bool(previous and data['messages'][:n]==previous['messages'])
   row['tool_schemas_equal']=bool(previous and data.get('tools')==previous.get('tools'))
   row['tool_choice']=data.get('tool_choice')
   row['tail_instruction_last']=str(data['messages'][-1].get('content','')).startswith('[HISTORY_SUMMARY_V2]')
   row['tail_instruction_role']=data['messages'][-1].get('role')
   row['response_format']=data.get('response_format')
   row['tool_schema_serialized_equal']=bool(previous and json.dumps(data.get('tools'),ensure_ascii=False,separators=(',',':'))==json.dumps(previous.get('tools'),ensure_ascii=False,separators=(',',':')))
   row['summary_request_messages']=data['messages']
   row['summary_request_tools']=data.get('tools')
  else:last_main[(row.get('strategy'),row.get('case'))]=data
  try:
   r=requests.post(URL,headers={'Authorization':'Bearer '+KEY},json=data,timeout=30)
   payload=r.json();row.update(status=r.status_code,usage=payload.get('usage'),model=payload.get('model'),finish_reason=(payload.get('choices')or [{}])[0].get('finish_reason'))
   if role=='SUMMARY':row['summary_response_content']=((payload.get('choices')or [{}])[0].get('message')or{}).get('content')
   usage=payload.get('usage')or {}
   with lock:inputs+=usage.get('prompt_tokens',0);outputs+=usage.get('completion_tokens',0)
   status=r.status_code
  except Exception as e:status=502;payload={'error':{'message':'Evaluation gateway '+type(e).__name__}};row.update(status=status,error_type=type(e).__name__)
  row['elapsed_ms']=round((time.monotonic()-st)*1000)
  with lock:
   with (ROOT/'model-calls.jsonl').open('a') as f:f.write(json.dumps(row,ensure_ascii=False)+'\n')
  try:self.reply(status,payload)
  except (BrokenPipeError,ConnectionResetError):pass
ThreadingHTTPServer(('127.0.0.1',18761),Handler).serve_forever()
