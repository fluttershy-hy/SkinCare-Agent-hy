#!/usr/bin/env python3
"""Two-call isolated probe: same original main system/tools prefix, user-role summary tail."""
import json,pathlib,urllib.request,os,time,re,uuid
D=pathlib.Path('docs/context-management/evaluation/summary-tail-prefix');prior=json.loads((D/'preflight.json').read_text());source=pathlib.Path('src/main/java/com/skincarecopilot/chat/ChatService.java').read_text();a=source.index('@SystemMessage(');b=source.index('\n        String chat(',a);system=''.join(json.loads(x) for x in re.findall(r'"(?:\\.|[^"\\])*"',source[a:b]))
base=os.getenv('SKINCARE_LLM_BASE_URL','https://api.deepseek.com').rstrip('/');assert base.startswith('https://') and base.split('/')[2]=='api.deepseek.com';url=base+('/chat/completions' if base.endswith('/v1') else '/v1/chat/completions');key=os.environ['SKINCARE_LLM_API_KEY']
nonce=uuid.uuid4().hex;messages=[{'role':'system','content':system},{'role':'user','content':'测试编号'+nonce+'。这轮只需要回答已收到，不需要追问。'}]
body={'model':'deepseek-flash','messages':messages,'tools':prior['request']['tools'],'tool_choice':'auto','thinking':{'type':'disabled'},'response_format':{'type':'json_object'},'max_tokens':256,'stream':False}
rows=[]
def call(body,label):
 start=time.monotonic();req=urllib.request.Request(url,data=json.dumps(body,ensure_ascii=False).encode(),headers={'Content-Type':'application/json','Authorization':'Bearer '+key},method='POST')
 with urllib.request.urlopen(req,timeout=25) as resp:data=json.load(resp);status=resp.status
 c=data['choices'][0];m=c['message'];row={'label':label,'status':status,'request':body,'content':m.get('content'),'usage':data.get('usage'),'finish_reason':c.get('finish_reason'),'elapsed_ms':round((time.monotonic()-start)*1000),'tool_calls_requested':bool(m.get('tool_calls'))};rows.append(row)
 return row
first=call(body,'main_prefix_prime_thinking_disabled')
assert first['content'] and not first['tool_calls_requested']
source_message=prior['request']['messages'][-2]
template=pathlib.Path('src/main/resources/prompts/history-summary-v2.txt').read_text()
instruction='[HISTORY_SUMMARY_V2]\n'+template.replace('${OUTPUT_PROTOCOL}','本次遵循原系统的 answer/nextQuestion 输出协议：answer 为字符串，字符串内是下述 sections JSON；nextQuestion 为 null。不要在 answer 外另放 sections。').replace('${OUTPUT_PREFIX}','answer 字符串内仅放')
second={**body,'messages':messages+[{'role':'assistant','content':first['content']},source_message,{'role':'user','content':instruction}],'tool_choice':'none','max_tokens':1024}
last=call(second,'same_main_prefix_with_user_summary_tail')
try:
 root=json.loads(last['content']);inner=json.loads(root['answer']) if isinstance(root.get('answer'),str) else root
 valid=isinstance(inner.get('sections'),dict) and len(inner['sections'])==9
except Exception:valid=False
result={'scope':'isolated two-call protocol/cache probe, both calls explicitly disable thinking; not the production main default','same_system_tools_and_message_prefix':second['messages'][:len(messages)]==messages and second['tools']==body['tools'],'summary_sections_parsed':valid,'calls':rows}
(D/'user-tail-cache-probe.json').write_text(json.dumps(result,ensure_ascii=False,indent=2))
for row in rows:print(json.dumps({k:v for k,v in row.items() if k not in ['request','content']},ensure_ascii=False))
print('summary_sections_parsed',valid)
