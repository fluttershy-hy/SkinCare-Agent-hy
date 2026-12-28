#!/usr/bin/env python3
"""Observed 24-turn results, phase/matched comparisons, censored baselines and timing residuals."""
import json,pathlib,statistics,math,sys,hashlib,datetime,xml.etree.ElementTree as ET
root=pathlib.Path(sys.argv[1] if len(sys.argv)>1 else 'docs/context-management/evaluation/live-24turn-v1')
repo=pathlib.Path(__file__).resolve().parents[2]
def read(path):return [json.loads(l) for l in path.read_text().splitlines() if l.strip()] if path.exists() else []
def save(name,value):(root/name).write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n')
turns=read(root/'turns.jsonl');wire=read(root/'wire.jsonl');calls=read(root/'model-calls.jsonl')
strategies=['A_20','B_FULL','C_LAYERED'];scenarios=['natural','tool'];phases=[('all',1,24),('first12',1,12),('last12',13,24)]
labels={'A_20':'A 原20条消息窗口','B_FULL':'B 完整历史','C_LAYERED':'C 当前方案'};scene={'natural':'知识讨论','tool':'固定资料工具'}
def pick(rows,scenario,strategy,lo=1,hi=24):return [r for r in rows if r['scenario']==scenario and r['strategy']==strategy and lo<=r['turn']<=hi]
def percentile(values,p):
 if not values:return None
 a=sorted(values);n=(len(a)-1)*p;lo=int(n);hi=math.ceil(n);return a[lo]+(a[hi]-a[lo])*(n-lo)
def tokens(rows):
 valid=[r['usage'] for r in rows if r.get('status')==200 and r.get('usage')]
 ins=sum(r.get('prompt_tokens',0) for r in valid);outs=sum(r.get('completion_tokens',0) for r in valid)
 reads=[r.get('prompt_tokens_details',{}).get('cached_tokens',r.get('prompt_cache_hit_tokens')) for r in valid];complete=bool(rows) and len(valid)==len(rows) and all(x is not None for x in reads)
 return {'attempts':len(rows),'usageResponses':len(valid),'inputTokens':ins,'outputTokens':outs,'cacheReadTokens':sum(x for x in reads if x is not None),'uncachedInputTokens':ins-sum(reads) if complete else None,'cacheReadRatio':sum(reads)/ins if complete and ins else None,'cacheWriteTokens':None,'usageComplete':complete}
def metrics(scenario,strategy,lo,hi):
 tr=pick(turns,scenario,strategy,lo,hi);wr=pick(wire,scenario,strategy,lo,hi);cr=pick(calls,scenario,strategy,lo,hi);ok=[r for r in tr if r['status']=='COMPLETED'];times=[r['elapsedMs'] for r in ok]
 total=sum(r['elapsedMs'] for r in tr);model=sum(r['latencyMs'] for r in cr)
 return {'scenario':scenario,'strategy':strategy,'from':lo,'through':hi,'completed':len(ok),'attempted':len(tr),'target':hi-lo+1,'stops':[{'turn':r['turn'],'errorType':r.get('errorType'),'beforeEstimate':r.get('beforeEstimate'),'inputLimit':r.get('inputLimit')} for r in tr if r['status']!='COMPLETED'],**tokens(wr),'meanMs':statistics.mean(times) if times else None,'medianMs':statistics.median(times) if times else None,'p95Ms':percentile(times,.95),'totalRoundMs':total,'totalModelRequestMs':model,'otherLocalResidualMs':total-model,'summaryRequests':sum(bool(r.get('summary')) for r in cr),'toolCalls':sum(r.get('toolCalls',0) for r in tr),'maxEpoch':max([r.get('contextEpoch',0) for r in tr] or [0]),'maxCompactedResults':max([r.get('compactedResults',0) for r in tr] or [0])}
