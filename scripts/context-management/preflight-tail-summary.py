#!/usr/bin/env python3
"""One live protocol/semantic preflight. Artificial prefix: NOT a provider-cache reuse test."""
import pathlib,textwrap,json,urllib.request,os,time,ast,datetime
D=pathlib.Path('docs/context-management/evaluation/summary-tail-prefix');D.mkdir(parents=True,exist_ok=True)
s=pathlib.Path('src/main/resources/prompts/history-summary-v2.txt').read_text();instruction='[HISTORY_SUMMARY_V2]\n'+s.replace('${OUTPUT_PROTOCOL}','本次只输出下述 sections JSON，不输出问诊 answer/nextQuestion。').replace('${OUTPUT_PREFIX}','仅返回')
sources=[{'turnId':1,'user':'我想买保湿霜，只用于身体，预算150元。','assistant':'资料中的候选为面霜A与乳液B，版本分别为2025版和2024版。价格和配方仍需核验。'},{'turnId':2,'user':'先比较面霜A和乳液B；本次讨论代号海风17。','assistant':'接下来核对这两款的成分版本。'},{'turnId':3,'user':'预算改成180元，150元作废。仍然避开香精。','assistant':'当前预算180元，继续避开香精。'},{'turnId':4,'user':'为什么单一成分研究不能证明成品效果？','assistant':'成品还受浓度、配方等因素影响，需核查具体证据。'}]
body={'model':'deepseek-flash','messages':[{'role':'system','content':'你是护肤咨询助手，不提供诊断。平时仅输出JSON：{"answer":"回答","nextQuestion":null}。'},{'role':'user','content':'请继续已有讨论。'},{'role':'assistant','content':'{"answer":"接下来核对两款的版本。","nextQuestion":null}'},{'role':'user','content':'SUMMARY_SOURCES\n'+json.dumps(sources,ensure_ascii=False)},{'role':'system','content':instruction}],'tools':[{'type':'function','function':{'name':'getConfirmedProfile','description':'只读查询已确认画像','parameters':{'type':'object','properties':{},'required':[]}}}],'tool_choice':'none','thinking':{'type':'disabled'},'response_format':{'type':'json_object'},'max_tokens':1024,'stream':False}
base=os.getenv('SKINCARE_LLM_BASE_URL','https://api.deepseek.com').rstrip('/');assert base.startswith('https://') and base.split('/')[2]=='api.deepseek.com'
url=base+('/chat/completions' if base.endswith('/v1') else '/v1/chat/completions');key=os.environ['SKINCARE_LLM_API_KEY']
request=urllib.request.Request(url,data=json.dumps(body,ensure_ascii=False).encode(),headers={'Content-Type':'application/json','Authorization':'Bearer '+key},method='POST');start=time.monotonic()
with urllib.request.urlopen(request,timeout=25) as response:data=json.load(response);status=response.status
choice=data['choices'][0];msg=choice['message'];content=msg.get('content')or''
# Reuse only the offline validator function AST; do not execute the other script's live-call loop.
tree=ast.parse(pathlib.Path('scripts/context-management/check-deepseek-summary-thinking.py').read_text());fn=next(n for n in tree.body if isinstance(n,ast.FunctionDef) and n.name=='validate')
ns={'json':json,'sources':{x['turnId']:x for x in sources},'fields':{'goals','constraints','candidates','corrections','conclusions','changes','unknowns','position','nextActions'}}
exec(compile(ast.Module(body=[fn],type_ignores=[]),'<offline-validator>','exec'),ns);validation=ns['validate'](content)
sections=json.loads(content).get('sections',{}) if content else {}
candidates=sections.get('candidates',[])
result={'timestamp':datetime.datetime.now(datetime.timezone.utc).isoformat(),'scope':'one synthetic protocol + candidate-definition preflight, no cached main-prefix claim','status':status,'request':body,'response_content':content,'usage':data.get('usage'),'finish_reason':choice.get('finish_reason'),'provider_requested_tools':bool(msg.get('tool_calls')),'elapsed_ms':round((time.monotonic()-start)*1000),'validation':validation,'candidate_object_found':any('面霜A' in q.get('text','') or '乳液B' in q.get('text','') for q in candidates),'candidate_contains_question_or_code':any('海风17' in q.get('text','') or '为什么' in q.get('text','') for q in candidates)}
(D/'preflight.json').write_text(json.dumps(result,ensure_ascii=False,indent=2));print(json.dumps({k:v for k,v in result.items() if k not in ['request','response_content']},ensure_ascii=False))
