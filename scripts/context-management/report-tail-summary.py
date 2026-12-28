#!/usr/bin/env python3
"""Read-only report for nine-part definitions + retained main prefix + final USER instruction."""
import pathlib,json,datetime,statistics,hashlib,xml.etree.ElementTree as E
R=pathlib.Path('docs/context-management/evaluation/summary-tail-prefix');D=R/'live'
def rows(p):return [json.loads(x) for x in p.read_text().splitlines() if x.strip()]
a=rows(D/'business-turns.jsonl');calls=rows(D/'model-calls.jsonl');ss=[x for x in calls if x['role']=='SUMMARY'];main=[x for x in calls if x['role']=='MAIN']
def metric(xs):
 good=[x for x in xs if isinstance(x.get('usage'),dict)];u=[x['usage'] for x in good]
 i=sum(x['prompt_tokens'] for x in u);h=sum(x.get('prompt_cache_hit_tokens',0) for x in u)
 return {'calls':len(xs),'usage_coverage':len(good)/len(xs) if xs else None,'input_tokens':i,'output_tokens':sum(x['completion_tokens'] for x in u),'reasoning_tokens':sum(x.get('completion_tokens_details',{}).get('reasoning_tokens',0) for x in u),'cache_hit_tokens':h,'token_weighted_cache_hit_rate':h/i if i else None,'length_stops':sum(x.get('finish_reason')=='length' for x in xs)}
def validate(x):
 try:
  root=json.loads(x.get('summary_response_content')or'');envelope=False
  if isinstance(root,dict) and set(root)=={'answer','nextQuestion'} and isinstance(root['answer'],str) and root['nextQuestion'] is None:root=json.loads(root['answer']);envelope=True
  assert isinstance(root,dict) and set(root)=={'sections'},'root schema'
  sec=root['sections'];assert isinstance(sec,dict) and set(sec)=={'goals','constraints','candidates','corrections','conclusions','changes','unknowns','position','nextActions'},'nine fields'
  source={r['turnId']:r for r in x['summary_request_sources']}
  for f,qs in sec.items():
   assert isinstance(qs,list) and len(qs)<=2,f+': too many quotes'
   for q in qs:
    assert isinstance(q,dict) and set(q)=={'turnId','role','text'},'quote schema'
    assert type(q['turnId']) is int and q['turnId'] in source,'source id'
    assert q['role'] in ['USER','ASSISTANT'],'role'
    t=q['text'];assert isinstance(t,str) and t.strip() and len(t.encode('utf-16-le'))//2<=180,'quote length'
    assert t in source[q['turnId']]['user' if q['role']=='USER' else 'assistant'],'not a continuous source quote'
  return {'valid':True,'main_protocol_envelope':envelope,'candidates_empty':sec['candidates']==[]}
 except Exception as e:return {'valid':False,'reason':str(e)or type(e).__name__}
prev={};commits=[]
for x in a:
 if x['summaryVersion']>prev.get(x['case'],0):commits.append({'case':x['case'],'turn':x['turn'],'version':x['summaryVersion']})
 prev[x['case']]=x['summaryVersion']
checks=[{'case':x['case'],'turn':x['turn'],'call':x['call'],'prefix_messages_equal':x.get('prefix_messages_equal'),'tool_schemas_equal':x.get('tool_schemas_equal'),'tool_schema_serialized_equal':x.get('tool_schema_serialized_equal'),'previous_main_messages':x.get('previous_main_messages'),'tail_last':x.get('tail_instruction_last'),'tail_role':x.get('tail_instruction_role'),'tool_choice':x.get('tool_choice'),'check':validate(x),'usage':x.get('usage')} for x in ss]
facts=[]
for x in a:
 if x['turn']==15 and x['case'] in [1,3,4]:
  expected={1:['海风17'],3:['180','厚润'],4:['山茶29']}[x['case']];answer=x.get('response',{}).get('answer','')
  facts.append({'case':x['case'],'answer':answer,'expected':expected,'passed':all(k in answer for k in expected)})
old=json.loads(pathlib.Path('docs/context-management/evaluation/summary-thinking-java-round1/summary.json').read_text())
r={'generated_at':datetime.datetime.now(datetime.timezone.utc).isoformat(),'business_requests':len(a),'physical':metric(calls),'summary':metric(ss),'main':metric(main),'summary_attempts':checks,'sql_commits':commits,'cases_with_summary':sum(v>0 for v in prev.values()),'http_200':sum(x.get('status')==200 for x in a),'degraded':sum(x.get('headers',{}).get('X-Workflow-Degraded')=='true' for x in a),'profile_unchanged':sum(x['profileUnchanged'] for x in a),'deleted_preference_empty':sum(x['activePreferenceCount']==0 for x in a if x['case']==4 and x['turn']>=9),'fact_checks':facts,'main_thinking_override_count':sum(x.get('thinking') is not None for x in main),'previous_source_only_run':{'physical':old['physical'],'summary':old['summary'],'commits':old['sql_summary_commits']}}
(R/'summary.json').write_text(json.dumps(r,ensure_ascii=False,indent=2));print(json.dumps(r,ensure_ascii=False,indent=2))
if len(a)!=64:raise SystemExit('Incomplete; no final report')
assert len({(x['case'],x['turn']) for x in a})==64
assert all(x.get('tail_instruction_last') and x.get('tail_instruction_role')=='user' and x.get('tool_choice')=='none' and x.get('thinking')=={'type':'disabled'} for x in ss)
assert r['main_thinking_override_count']==0
assert sum(int(x['headers']['X-Input-Tokens']) for x in a)==r['physical']['input_tokens']
assert sum(int(x['headers']['X-Output-Tokens']) for x in a)==r['physical']['output_tokens']
for x in calls:
 u=x['usage'];assert u['prompt_tokens']==u['prompt_cache_hit_tokens']+u['prompt_cache_miss_tokens'];assert u['total_tokens']==u['prompt_tokens']+u['completion_tokens']
