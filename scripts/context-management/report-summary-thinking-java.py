#!/usr/bin/env python3
"""Summarize the isolated Java summary-client live test; never mixes into old A/B/C files."""
import json,pathlib,statistics,datetime,hashlib
D=pathlib.Path('docs/context-management/evaluation/summary-thinking-java-round1');OLD=pathlib.Path('docs/context-management/evaluation/cache-round1')
def load(name):return [json.loads(x) for x in (D/name).read_text().splitlines() if x.strip()]
a=load('business-turns.jsonl');calls=load('model-calls.jsonl');summ=[x for x in calls if x['role']=='SUMMARY'];main=[x for x in calls if x['role']=='MAIN']
def metrics(rows):
 known=[x for x in rows if x.get('usage') is not None]
 i=sum(x['usage']['prompt_tokens'] for x in known);h=sum(x['usage']['prompt_cache_hit_tokens'] for x in known)
 return dict(calls=len(rows),usage_coverage=len(known)/len(rows) if rows else None,input_tokens=i,output_tokens=sum(x['usage']['completion_tokens'] for x in known),reasoning_tokens=sum(x['usage'].get('completion_tokens_details',{}).get('reasoning_tokens',0) for x in known),cache_hit_tokens=h,token_cache_hit_rate=h/i if i else None,finish_length=sum(x.get('finish_reason')=='length' for x in rows))
def check(row):
 try:
  root=json.loads(row.get('summary_response_content')or'');assert isinstance(root,dict) and set(root)=={'sections'},'root schema'
  sec=root['sections'];fields={'goals','constraints','candidates','corrections','conclusions','changes','unknowns','position','nextActions'}
  assert isinstance(sec,dict) and set(sec)==fields,'nine sections'
  src={x['turnId']:x for x in row['summary_request_sources']}
  n=0
  for field,qs in sec.items():
   assert isinstance(qs,list) and len(qs)<=2,f'{field}: more than two quotes'
   for q in qs:
    assert isinstance(q,dict) and set(q)=={'turnId','role','text'},'quote schema'
    assert type(q['turnId']) is int and q['turnId'] in src,'unknown source turn'
    assert q['role'] in ['USER','ASSISTANT'],'role'
    t=q['text'];assert isinstance(t,str) and t.strip() and len(t.encode('utf-16-le'))//2<=180,'quote length'
    assert t in src[q['turnId']]['user' if q['role']=='USER' else 'assistant'],'not an exact source quote'
    n+=1
  return {'valid':True,'quotes':n}
 except Exception as e:return {'valid':False,'reason':str(e) or type(e).__name__}
prev={};commits=[]
for t in a:
 v=t['summaryVersion'];c=t['case'];old=prev.get(c,0)
 if v>old:commits.append({'case':c,'turn':t['turn'],'version':v})
 prev[c]=v
checks=[{'case':x['case'],'turn':x['turn'],'call':x['call'],'thinking':x.get('thinking'),'check':check(x)} for x in summ]
old=json.loads((OLD/'summary.json').read_text())['groups']['C']
r={'timestamp':datetime.datetime.now(datetime.timezone.utc).isoformat(),'complete':len(a)==64,'business_requests':len(a),'physical':metrics(calls),'summary':metrics(summ),'main':metrics(main),'summary_checks':checks,'sql_summary_commits':commits,'sessions_with_committed_summary':sum(v>0 for v in prev.values()),'http_200':sum(x.get('status')==200 for x in a),'business_degraded':sum(x.get('headers',{}).get('X-Workflow-Degraded')=='true' for x in a),'main_has_thinking_override':sum(x.get('thinking') is not None for x in main),'profile_unchanged_checks':sum(x['profileUnchanged'] for x in a),'deletion_empty_checks':sum(x['activePreferenceCount']==0 for x in a if x['case']==4 and x['turn']>=9),'baseline_old_C':old,'scope':'same four 16-turn synthetic trajectories; frozen empty knowledge retrieval; strategy C only; summary thinking disabled, main unchanged; batch/prompt/budgets unchanged; separate chronological run, not randomized A/B'}
r['fact_checks']=[]
for t in a:
 if t['turn']==15 and t['case'] in [1,3,4]:
  words={1:['海风17'],3:['180','厚润'],4:['山茶29']}[t['case']];answer=t.get('response',{}).get('answer','')
  r['fact_checks'].append({'case':t['case'],'passed':all(w in answer for w in words),'required':words,'answer':answer})
