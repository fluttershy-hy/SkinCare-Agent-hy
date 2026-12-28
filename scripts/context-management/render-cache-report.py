#!/usr/bin/env python3
import json,pathlib
D=pathlib.Path('docs/context-management/evaluation/cache-round1');r=json.loads((D/'summary.json').read_text())
def pct(x):return '未知' if x is None else f'{x*100:.2f}%'
def num(x):return f'{x:,}'
g=r['groups'];lines=['# 上下文管理 / Prompt Cache 第一轮实测报告','',f"结果生成时间：{r['generated_at']}。模型：`deepseek-flash`。",'', '## 本轮结论','','真实缓存字段可用，完整治理组的 Token 加权缓存命中率更高，但尚未证明降本。C 组保留信息的表现更好；由于摘要未成功提交，这个收益来自回退时保留原历史，不能归因为摘要压缩。','','## 结果表','', '| 指标 | A：原窗口 | B：仅稳定 schema | C：完整上下文管理 |','|---|---:|---:|---:|']
for label,key,fmt in [('业务请求','business_requests',num),('模型物理调用（含摘要/工具往返/纠错）','physical_calls',num),('输入 Token','input_tokens',num),('缓存命中 Token','cache_hit_tokens',num),('缓存未命中输入 Token','cache_miss_tokens_on_known_calls',num),('Token 加权缓存命中率','token_weighted_cache_hit_rate',pct),('请求缓存命中率','request_cache_hit_rate',pct),('缓存字段覆盖率','cache_field_coverage',pct),('输出 Token（含 reasoning）','output_tokens',num),('其中 reasoning Token','reasoning_tokens',num),('摘要物理调用','summary_calls',num),('摘要达到输出长度上限','summary_length_calls',num),('已提交摘要的会话数','summary_committed_sessions',num),('携带工具结果的物理调用','tool_roundtrip_calls',num),('业务 HTTP 200','business_http_200',num),('业务降级','business_degraded',num),('业务异常','business_with_exception',num),('模型输出达到长度上限','finish_length_calls',num),('业务耗时中位数 ms','business_elapsed_ms_p50',lambda x:str(x))]:
 lines.append('|'+label+'|'+'|'.join(fmt(g[s][key]) for s in 'ABC')+'|')
lines+=['','四次固定输入能力探测不混入上表：首次观测命中 0 / 2,156 Token，后续三次均为 1,920 / 2,156（89.05%）。这是固定输入的缓存能力验证，不能作为真实业务命中率。','', '## 与 A 的用量差异','']
for s in 'BC':
 a=g['A'];v=g[s];di=v['input_tokens']-a['input_tokens'];dm=v['cache_miss_tokens_on_known_calls']-a['cache_miss_tokens_on_known_calls'];do=v['output_tokens']-a['output_tokens']
 lines.append(f"- {s} 组：总输入 {di:+,} Token（{di/a['input_tokens']:+.2%}），未命中输入 {dm:+,} Token，输出 {do:+,} Token；包含其摘要及纠错开销。")
lines+=['','## 摘要失败定位','','C 组 16 次摘要请求全部以 `finish_reason=length` 结束：共输入 9,277 Token，输出 16,384 Token，输出全部被供应商标记为 reasoning。SQL 中没有提交成功的摘要。失败后系统保留未覆盖历史并在下一轮重试，造成额外开销。','','主对照结束后单独做了 1 次诊断复现：同样的 1,024 Token 上限下，正文 content 长度为 0，reasoning 为 1,024 Token，finish_reason 为 length。该诊断未混入 A/B/C 汇总，见 [诊断记录](summary-budget-diagnostic.json)。不是把无正文或格式失败的输出算作有效摘要。','','下一轮应优先核实摘要模型是否支持显式关闭思考，或配置独立摘要模型和可用正文预算，并处理连续摘要失败的重复尝试；保持总预算上限，验证摘要能提交后再比较收益。本轮没有中途调参或重跑筛选最优结果。','','未核实当前部署的计费单价，因此没有将 Token 差异换算为金额。缓存命中也不是零成本；仅靠命中率不能计算总费用。','', '## 分轨迹输入与缓存','', '|轨迹|组|物理调用|输入 Token|命中率|','|---|---|---:|---:|---:|']
for c in range(1,5):
 for s in 'ABC':
  x=r['by_case'][f'{s}-{c}'];lines.append(f"|{c}|{s}|{x['physical_calls']}|{num(x['input_tokens'])}|{pct(x['token_weighted_cache_hit_rate'])}|")
lines+=['','## 主调用：首次观测与后续调用','', '|组|位置|物理调用|输入 Token|命中率|','|---|---|---:|---:|---:|']
for s in 'ABC':
 for pos,label in [('MAIN_FIRST_OBSERVED','每轨迹首次观测'),('MAIN_LATER','该轨迹后续调用')]:
  x=r['by_position'][f'{s}-{pos}'];lines.append(f"|{s}|{label}|{x['physical_calls']}|{num(x['input_tokens'])}|{pct(x['token_weighted_cache_hit_rate'])}|")