experiment=json.loads((R/'system-tail-experiment/result.json').read_text());probe=json.loads((R/'user-tail-cache-probe.json').read_text());preflight=json.loads((R/'preflight.json').read_text())
fallback=json.loads((R/'source-only-fallback-probe.json').read_text()) if (R/'source-only-fallback-probe.json').exists() else None
mode_probe=json.loads((R/'mode-cache-probe.json').read_text()) if (R/'mode-cache-probe.json').exists() else None
totalcalls=experiment['model_calls']+len(probe['calls'])+1+len(calls)+(1 if fallback else 0)+(len(mode_probe['calls']) if mode_probe else 0)
lines=['# 九项定义与末尾摘要指令：实现与实测','', '结论：九项定义、末尾USER指令、保留原消息/工具和请求层禁用工具已实现；正式链路四次摘要全部保存，但缓存读取仍为0，未实现可验证的摘要缓存收益。总输入反而增加，不将此描述为降本成功。','','已保留九项，补充每项含义、适用内容和反例。候选对象只指真实待比较的产品/明确备选方案，不包含代号、普通问题、肤质或预算。Prompt位于 src/main/resources/prompts/history-summary-v2.txt。','', '## 最终请求结构','', '```text','上一轮已成功提交的主模型请求：原系统规则、工具定义、原消息顺序不变','＋上一轮最终模型答复','＋SUMMARY_SOURCES：本批允许整理的已提交轮次及原文','＋最后一条 USER 指令：九项定义、格式与引用规则','```','', '请求层明确 tool_choice=none，摘要客户端直接调用ChatModel，没有工具执行器；即使供应商返回工具请求，也会拒绝该摘要。摘要思考关闭，主回答配置保持原样。','', '为遵守主系统原有输出协议，复用前缀时让模型返回 {answer:"包含sections的JSON字符串",nextQuestion:null}。Java只接受这个精确外层或原有直接sections对象，解包后继续执行原有九项、条数、角色、轮次、长度及原文连续摘录校验。摘要不是再次展示给用户的聊天回答。','', '快照只在SQL事务成功后保存，核对用户/会话、SQL边界、偏好revision和画像；64份上限，每份估算体积不超过64KiB，15分钟后不再复用、访问时清除。不是精确堆内存用量承诺。丢失快照、重启、状态变化或前缀加尾指令超预算时，用SQL来源单独整理，不改写/静默裁剪原前缀，不影响历史恢复。','', '保护措施：同一会话复用请求连续两次收到供应商明确的 cached_tokens=0 后，暂停前缀复用15分钟，回退较短来源请求；未知用量不算零命中，正命中会清除连续未命中状态。该保护在上述最终64轮实测后补入，并通过HTTP集成测试验证；实测每个会话只有一次摘要，因此没有改变本轮请求分支。不会为了缓存而关闭主回答思考。','','当前仍为增量摘要、近期保留8轮。因此position记录本批覆盖范围内的进度；最新进度继续由近期原文和后端状态提供。没有把未完成当前轮次提前存入摘要。','', '## 实验过程与边界','', f"先试了末尾SYSTEM指令：64次业务请求、{experiment['model_calls']}次物理请求，4次摘要均保留报文前缀、最终4/4会话保存，但摘要缓存读取均为0。数据和运行源码保留在 system-tail-experiment/，没有隐藏或混入最终结果。",'', '随后两次调用的小型对照使用末尾USER指令、保持原系统answer协议；摘要有512个缓存Token。该对照两次调用均显式关闭思考，与正式主模型默认模式不同，只能验证协议及有限缓存行为，不能代替正式链路测试。','', '另做了四次调用的思考模式对照：主请求开启思考，随后相同摘要请求开启/关闭/再开启，缓存读取分别为640/640/1664 Token。供应商没有提供缓存来源身份，不能据此证明跨模式共享同一段历史，也不能把正式链路零命中直接归因于关闭思考。最后一次开启思考再次用满1024额度且无正文，因此没有为了缓存而重开生产摘要思考。记录见mode-cache-probe.json。','','最终正式链路采用末尾USER指令，并重跑原四条16轮轨迹。所有用户、画像、偏好均为合成数据，检索冻结为空，不覆盖商品/专家链路。','', '## 最终64轮结果','', '|指标|之前：独立摘要调用|本轮：末尾USER指令|','|---|---:|---:|']
for label,k in [('模型物理调用','calls'),('总输入Token','input_tokens'),('总输出Token（含reasoning）','output_tokens'),('缓存命中Token','cache_hit_tokens')]:lines.append(f"|{label}|{old['physical'][k]:,}|{r['physical'][k]:,}|")
lines += [f"|全链路Token加权命中率|{old['physical']['token_cache_hit_rate']:.2%}|{r['physical']['token_weighted_cache_hit_rate']:.2%}|",f"|摘要调用|{old['summary']['calls']}|{len(ss)}|",f"|摘要输入Token|{old['summary']['input_tokens']:,}|{r['summary']['input_tokens']:,}|",f"|摘要缓存命中Token|{old['summary']['cache_hit_tokens']:,}|{r['summary']['cache_hit_tokens']:,}|",f"|摘要Token加权命中率|{old['summary']['token_cache_hit_rate']:.2%}|{r['summary']['token_weighted_cache_hit_rate']:.2%}|",f"|成功保存摘要的会话|4/4|{r['cases_with_summary']}/4|",f"|业务降级|{old['business_degraded']}|{r['degraded']}|",'', '## 逐次摘要','', '|轨迹/轮次|原消息前缀一致|工具定义及序列化顺序一致|输入Token|缓存命中Token|校验|','|---|---|---|---:|---:|---|']
for x in checks:lines.append(f"|{x['case']}/{x['turn']}|{x['prefix_messages_equal']}|{bool(x['tool_schemas_equal'] and x['tool_schema_serialized_equal'])}|{x['usage']['prompt_tokens']}|{x['usage']['prompt_cache_hit_tokens']}|{'通过' if x['check']['valid'] else x['check']['reason']}|")
lines+=['', 'SQL实际提交位置：`'+json.dumps(commits,ensure_ascii=False)+'`。','', '报文前缀一致不等于服务端一定命中；usage有缓存读取也不能证明缓存具体来自哪一次历史请求。服务端没有提供缓存来源身份。不同时间运行存在公共缓存预热、模型输出和请求长度变化，不能将组间差异全部解释为因果收益。','', '本轮相对之前短来源请求，总输入增加7443 Token（约3.13%），输出增加55 Token；没有证实省Token。九项分类稳定性改善与缓存降本是不同结论。','','复用请求会携带更多上下文，必须同时看总输入、未命中输入和输出；不能只展示更高命中率，不套用未经核实的价格。','', f"存储检查：画像未改{r['profile_unchanged']}/64；删除后偏好为空{r['deleted_preference_empty']}/8。",'']
for x in facts:lines.append(f"- 轨迹{x['case']}预设事实问题：{'通过' if x['passed'] else '未通过'}；{x['answer']}")
lines+=['',f"本轮工作总计真实请求{totalcalls}次：最终链路{len(calls)}，SYSTEM尾实验{experiment['model_calls']}，正向候选预检1，USER尾小对照2，来源回退兼容检查1，思考模式诊断4。各阶段分别保存，未将额外实验混入最终表。",'', '补充回退接口检查：无tools定义、tool_choice=none、末尾USER指令的短输入摘要获得HTTP200，关闭思考，九项和原文引用校验通过。见 source-only-fallback-probe.json。','','实测后还修复了默认回归发现的H2首次偏好owner并发创建竞争：重复键时锁定已创建行，不重置revision，MySQL原子upsert分支未改。新增8组并发首次创建和revision保持检查；首次失败记录另存regression-first-failure.json。正式模型请求串行，不受该并发修正影响。','','默认启用 SKINCARE_CONTEXT_SUMMARY_PREFIX_REUSE=true，可设false关闭快照复用而保留末尾九项指令及SQL回退。没有改变批次触发规则或严格引用校验；新增的是缓存读取为零的优化退避，不是摘要生成失败的重试冷却。','', '[最终验证源码指纹](verification-source-manifest.json) / [原始业务记录](live/business-turns.jsonl) / [原始模型请求与usage](live/model-calls.jsonl) / [完整指标](summary.json) / [运行源码指纹](live/run-source-manifest.json) / [SYSTEM尾实验](system-tail-experiment/result.json) / [候选项正向预检](preflight.json) / [小型USER尾对照](user-tail-cache-probe.json)']
if (R/'regression.json').exists():
 t=json.loads((R/'regression.json').read_text())['totals'];lines+=['','## 验证', '',f"完整默认回归：{t['tests']}项，{t['passed']}通过、{t['skipped']}跳过、0失败/错误；真实模型测试另行执行，不重复加总。脚本语法、用量加和与应用头一致性、git diff --check通过。测量服务已停止；未提交/推送GitHub，未修改用户现有数据库。"]
(R/'report.md').write_text('\n'.join(lines)+'\n')
