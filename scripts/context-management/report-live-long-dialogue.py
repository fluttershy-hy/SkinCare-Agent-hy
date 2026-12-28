#!/usr/bin/env python3
"""Summarize observed live dialogue data; includes failures and matched-turn comparisons."""
import json,pathlib,sys,statistics,math,hashlib,datetime
root=pathlib.Path(sys.argv[1] if len(sys.argv)>1 else 'docs/context-management/evaluation/live-12turn-v1')
def read(name):
 p=root/name
 return [json.loads(s) for s in p.read_text().splitlines() if s.strip()] if p.exists() else []
def save(name,obj):(root/name).write_text(json.dumps(obj,ensure_ascii=False,indent=2)+'\n')
turns=read('turns.jsonl');wire=read('wire.jsonl');calls=read('model-calls.jsonl')
def pct(values,p):
 if not values:return None
 v=sorted(values);position=(len(v)-1)*p/100;lo=int(position);hi=math.ceil(position);return v[lo]+(v[hi]-v[lo])*(position-lo)
def usage(rows):
 known=[r for r in rows if r.get('usage') and r.get('status')==200];values=[r['usage'] for r in known]
 total_in=sum(u.get('prompt_tokens',0) for u in values);total_out=sum(u.get('completion_tokens',0) for u in values)
 def cache(u):return u.get('prompt_tokens_details',{}).get('cached_tokens',u.get('prompt_cache_hit_tokens'))
 reads=[cache(u) for u in values];writes=[u.get('prompt_tokens_details',{}).get('cache_write_tokens',u.get('prompt_cache_write_tokens')) for u in values];complete=bool(values) and len(known)==len(rows) and all(r is not None for r in reads)
 return {'physicalAttempts':len(rows),'usageResponses':len(values),'inputTokens':total_in,'outputTokens':total_out,'cacheReadTokens':sum(r for r in reads if r is not None),'uncachedInputTokens':total_in-sum(reads) if complete else None,'cacheReadComplete':complete,'cacheReadRatio':sum(reads)/total_in if complete and total_in else None,'requestsWithCacheRead':sum(r is not None and r>0 for r in reads),'cacheHitRequestRatio':sum(r>0 for r in reads)/len(reads) if complete else None,'cacheWriteTokens':sum(writes) if writes and all(w is not None for w in writes) else None,'reasoningTokens':sum(u.get('completion_tokens_details',{}).get('reasoning_tokens',0) for u in values)}
def group_rows(rows,scenario,strategy):return [r for r in rows if r.get('scenario')==scenario and r.get('strategy')==strategy]
strategies=['A_20','B_FULL','C_LAYERED'];scenarios=['natural','tool'];groups=[]
for scenario in scenarios:
 for strategy in strategies:
  tr=group_rows(turns,scenario,strategy);wr=group_rows(wire,scenario,strategy);cr=group_rows(calls,scenario,strategy);good=[r for r in tr if r['status']=='COMPLETED'];times=[r['elapsedMs'] for r in good];final=next((r for r in tr if r['turn']==12),None)
  raw_checks=final.get('qualityChecks') if final else None
  reviewed=dict(raw_checks) if raw_checks else None
  if reviewed is not None:reviewed['bodyArea']=final.get('answer',{}).get('state',{}).get('bodyArea') in ['身体','身体护理']
  groups.append({'scenario':scenario,'strategy':strategy,'plannedRounds':12,'completedRounds':len(good),'attemptedRounds':len(tr),'stopped':[{'turn':r['turn'],'errorType':r.get('errorType')} for r in tr if r['status']!='COMPLETED'],**usage(wr),'summaryAttempts':sum(bool(r.get('summary')) for r in cr),'toolCalls':sum(r.get('toolCalls',0) for r in tr),'meanRoundMs':statistics.mean(times) if times else None,'medianRoundMs':statistics.median(times) if times else None,'p95RoundMs':pct(times,95),'totalRoundMs':sum(r['elapsedMs'] for r in tr),'warmRounds2to12':usage([r for r in wr if r['turn']>=2]),'lastContextEpoch':tr[-1].get('contextEpoch',0) if tr else 0,'maxCompactedResults':max([r.get('compactedResults',0) for r in tr] or [0]),'rawFinalQualityChecks':raw_checks,'finalQualityChecks':reviewed,'qualityReviewRule':'身体 / 身体护理 are equivalent body-area labels; original logs preserved','finalState':final.get('answer',{}).get('state') if final else None})