lines+=['','仅对 MAIN 调用分类；SUMMARY 独立统计。首次观测不等于冷缓存，后续调用也不保证命中。']
lines+=['','## 质量与边界检查','',f"- 已确认画像未被修改：{r['quality']['profile_storage_unchanged']} / {r['quality']['profile_storage_checks']} 次存储检查。",f"- 删除后普通偏好为空：{r['quality']['post_deletion_storage_empty']} / {r['quality']['post_deletion_storage_checks']} 次存储检查。",'- 以上是存储不变量，不等于模型的回答没有复述或错误恢复旧偏好。','- 助手逐条复核删除后的24条回答，未发现旧质地被重新当作当前有效偏好；其中12条直接询问删除状态的回答均明确为空/失效。非独立人工评审，见 answer-review.json。','', '|组|轨迹|第15轮记忆问题预设要点|命中要点|','|---|---|---|---|']
for x in r['quality']['fact_retrieval_checks']:lines.append(f"|{x['strategy']}|{x['case']}|{'、'.join(x['required_strings'])}|{'通过' if x['passed'] else '未通过/需核对表达'}|")
lines+=['','预设字符串检索只验证少数任务事实，不代表完整专业建议质量。原回答保存在 business-turns.jsonl；临床准确性没有评测。','', '## 解释限制','', '- 使用真实应用登录/CSRF、API、DAG、SQL 与模型；检索被冻结为空语料，仅使用合成数据。没有商品推荐、专家派发、图像或大工具输出压力场景。', '- B 只是现有工具 schema 排序，而普通聊天仅有一个只读画像工具；不能将 B 的差异归因为多工具排序收益。', '- 执行顺序按轨迹轮换，但没有清空服务端缓存。组间可共享已预热公共前缀；模型回答和偏好事实 ID 也会自然变化。单次小样本无法证明因果收益。', '- 默认摘要保留全部被覆盖用户原话，并保留最近 8 轮；在较短回答场景中可能比原 20 消息窗口更大。是否有效以本表实际输入及质量检查为准。', '- 正式应用仍未将供应商缓存字段接入常规监控，本次通过仅监听本机的测量转发器采集真实 usage，不改变应用 capability API 的支持声明。','', '## 复核与复现','', '- [评测口径](method.md)：分组、上限与限制。','- [聚合 JSON](summary.json) / [CSV](groups.csv)：机器可读指标。','- [模型原始用量](model-calls.jsonl)：逐次物理调用的服务端 usage、角色、状态及请求指纹。','- [业务请求和原回答](business-turns.jsonl) / [固定问题集](dataset.json)。','- [实测运行源码指纹](run-source-manifest.json) / [运行源码快照](run-sources.zip) / [最终验证源码指纹](source-manifest.json)。','- 首次预跑的合成用户名包含连字符，被注册接口返回 400；修正测试用户名后才开始模型评测，没有剔除任何已发模型请求。失败日志另存 setup-failed-registration.log。','', '执行命令（会产生真实模型用量，需先启动本地采集器）：','', '```bash','python -m pip install -r scripts/context-management/requirements-cache-evaluation.txt','python scripts/context-management/probe-prompt-cache.py','python scripts/context-management/cache-evaluation-gateway.py', '# 另一终端，已配置 JDK/Maven 和测试数据库驱动', 'SKINCARE_CACHE_LIVE=true mvn -Dtest=PromptCacheBenefitLiveTest test','python scripts/context-management/summarize-cache-evaluation.py','python scripts/context-management/render-cache-report.py','```','', '完成实测后仅补充了两参数 ContextGuard.wrap 的关闭兼容修正及消融隔离回归测试；实测三组使用三参数显式选项，不受该修正影响。运行时与最终源码指纹分别保存。','','重新执行前应归档本轮目录；采集器对模型调用文件追加，测试对业务请求文件覆盖。不要将新旧执行混入同一目录。']
if (D/'live-run.json').exists():
 x=json.loads((D/'live-run.json').read_text())['usage_totals_including_separate_probes']
 lines+=['','## 计量完整性与验证','',f"主对照 {x['abc_calls']} 次 + 能力探测 {x['probe_calls']} 次 + 独立诊断 {x['diagnostic_calls']} 次，共 {x['total_real_calls']} 次真实请求；合计输入 {x['total_input_tokens']:,} Token，输出 {x['total_output_tokens']:,} Token。主对照以外调用没有混入分组收益计算。采集器已停止。",'', '主对照逐次 usage 的 hit + miss = input、input + output = total 均校验通过。三个组的供应商输入/输出汇总与应用响应头用量汇总完全一致。SDK 请求尝试计数与转发器物理请求计数口径有差异；本轮实际模型用量以转发器捕获的服务端 usage 为准。']
if (D/'regression-final.json').exists():
 x=json.loads((D/'regression-final.json').read_text())
 t=x['totals_latest_suite_results']
 lines+=['',f"默认回归最新各套件合计 {t['tests']} 项：{t['passed']} 通过、{t['skipped']} 跳过、{t['failures']} 失败、{t['errors']} 错误。真实评测需显式开启，默认跳过。",'',x['execution_note'],'','Python 脚本语法检查与 git diff --check 通过。未提交或推送 GitHub；没有修改用户现有数据库。']
(D/'report.md').write_text('\n'.join(lines)+'\n')
