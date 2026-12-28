#!/usr/bin/env python3
"""Four bounded calls isolate thinking-mode cache behavior. Does not change production settings."""
import pathlib,json,os,urllib.request,time,uuid,copy
D=pathlib.Path('docs/context-management/evaluation/summary-tail-prefix');p=json.loads((D/'user-tail-cache-probe.json').read_text())
base=os.getenv('SKINCARE_LLM_BASE_URL','https://api.deepseek.com').rstrip('/');assert base.startswith('https://') and base.split('/')[2]=='api.deepseek.com';url=base+('/chat/completions' if base.endswith('/v1') else '/v1/chat/completions');key=os.environ['SKINCARE_LLM_API_KEY'];rows=[]
def call(body,label):
 st=time.monotonic();req=urllib.request.Request(url,data=json.dumps(body,ensure_ascii=False).encode(),headers={'Content-Type':'application/json','Authorization':'Bearer '+key},method='POST')
 with urllib.request.urlopen(req,timeout=25) as resp:r=json.load(resp);status=resp.status
 c=r['choices'][0];m=c['message'];x={'label':label,'request':copy.deepcopy(body),'status':status,'content':m.get('content'),'reasoning_characters':len(m.get('reasoning_content')or''),'usage':r['usage'],'finish_reason':c['finish_reason'],'elapsed_ms':round((time.monotonic()-st)*1000)};rows.append(x);print(json.dumps({k:v for k,v in x.items() if k not in ['request','content']},ensure_ascii=False),flush=True)
 (D/'mode-cache-probe.json').write_text(json.dumps({'scope':'controlled cache-mode diagnostic; no production main-mode change; all summary bodies identical except thinking.type','calls':rows},ensure_ascii=False,indent=2));return x
main=copy.deepcopy(p['calls'][0]['request']);main['messages'][1]['content']='独立缓存对照编号'+uuid.uuid4().hex+'，只回答已收到，不追问。';main['thinking']={'type':'enabled'}
first=call(main,'prime_main_thinking_enabled')
reply=first['content']or'{"answer":"已收到","nextQuestion":null}'
summary=copy.deepcopy(p['calls'][1]['request']);summary['messages'][:3]=main['messages']+[{'role':'assistant','content':reply}]
summary['thinking']={'type':'enabled'};call(summary,'summary_thinking_enabled_first')
summary['thinking']={'type':'disabled'};call(summary,'same_summary_thinking_disabled')
summary['thinking']={'type':'enabled'};call(summary,'same_summary_thinking_enabled_again')