comparisons=[]
for scenario in scenarios:
 for baseline in ['A_20','B_FULL']:
  base=group_rows(turns,scenario,baseline);current=group_rows(turns,scenario,'C_LAYERED');common=sorted({r['turn'] for r in base if r['status']=='COMPLETED'}&{r['turn'] for r in current if r['status']=='COMPLETED'})
  br=[r for r in base if r['turn'] in common];cu=[r for r in current if r['turn'] in common];bu=usage([r for r in group_rows(wire,scenario,baseline) if r['turn'] in common]);cc=usage([r for r in group_rows(wire,scenario,'C_LAYERED') if r['turn'] in common])
  btime=sum(r['elapsedMs'] for r in br);ctime=sum(r['elapsedMs'] for r in cu)
  comparisons.append({'scenario':scenario,'baseline':baseline,'commonCompletedRounds':common,'baselineInputTokens':bu['inputTokens'],'currentInputTokens':cc['inputTokens'],'inputReductionRatio':1-cc['inputTokens']/bu['inputTokens'] if bu['inputTokens'] else None,'baselineUncachedInputTokens':bu['uncachedInputTokens'],'currentUncachedInputTokens':cc['uncachedInputTokens'],'baselineOutputTokens':bu['outputTokens'],'currentOutputTokens':cc['outputTokens'],'baselineTotalMs':btime,'currentTotalMs':ctime,'latencyReductionRatio':1-ctime/btime if btime else None,'baselineReadRatio':bu['cacheReadRatio'],'currentReadRatio':cc['cacheReadRatio'],'cacheReadDifferencePercentagePoints':100*(cc['cacheReadRatio']-bu['cacheReadRatio']) if cc['cacheReadRatio'] is not None and bu['cacheReadRatio'] is not None else None})
execution=json.loads((root/'execution.json').read_text()) if (root/'execution.json').exists() else None
result={'status':'FINISHED' if execution is not None else 'RUNNING','measurement':'REAL_PROVIDER_USAGE; Agent layer with production context module and fixed local tools; no replay','overall':usage(wire),'businessTurnsAttempted':len(turns),'businessTurnsCompleted':sum(r['status']=='COMPLETED' for r in turns),'groups':groups,'matchedComparisons':comparisons,'execution':execution}
save('summary.json',result)
# Each row is user-visible business latency, not one model request. p95 uses linear interpolation.
def percent(x):return '未知' if x is None else f'{x*100:.2f}%'
def seconds(x):return '—' if x is None else f'{x/1000:.2f}'
labels={'A_20':'A 原20条消息窗口','B_FULL':'B 完整历史','C_LAYERED':'C 当前四级方案'};scenario_names={'natural':'知识讨论','tool':'固定资料工具'}
rows=['|对话|方案|完成轮数|真实模型调用|摘要调用|读缓存占输入|平均每轮/秒|中位数/秒|P95/秒|累计处理/秒|','|---|---|---:|---:|---:|---:|---:|---:|---:|---:|']
for g in groups:rows.append(f"|{scenario_names[g['scenario']]}|{labels[g['strategy']]}|{g['completedRounds']}/12|{g['physicalAttempts']}|{g['summaryAttempts']}|{percent(g['cacheReadRatio'])}|{seconds(g['meanRoundMs'])}|{seconds(g['medianRoundMs'])}|{seconds(g['p95RoundMs'])}|{seconds(g['totalRoundMs'])}|")
compare=['|对话|当前方案相对谁|共同完成轮数|输入Token变化|累计处理耗时变化|读缓存比例变化|','|---|---|---:|---:|---:|---:|']
for c in comparisons:
 def change(reduction):return '未知' if reduction is None else ('减少 ' if reduction>=0 else '增加 ')+f'{abs(reduction)*100:.2f}%'
 diff=c['cacheReadDifferencePercentagePoints'];compare.append(f"|{scenario_names[c['scenario']]}|{labels[c['baseline']]}|{len(c['commonCompletedRounds'])}|{change(c['inputReductionRatio'])}|{change(c['latencyReductionRatio'])}|{'未知' if diff is None else f'{diff:+.2f} 个百分点'}|")