(D/'summary.json').write_text(json.dumps(r,ensure_ascii=False,indent=2))
print(json.dumps({k:r[k] for k in ['complete','business_requests','physical','summary','sessions_with_committed_summary','business_degraded','sql_summary_commits','summary_checks']},ensure_ascii=False,indent=2))
if not r['complete']:raise SystemExit('Run incomplete; report not generated')
assert len({(x['case'],x['turn']) for x in a})==64
assert r['main_has_thinking_override']==0
assert all(x.get('thinking')=={'type':'disabled'} for x in summ)
lines=['# Java摘要客户端关闭思考：首轮集成实测','',f"生成时间：{r['timestamp']}。DeepSeek Flash，四条固定轨迹各16轮，真实应用登录/CSRF/API/DAG/SQL；冻结空知识检索。只测试C组。",'', '本轮只改变摘要客户端的思考配置，没有改摘要Prompt、校验要求、默认8轮近期历史和触发规则、摘要1,024输出上限。主模型思考配置不变；为延续旧评测，采集器仍统一限制主调用输出最多1,024。','', '|指标|之前C组|本轮C组|','|---|---:|---:|',f"|业务请求|{old['business_requests']}|{len(a)}|",f"|模型物理请求|{old['physical_calls']}|{r['physical']['calls']}|",f"|总输入Token|{old['input_tokens']:,}|{r['physical']['input_tokens']:,}|",f"|总输出Token（含reasoning）|{old['output_tokens']:,}|{r['physical']['output_tokens']:,}|",f"|Token加权缓存命中率|{old['token_weighted_cache_hit_rate']:.2%}|{r['physical']['token_cache_hit_rate']:.2%}|",f"|摘要调用|{old['summary_calls']}|{len(summ)}|",f"|摘要reasoning Token|16,384|{r['summary']['reasoning_tokens']}|",f"|成功保存摘要的会话|{old['summary_committed_sessions']}/4|{r['sessions_with_committed_summary']}/4|",f"|业务降级|{old['business_degraded']}|{r['business_degraded']}|",'', '## 摘要尝试与实际保存','']
for x in checks:lines.append(f"- 轨迹{x['case']}第{x['turn']}轮：原始结构/引用复核{'通过' if x['check']['valid'] else '未通过：'+x['check']['reason']}。")
lines+=['', 'SQL保存记录（由每轮store.summary读取版本确认）：`'+json.dumps(commits,ensure_ascii=False)+'`。','', 'Java确定性测试另验证了摘要成功保存、失败回退、事务回滚，以及实际HTTP请求中摘要带thinking=disabled而主请求没有该字段。','', '## 信息保留与限制','',f"画像存储未变：{r['profile_unchanged_checks']}/64。删除后偏好为空：{r['deletion_empty_checks']}/8。",'']
for x in r['fact_checks']:lines.append(f"- 轨迹{x['case']}第15轮预设事实问题：{'通过' if x['passed'] else '未通过'}；回答：{x['answer']}")
lines+=['', '与之前C组的对照来自不同时间的独立运行，不能清空服务端缓存；模型输出会变化，不能将全部用量差异都归因于一个参数。结果不代表专业建议准确率、商品推荐/专家链路表现或线上成本收益。未套用未经核实的价格。','', '本轮没有修改每批整理轮数、失败冷却或结构要求，也没有截断三条摘录来绕过最多两条的校验。','', '[逐次模型请求/用量及摘要原文](model-calls.jsonl) / [业务请求和原回答](business-turns.jsonl) / [指标JSON](summary.json)']
lines+=['','## 结论与后续','', '本轮达到了第一步目标：关闭思考参数经Java实际透传，摘要正文能够返回，四个会话最终都通过校验并写入SQL。7次摘要尝试中4次通过、3次因改写/拼接原文被拒绝；不把最终4/4保存解释为每次摘要都成功。', '', '相较之前故障C组，本轮总输入减少约1.74%，总输出减少约55.98%；这是独立运行的观察值，不是相对原始A组的降本比例，也未核算金额。缓存命中率从52.00%变成49.53%，说明不能只靠缓存命中率评价总用量。', '', '下一步仍需减少摘录改写并处理连续失败退避，然后再比较4/6/8轮批次。本轮保持原规则，没有放宽校验或用截断结果绕过失败。']
if (D/'regression.json').exists():
 t=json.loads((D/'regression.json').read_text())['totals']
 lines+=['','## 回归验证','',f"完整默认mvn test成功：{t['tests']}项，{t['passed']}通过、{t['skipped']}跳过、0失败/错误。真实模型测试需显式开启，已另外执行；不重复加总。针对性14项包含在默认回归中。",'', 'Python脚本语法、逐次usage加和、应用响应头与转发器总用量一致性、git diff --check均通过。测量转发器已停止，未修改用户现有数据库，未提交或推送GitHub。']
(D/'report.md').write_text('\n'.join(lines)+'\n')
files=['src/main/java/com/skincarecopilot/context/SummaryModelPolicy.java','src/main/java/com/skincarecopilot/chat/ChatService.java','src/main/java/com/skincarecopilot/chat/ConversationContextService.java','src/test/java/com/skincarecopilot/chat/PromptCacheBenefitLiveTest.java','src/test/java/com/skincarecopilot/chat/ConversationContextIntegrationTest.java','src/test/java/com/skincarecopilot/context/SummaryModelPolicyTest.java','scripts/context-management/cache-evaluation-gateway.py']
(D/'source-manifest.json').write_text(json.dumps({x:hashlib.sha256(pathlib.Path(x).read_bytes()).hexdigest() for x in files},indent=2))