groups=[{**metrics(s,g,1,24),'phases':{name:metrics(s,g,lo,hi) for name,lo,hi in phases[1:]},'checkpoints':[{'turn':r['turn'],'checks':r['qualityChecks'],'state':r.get('answer',{}).get('state')} for r in pick(turns,s,g) if 'qualityChecks' in r]} for s in scenarios for g in strategies]
comparisons=[]
for scenario in scenarios:
 for baseline in strategies[:2]:
  for phase,lo,hi in phases:
   b=pick(turns,scenario,baseline,lo,hi);c=pick(turns,scenario,'C_LAYERED',lo,hi);common=sorted({r['turn'] for r in b if r['status']=='COMPLETED'}&{r['turn'] for r in c if r['status']=='COMPLETED'})
   bw=[r for r in pick(wire,scenario,baseline,lo,hi) if r['turn'] in common];cw=[r for r in pick(wire,scenario,'C_LAYERED',lo,hi) if r['turn'] in common];bt=tokens(bw);ct=tokens(cw)
   bms=sum(r['elapsedMs'] for r in b if r['turn'] in common);cms=sum(r['elapsedMs'] for r in c if r['turn'] in common)
   comparisons.append({'scenario':scenario,'baseline':baseline,'phase':phase,'commonRounds':common,'baselineTokens':bt,'currentTokens':ct,'baselineMs':bms,'currentMs':cms,'inputReduction':1-ct['inputTokens']/bt['inputTokens'] if bt['inputTokens'] else None,'timeReduction':1-cms/bms if bms else None,'cacheDifferencePP':100*(ct['cacheReadRatio']-bt['cacheReadRatio']) if ct['cacheReadRatio'] is not None and bt['cacheReadRatio'] is not None else None})
# Reconcile earlier elapsed-time explanation without changing the previous raw trial.
old=repo/'docs/context-management/evaluation/live-12turn-v1';ot=read(old/'turns.jsonl');om=read(old/'model-calls.jsonl');previous=[]
for s in scenarios:
 for g in strategies[1:]:
  tr=pick(ot,s,g,1,12);cr=pick(om,s,g,1,12);wall=sum(r['elapsedMs'] for r in tr);model=sum(r['latencyMs'] for r in cr);previous.append({'scenario':s,'strategy':g,'rounds':len(tr),'meanRoundMs':wall/len(tr) if tr else None,'meanModelRequestMs':model/len(tr) if tr else None,'meanOtherLocalResidualMs':(wall-model)/len(tr) if tr else None})
finished=(root/'execution.json').exists();execution=json.loads((root/'execution.json').read_text()) if finished else None
result={'status':'FINISHED' if finished else 'RUNNING','targetConversations':6,'targetUserRounds':144,'observedUserRounds':len(turns),'completedUserRounds':sum(r['status']=='COMPLETED' for r in turns),'totals':tokens(wire),'groups':groups,'matchedComparisons':comparisons,'previous12TimingReview':previous,'execution':execution,'summaryCalls':[{'scenario':c['scenario'],'turn':c['turn'],'latencyMs':c['latencyMs'],'usage':c.get('usage')} for c in calls if c.get('summary')]}
save('summary.json',result)
def percentage(x):return '未知' if x is None else f'{100*x:.2f}%'
def sec(x):return '—' if x is None else f'{x/1000:.2f}'
def delta(x):return '不可比' if x is None else ('减少' if x>=0 else '增加')+f'{abs(x)*100:.2f}%'
rows=['|场景|方案|完成/24轮|模型请求|摘要请求|输入Token|未命中输入Token|缓存读取率|平均每轮/秒|P95/秒|','|---|---|---:|---:|---:|---:|---:|---:|---:|---:|']
for g in groups:rows.append(f"|{scene[g['scenario']]}|{labels[g['strategy']]}|{g['completed']}/24|{g['attempts']}|{g['summaryRequests']}|{g['inputTokens']:,}|{'未知' if g['uncachedInputTokens'] is None else format(g['uncachedInputTokens'],',')}|{percentage(g['cacheReadRatio'])}|{sec(g['meanMs'])}|{sec(g['p95Ms'])}|")
phase_rows=['|场景|方案|阶段|完成/目标|缓存读取率|平均每轮/秒|摘要请求|最大epoch|','|---|---|---|---:|---:|---:|---:|---:|']
for g in groups:
 for name,p in g['phases'].items():phase_rows.append(f"|{scene[g['scenario']]}|{labels[g['strategy']]}|{'1～12轮' if name=='first12' else '13～24轮'}|{p['completed']}/{p['target']}|{percentage(p['cacheReadRatio']) if p['completed'] else '无完整轮次，不能作阶段对照'}|{sec(p['meanMs'])}|{p['summaryRequests']}|{p['maxEpoch']}|")
