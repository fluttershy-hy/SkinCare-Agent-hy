import os,json,time,pathlib,requests,datetime
out=pathlib.Path('docs/context-management/evaluation/cache-round1'); out.mkdir(exist_ok=True)
base=os.getenv('SKINCARE_LLM_BASE_URL','https://api.deepseek.com').rstrip('/')
url=base+('/chat/completions' if base.endswith('/v1') else '/v1/chat/completions')
s=requests.Session(); rows=[]
for i in range(4):
 body={'model':os.getenv('SKINCARE_LLM_MODEL','deepseek-flash'),'messages':[{'role':'system','content':'你是护肤咨询助手。仅根据给定材料回答，不诊断疾病，不编造证据。\n'+('固定测试材料：关注保湿、防晒、成分证据和预算约束。资料不足时说明未知。\n'*100)},{'role':'user','content':'只回答：已收到。'}],'max_tokens':32,'stream':False}
 start=time.monotonic()
 try:
  r=s.post(url,headers={'Authorization':'Bearer '+os.environ['SKINCARE_LLM_API_KEY']},json=body,timeout=45)
  row={'probe':i+1,'status':r.status_code,'elapsed_ms':round((time.monotonic()-start)*1000)}
  data=r.json(); row['usage']=data.get('usage');row['model']=data.get('model');row['finish_reason']=(data.get('choices')or [{}])[0].get('finish_reason')
  if r.status_code!=200:row['error_type']=data.get('error',{}).get('type');rows.append(row);break
  rows.append(row)
 except Exception as e: rows.append({'probe':i+1,'error_type':type(e).__name__});break
(out/'capability-probe.json').write_text(json.dumps({'timestamp':datetime.datetime.now(datetime.timezone.utc).isoformat(),'requests':rows},ensure_ascii=False,indent=2))
print(json.dumps(rows,ensure_ascii=False))