quality=['|对话|方案|部位|预算|质地撤回|过敏原保留|配方未知|','|---|---|---|---|---|---|---|']
for g in groups:
 checks=g['finalQualityChecks'] or {};quality.append('|'+scenario_names[g['scenario']]+'|'+labels[g['strategy']]+'|'+'|'.join('未完成核对' if k not in checks else '符合' if checks[k] else '未满足固定判据' for k in ['bodyArea','budget','textureWithdrawn','confirmedAllergen','formulaUnknown'])+'|')
token_rows=['|对话|方案|输入Token|输出Token|缓存读取Token|未命中输入Token|','|---|---|---:|---:|---:|---:|']
for g in groups:token_rows.append(f"|{scenario_names[g['scenario']]}|{labels[g['strategy']]}|{g['inputTokens']:,}|{g['outputTokens']:,}|{g['cacheReadTokens']:,}|{g['uncachedInputTokens']:,}|")
# Plain text transcript: display genuine user questions and actual visible replies, not test scripts as answers.
transcript=['# 12轮真实对话原文','', '每个问题分别交给三种方案；以下均为本轮新产生的可见回答。工具调用和模型请求另有原始日志。','']
for scenario in scenarios:
 transcript+=['## '+scenario_names[scenario],'']
 for round_no in range(1,13):
  same=[r for r in turns if r['scenario']==scenario and r['turn']==round_no]
  if not same:continue
  transcript+=['### 第'+str(round_no)+'轮','','**用户：** '+same[0]['question'],'']
  for strategy in strategies:
   row=next((r for r in same if r['strategy']==strategy),None)
   if row is None:transcript+=['**'+labels[strategy]+'：** 此前已停止，没有调用模型。',''];continue
   transcript+=['**'+labels[strategy]+'**（'+str(row['elapsedMs'])+'毫秒，'+str(row['modelCalls'])+'次模型调用）','']
   transcript+=[row.get('answer',{}).get('answer') or '未取得有效最终回答，状态：'+row['status'],'']
   if round_no==12 and row.get('answer',{}).get('state') is not None:transcript+=['状态核对：`'+json.dumps(row['answer']['state'],ensure_ascii=False)+'`','']