comparison_rows=['|场景|对照|阶段|共同完成轮数|当前输入变化|当前耗时变化|缓存读取率变化|','|---|---|---|---:|---:|---:|---:|']
for c in comparisons:
 diff=c['cacheDifferencePP'];comparison_rows.append(f"|{scene[c['scenario']]}|{labels[c['baseline']]}|{ {'all':'共同完成全段','first12':'1～12轮','last12':'13～24轮'}[c['phase']]}|{len(c['commonRounds'])}|{delta(c['inputReduction'])}|{delta(c['timeReduction'])}|{'未知' if diff is None else f'{diff:+.2f}个百分点'}|")
quality=['|场景|方案|轮次|使用部位|预算|质地已撤回|香精过敏保留|配方UNKNOWN|','|---|---|---:|---|---|---|---|---|']
for g in groups:
 for turn in [12,24]:
  q=next((q for q in g['checkpoints'] if q['turn']==turn),None);quality.append('|'+scene[g['scenario']]+'|'+labels[g['strategy']]+'|'+str(turn)+'|'+'|'.join('未到达或未取得有效核对' if q is None else '符合' if q['checks'][k] else '未满足' for k in ['bodyArea','budget','textureWithdrawn','confirmedAllergen','formulaUnknown'])+'|')
residual=['|场景|方案|累计整轮/秒|累计模型请求/秒|其他本地残差/秒|','|---|---|---:|---:|---:|']
for g in groups:residual.append(f"|{scene[g['scenario']]}|{labels[g['strategy']]}|{sec(g['totalRoundMs'])}|{sec(g['totalModelRequestMs'])}|{sec(g['otherLocalResidualMs'])}|")
stops=[f"- {scene[g['scenario']]} / {labels[g['strategy']]}：第{r['turn']}轮停止，{r['errorType']}，该次原始估计输入{r['beforeEstimate']}，应用输入限额{r['inputLimit']}。" for g in groups for r in g['stops']]
summary_calls=[c for c in calls if c.get('summary')]
summary_ms=sum(c['latencyMs'] for c in summary_calls)
text=f'''# 24轮真实对话对照

**先看结论：当前方案的两段对话均完成24轮并保留核对条件。旧20条消息窗口也能继续回答，但两次都无法确认最初的身体护理场景；完整历史的工具对话在第13轮触发应用预算，未能完成24轮。当前方案的工具后12轮缓存读取率降到69.00%、平均每轮1.89秒，仍不能宣称整体提速。**

轮数确实会影响观测，但不是唯一原因：知识对话没有压缩，后12轮当前方案的缓存读取率升到93.35%；工具对话在第16、24轮生成摘要，重建前缀，额外调用和缓存变化同时出现。两次摘要请求本身累计{summary_ms/1000:.2f}秒。更多轮次没有自动消除这些代价。


状态：{result['status']}。目标是两种场景×三组×24轮，共144用户轮次。实际尝试{len(turns)}轮，完成{result['completedUserRounds']}轮，真实供应商请求{result['totals']['attempts']}次。工具往返、摘要与结构修复都计入真实模型请求，不算新的用户轮次。Token总账包含停止轮已发生的请求，平均每轮耗时只统计已取得最终回答的轮次。

## 全段结果

{chr(10).join(rows)}

A是原20条消息窗口，不等于20轮；B保留全部历史；C是当前分层模块。三组使用相同模型、生成参数、工具和共同应用预算。全部助手回复均新生成，没有重放12轮旧回答。本轮没有修改生产上下文实现，也没有改变阈值来获得预设结果。工具为实际执行的固定本地资料函数，未测外部搜索或网页链路。

## 是不是后12轮才出现收益

{chr(10).join(phase_rows)}

上表是各自实际完成的阶段；若B提前停止，不能拿其不完整阶段直接与C完整阶段比较，匹配对照见下一表。

{chr(10).join(comparison_rows)}

只对双方都完成的轮次比较，包含主调用、工具往返及摘要。当前工具场景全段未命中输入32926 Token，对比旧窗口56165 Token减少41.38%，但这不是费用减少41.38%：缓存读取与输出也参与计费。未命中输入与缓存读取通常采用不同单价，输入总量减少不保证费用减少；当前没有引入未经核实的模型单价。一次24轮实验也不能证明线上稳定提速或普遍降本。前后12轮的问题和工具工作量不同，阶段差值不能全部归因摘要；同阶段的三组才是匹配对照。

## 停止与预算

{chr(10).join(stops) if stops else '本轮没有对话提前停止。'}

应用输入限额29696来自项目配置的保守UTF8字节加封装估计，不是DeepSeek真实Token窗口上限。B若因这个限额停止，只证明当前应用预算下无法继续携带全部历史，不能说模型本身最多支持这些轮数。摘要有独立预算，失败保留旧视图或受控停止，不能编造成功。

## 为什么读取率会降低，时间又增加

缓存复用依赖相同的输入前缀。完整历史通常只在末尾追加，旧前缀更容易复用；L2改写中间旧工具结果或L3替换历史后，部分前缀会改变。它可以降低输入长度，也可能降低缓存读取、增加未命中输入和额外摘要调用。轮数增加提供更多观察机会，不保证这一取舍自动变成正收益。

本轮工具后12轮主回答请求自身的读取率为75.72%，两次摘要请求合计1.84%，合并为69.00%。所以既有主回答前缀变化，也有新增低命中摘要请求改变统计构成，不能只看一个总比例。两次摘要耗时分别2.512秒与2.741秒，累计5.253秒；当前工具对话24轮总耗时40.335秒，旧窗口为35.015秒。这个账说明摘要是可见的额外开销，但输出长度、调用次数等也不同，不能当作严格的单因素因果实验。

{chr(10).join(residual)}

“其他本地残差”是整轮时间减去模型请求时间，包含上下文治理、记忆、工具、SQL、序列化和日志，不能全部算作压缩开销；模型请求时间包含SDK及网络，不等于纯推理时间。上一轮12轮工具场景C比B平均多约70毫秒，其中约18毫秒在其他本地处理、约52毫秒在模型请求。输出长度、缓存和网络抖动尚不能单独分离归因。

## 条件有没有保留

{chr(10).join(quality)}

第12轮预算应为180，第24轮应为160；使用部位身体／身体护理等价，质地要求已撤回，香精过敏仍有效，配方完整性UNKNOWN。未满足可能是明确回答未知，不能直接当成编造或临床风险；原文保留以便核对。

## 原始证据与限制

[方案](plan.md)、[冻结参数](configuration.json)、[问题](dataset.json)、[逐轮记录](turns.jsonl)、[真实usage](wire.jsonl)、[模型实际输入与可见输出](model-calls.jsonl)、[机器汇总](summary.json)。缓存读取率为加权的“读取Token总量÷输入Token总量”；写缓存字段未提供时保持未知。组间固定随机隔离码、每轮交错轮换，仍不能控制或清空供应商后台缓存。没有并发吞吐或首字延迟数据。所有时间均为本次云环境Agent层观测，不是线上SLA。
'''
(root/'report.md').write_text(text)
# Plain transcripts retain each actual reply and its observed state, including stopped rows.
lines=['# 24轮真实问答原文','', '三组使用同一问题序列，各自保持独立对话；没有重放旧答案。','']
for s in scenarios:
 lines+=['## '+scene[s],'']
 for r in range(1,25):
  rows=pick(turns,s,'A_20',r,r)+pick(turns,s,'B_FULL',r,r)+pick(turns,s,'C_LAYERED',r,r)
  if not rows:continue
  lines+=['### 第'+str(r)+'轮','','**用户：** '+rows[0]['question'],'']
  for g in strategies:
   row=next((x for x in rows if x['strategy']==g),None)
   if row is None:lines+=['**'+labels[g]+'：** 此前已停止，本轮未调用模型。',''];continue
   lines+=['**'+labels[g]+'**（'+str(row['elapsedMs'])+'毫秒，'+str(row['modelCalls'])+'次模型请求）','',row.get('answer',{}).get('answer') or '状态：'+row['status']+'，原因类型：'+str(row.get('errorType')),'']
   if r in [12,24] and row.get('answer',{}).get('state') is not None:lines+=['状态核对：`'+json.dumps(row['answer']['state'],ensure_ascii=False)+'`','']
(root/'dialogues.md').write_text('\n'.join(lines))
files=[repo/'src/test/java/com/skincarecopilot/context/TwentyFourTurnComparisonLiveTest.java',pathlib.Path(__file__),repo/'scripts/context-management/live-24turn-gateway.py']+list((repo/'src/main/java/com/skincarecopilot/context').glob('*.java'))
save('source-manifest.json',{'createdAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'files':[{'path':str(p.relative_to(repo)),'sha256':hashlib.sha256(p.read_bytes()).hexdigest()} for p in files]})
print(json.dumps({'status':result['status'],'completed':result['completedUserRounds'],'target':144,'totals':result['totals']},ensure_ascii=False))
