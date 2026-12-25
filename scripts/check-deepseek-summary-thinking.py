#!/usr/bin/env python3
"""Three bounded live checks, separate from the first A/B/C evaluation. No automatic retries."""
import os,json,time,pathlib,urllib.request,urllib.error,datetime
ROOT=pathlib.Path('docs/context-management/evaluation');D=ROOT/'deepseek-thinking-check';D.mkdir(parents=True,exist_ok=True)
fixture=json.loads((ROOT/'cache-round1/summary-budget-diagnostic.json').read_text())
body=fixture['request'];body['thinking']={'type':'disabled'}
assert body['model']=='deepseek-flash' and body['max_tokens']==1024
sources={r['turnId']:r for r in json.loads(body['messages'][1]['content'])}
fields={'goals','constraints','candidates','corrections','conclusions','changes','unknowns','position','nextActions'}
def validate(text):
 try:
  r=json.loads(text)
  assert isinstance(r,dict) and set(r)=={'sections'}
  sections=r['sections'];assert isinstance(sections,dict) and set(sections)==fields
  n=0
  for name,quotes in sections.items():
   assert isinstance(quotes,list) and len(quotes)<=2, f"{name}: expected at most 2 quotes"
   for q in quotes:
    assert isinstance(q,dict) and set(q)=={'turnId','role','text'}
    assert type(q['turnId']) is int and q['turnId'] in sources
    assert q['role'] in ['USER','ASSISTANT']
    t=q['text'];assert isinstance(t,str) and t.strip() and len(t)<=180
    assert t in sources[q['turnId']]['user' if q['role']=='USER' else 'assistant']
    n+=1
  return {'passed':True,'checked_quotes':n,'method':'Offline equivalent of production schema/quote rules, not an integrated Java call'}
 except Exception as e:return {'passed':False,'error_type':type(e).__name__,'detail':str(e)}
base=os.getenv('SKINCARE_LLM_BASE_URL','https://api.deepseek.com').rstrip('/')
assert base.startswith('https://') and base.split('/')[2]=='api.deepseek.com'
url=base+('/chat/completions' if base.endswith('/v1') else '/v1/chat/completions')
key=os.environ['SKINCARE_LLM_API_KEY'];rows=[]
for i in range(3):
 start=time.monotonic();row={'probe':i+1}
 req=urllib.request.Request(url,data=json.dumps(body,ensure_ascii=False).encode(),headers={'Content-Type':'application/json','Authorization':'Bearer '+key},method='POST')
 try:
  with urllib.request.urlopen(req,timeout=25) as resp:data=json.load(resp);row['status']=resp.status
  choice=(data.get('choices')or [{}])[0];msg=choice.get('message')or{};content=msg.get('content')or''
  row.update(model=data.get('model'),usage=data.get('usage'),finish_reason=choice.get('finish_reason'),content=content,content_characters=len(content),reasoning_characters=len(msg.get('reasoning_content')or''),validation=validate(content))
 except urllib.error.HTTPError as e:row.update(status=e.code,error_type='HTTPError')
 except Exception as e:row.update(error_type=type(e).__name__)
 row['elapsed_ms']=round((time.monotonic()-start)*1000);rows.append(row)
 (D/'results.json').write_text(json.dumps({'timestamp':datetime.datetime.now(datetime.timezone.utc).isoformat(),'official_source':'https://api-docs.deepseek.com/guides/thinking_mode','request':body,'previous_default_mode_diagnostic':{'finish_reason':fixture['response']['choices'][0]['finish_reason'],'usage':fixture['response']['usage'],'content_characters':fixture['content_characters'],'elapsed_ms':fixture['elapsed_ms']},'probes':rows,'production_code_changed':False,'scope':'API capability + offline schema/quote validation only; no batching, persistence or full Java workflow evaluation'},ensure_ascii=False,indent=2))
 print(json.dumps({k:v for k,v in row.items() if k!='content'},ensure_ascii=False),flush=True)
 if row.get('status')!=200:break