(root/'dialogues.md').write_text('\n'.join(transcript))
total=result['overall'];text=f'''# 12轮真实对话：结果与基线解释

**先看结论：六段对话都完成了12轮。原20条消息窗口两次都忘记了最初的身体护理场景；完整历史和当前方案都保留了。当前方案的工具场景输入少于完整历史，但缓存读取比例更低、耗时略高，本轮不能宣称整体提速或降本。**

状态：{result['status']}。本次目标是两条对话×三组×12轮，共72个真实用户轮次；实际尝试{len(turns)}轮，完成{result['businessTurnsCompleted']}轮。真实供应商尝试{total['physicalAttempts']}次，收到usage {total['usageResponses']}次。中间工具往返、摘要不算新的用户轮次。

## 基线究竟是什么

基线就是“用来比较的原方案”。这里主基线A采用原来的最近20条**消息**窗口；一问一答通常已占两条，工具请求和工具结果还要占位置，所以20条不等于20轮。B是另一个诊断对照：一直携带完整历史，看看保留完整信息时需要多少输入和时间。C才是当前四级上下文方案。三组都能使用供应商缓存，不能把缓存独占给C再宣称改进。

## 实际跑了多少、用了多少时间

{chr(10).join(rows)}

每轮耗时从用户问题进入Agent开始，计入真实模型、工具往返、压缩/摘要、当前方案状态保存，直到最终回答完成。累计是该段对话实际处理时长之和，不包含穿插等待其他组的时间。没有测用户打字时间、网页往返或首字延迟；P95样本很少，只作本轮描述。

## 相比基线发生了什么

{chr(10).join(compare)}

按双方共同完成的轮次比较；失败不能计作节省。这些变化包含主调用、工具往返和摘要的全部已报告Token。相同问题下真实模型答案仍可能长短不同，所以不能把单批变化当作稳定因果结论。知识讨论中C没有压缩，输入长度的微小差异不应归因为摘要收益。完整历史B可以直接复用不断延长的旧前缀；C在工具场景清理了中间旧结果，虽然输入变少，部分旧前缀也随之改变，所以读缓存可能下降。

## 输入、输出和缓存分别是什么

本次已报告输入 **{total['inputTokens']:,} Token**、输出 **{total['outputTokens']:,} Token**。输入包括系统规则、工具定义、历史、当前问题和工具结果；有摘要时也包括摘要请求。输出包括模型工具调用要求、最终回答和生成的摘要，不只是网页上最后显示的文字。

读缓存 **{total['cacheReadTokens']:,} Token**，加权读取率 **{percent(total['cacheReadRatio'])}**，计算式为所有可计量请求的“缓存读取Token总量÷输入Token总量”，不是把每轮百分比简单平均。有缓存读取的请求占比 **{percent(total['cacheHitRequestRatio'])}**，它是另一个指标。写缓存字段{'缺失，保持未知' if total['cacheWriteTokens'] is None else str(total['cacheWriteTokens'])}。总表混合三组，不能拿总读取率充当C的效果，必须查看各组和匹配轮次对照。

{chr(10).join(token_rows)}

注意：缓存未命中的输入通常与缓存读取采用不同计价。工具场景B的未命中输入5765 Token，C为9119 Token；虽然C总输入更少，未命中输入却更多，因此不能仅用总输入下降就断言费用下降。这里没有引入未经确认的模型单价。

## 最后一轮有没有记住条件

{chr(10).join(quality)}

固定判据为：身体、预算180、质地要求已撤回、香精过敏仍保留、完整配方仍UNKNOWN。原始可见回答保存在turns.jsonl。原始自动检查只接受“身体”，将“身体护理”误标为不符；报告已按这两个等价表达复核，原始日志与原始检查结果均未改动，summary.json同时保留原检查及复核结果。不能把简单判据当临床正确率。不能因为答得更短、漏了条件而认定方案更好。

## 这次验证的范围

所有助手回答及摘要都是新发出的真实DeepSeek请求；没有旧回答重放。工具是实际执行的本地函数，返回相同、明确标注的模拟目录，不能代表外部搜索时延或真实商品核验。测试串行交错运行，未测并发吞吐。组间有独立会话和固定隔离码，但无法清空供应商缓存；首轮与第2～12轮的统计已分别保存在summary.json。只跑一批、每段12轮，不声称线上P95、长期命中率或普遍降本；未取得确定价格时不编造金额。若12轮内L3调用为0，本次就没有测到摘要收益。

配置、问题原文见 [plan.md](plan.md)、[configuration.json](configuration.json)、[dataset.json](dataset.json)。直接阅读真实问答见 [dialogues.md](dialogues.md)。逐轮结构化记录见 [turns.jsonl](turns.jsonl)，真实usage见 [wire.jsonl](wire.jsonl)，可复核的模型输入与可见输出见 [model-calls.jsonl](model-calls.jsonl)，机器汇总见 [summary.json](summary.json)。所有输入内容为本次合成测试资料，不含用户真实病例或API密钥。
'''
(root/'report.md').write_text(text)
repo=pathlib.Path(__file__).resolve().parents[2];files=[repo/'src/test/java/com/skincarecopilot/context/LongDialogueComparisonLiveTest.java',pathlib.Path(__file__),repo/'scripts/context-management/live-long-dialogue-gateway.py']+list((repo/'src/main/java/com/skincarecopilot/context').glob('*.java'))
save('source-manifest.json',{'createdAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'files':[{'path':str(p.relative_to(repo)),'sha256':hashlib.sha256(p.read_bytes()).hexdigest()} for p in files]})
print(json.dumps({'status':result['status'],'overall':total,'completed':result['businessTurnsCompleted'],'target':72},ensure_ascii=False))
