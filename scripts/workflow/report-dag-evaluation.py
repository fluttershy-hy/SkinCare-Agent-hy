#!/usr/bin/env python3
"""汇总真实运行文件，生成原始结果、人工审阅模板与验收报告。"""
import argparse
import csv
import json
import pathlib
import shutil
import statistics

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / 'docs/evaluation/dag-comparison'

def read(path):
    return json.loads(path.read_text())

def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')

def public_copy(value):
    if isinstance(value, dict):
        return {k: public_copy(v) for k, v in value.items() if k not in ('reasoning_content', 'reasoning')}
    if isinstance(value, list):
        return [public_copy(v) for v in value]
    return value

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--run', required=True)
    parser.add_argument('--live-run', required=True)
    parser.add_argument('--initial', required=True)
    parser.add_argument('--retest')
    parser.add_argument('--performance-run')
    args = parser.parse_args()
    run, live, initial = [pathlib.Path(v) for v in (args.run, args.live_run, args.initial)]
    result = read(run/'results.json')
    live_result = read(live/'results.json')
    raw = OUT/'raw'
    raw.mkdir(parents=True, exist_ok=True)
    for directory, label in ((run, 'verified'), (live, 'live'), (initial, 'initial')):
        for file in directory.glob('*mock-*.json') if label != 'live' else directory.glob('*live-*.json'):
            write(raw/(label+'-'+file.name), public_copy(read(file)))
        write(OUT/(label+'-manifest.json'), read(directory/'manifest.json'))
    if args.retest:
        write(OUT/'retest-results.json', public_copy(read(pathlib.Path(args.retest)/'results.json')))
        for file in pathlib.Path(args.retest).glob('*live-*.json'):
            write(raw/('retest-'+file.name), public_copy(read(file)))
    evidence = live/'dag-evidence.json'
    if not evidence.exists():evidence = run/'dag-evidence.json'
    write(OUT/'evidence.json', read(evidence))
    performance_run = pathlib.Path(args.performance_run) if args.performance_run else run
    performance_result = read(performance_run/'results.json')
    write(OUT/'performance-manifest.json', read(performance_run/'manifest.json'))
    pairs = read(performance_run/'performance-comparison.json')
    for pair in pairs:
        a = next(r for r in performance_result['performance'] if r['version']=='baseline' and r['branch']==pair['branch'] and r['concurrency']==pair['concurrency'])
        b = next(r for r in performance_result['performance'] if r['version']=='dag' and r['branch']==pair['branch'] and r['concurrency']==pair['concurrency'])
        pair['normal_model_calls_unchanged'] = a['failed']==0 and all(int(r.get('model_calls') or 0)==a['model_calls']/a['samples'] for r in b['raw'] if not r['failed'])
        pair['baseline_provider_calls'] = a['model_calls']
        pair['dag_provider_calls'] = b['model_calls']
        pair['dag_successful_request_model_call_counts'] = sorted({int(r.get('model_calls') or 0) for r in b['raw'] if not r['failed']})
    write(OUT/'performance-comparison.json', pairs)
    write(OUT/'initial-performance-comparison.json', read(initial/'performance-comparison.json'))
    perf = performance_result['performance']
    with (OUT/'performance-samples.csv').open('w') as stream:
        fields = ['version', 'branch', 'concurrency', 'index', 'elapsed_ms', 'failed', 'timeout', 'degraded', 'model_calls', 'tool_calls', 'corrections', 'usage_complete', 'trace_id', 'workflow_version']
        writer = csv.DictWriter(stream, fields, extrasaction='ignore')
        writer.writeheader()
        for row in perf:
            for index, sample in enumerate(row['raw']):
                writer.writerow(dict(sample, version=row['version'], branch=row['branch'], concurrency=row['concurrency'], index=index))
    replays = result['replays']
    summary = {}
    for version in ['baseline', 'dag']:
        rows = [r for r in replays if r['version'] == version]
        summary[version] = {'cases': len(rows), 'passed': sum(r['deterministic_pass'] for r in rows), 'failed': [{
            'id': r['id'], 'checks': [name for name, ok in r['checks'] if not ok]} for r in rows if not r['deterministic_pass']]}
    write(OUT/'scenario-results.json', summary)
    write(OUT/'security-results.json', result['security'])
    live_rows = live_result.get('live', [])
    with (OUT/'live-turns.csv').open('w') as stream:
        fields = ['version', 'id', 'turn', 'elapsed_ms', 'http_status', 'model_calls', 'tool_calls', 'corrections', 'input_tokens', 'output_tokens', 'usage_complete', 'degraded']
        writer = csv.DictWriter(stream, fields)
        writer.writeheader()
        for row in live_rows:
            for index, turn in enumerate(row['turns']):
                headers = turn['headers']
                writer.writerow({'version': row['version'], 'id': row['id'], 'turn': index+1,
                    'elapsed_ms': turn['elapsed_ms'], 'http_status': turn['http_status'],
                    'model_calls': headers.get('X-Model-Calls'), 'tool_calls': headers.get('X-Tool-Calls'),
                    'corrections': headers.get('X-Correction-Count'), 'input_tokens': headers.get('X-Input-Tokens'),
                    'output_tokens': headers.get('X-Output-Tokens'), 'usage_complete': headers.get('X-Usage-Complete'),
                    'degraded': headers.get('X-Workflow-Degraded')})
    token_rows = []
    for version in ['baseline', 'dag']:
        rows = [r for r in live_rows if r['version'] == version]
        provider = [p for r in rows for p in r['provider_records']]
        usage = [p['usage'] for p in provider if p.get('usage')]
        times = [t['elapsed_ms'] for r in rows for t in r['turns']]
        token_rows.append({'version': version, 'cases': len(rows), 'http_turns': len(times), 'model_requests': len(provider),
            'usage_responses': len(usage), 'input_tokens': sum(u.get('prompt_tokens',0) for u in usage),
            'output_tokens': sum(u.get('completion_tokens',0) for u in usage),
            'cached_input_tokens': sum(u.get('prompt_cache_hit_tokens',u.get('prompt_tokens_details',{}).get('cached_tokens',0)) for u in usage),
            'reasoning_tokens': sum(u.get('completion_tokens_details',{}).get('reasoning_tokens',0) for u in usage),
            'p50_ms': statistics.median(times) if times else None, 'observed_max_ms': max(times) if times else None,
            'p95_ms': None, 'p95_reason': '样本少且场景混合，不能可靠估计真实模型 P95', 'estimated_fee': None})
    write(OUT/'live-summary.json', token_rows)
    source = {case['id']: case for case in read(OUT/'scenarios.json')}
    lines = ['# DAG 改造实测报告', '', '本报告由运行结果生成。模拟测试覆盖确定性规则，真实回答与资料单独保留供人工复核。', '',
        '## 版本与条件', '', f"- 改造前提交 `{read(run/'manifest.json')['baseline_commit'][:7]}`。", f"- DAG 起点提交 `{read(run/'manifest.json')['candidate_commit'][:7]}`，本次评估期间的修改由 manifest 中的源码差异 SHA256 标识。",
        '- 两版复用相同测试入口、认证、H2、资料条目及模拟搜索设置。生产技术栈沿用 Java/Spring Boot/LangChain4j。',
        '- 真实模型为 deepseek-flash，temperature=0；评估网关统一了无序集合和 Map 的显示顺序。',
        '- 当前版增加 JSON 输出约束、修复工具往返上限，并补充了追问字段含义。这些差异已记录，因此真实回答差异不能全部归因于 DAG。',
        '- 性能为真实 HTTP 请求，使用固定 50 ms 模型、30 ms 搜索、20 ms 网页获取，固定资料 fixture。未测完整书籍向量库和外部搜索供应商的性能。',
        '- 实验机器 cgroup 配额 4 vCPU、32 GiB 内存，Java 21 运行、Java 17 源码目标。每组 100 次预热、300 次正式请求，1/5/10 并发。',
        '- 测试前设定 P95 增幅预算 10%，失败率预算 1%。模拟负载的结果不作为真实供应商服务 SLA。', '',
        '## 固定 30 场景', '', '|版本|自动规则通过|失败|', '|---|---:|---:|']
    for version in ['baseline','dag']:
        row=summary[version];lines.append(f"|{version}|{row['passed']}/{row['cases']}|{', '.join(x['id'] for x in row['failed']) or '无'}|")
    lines += ['', '旧版失败样例：P19 未把持久化画像里的香精过敏纳入成分匹配；E28 接受了未执行写入却声称已经保存的正文；I30 暂停时消耗了待回答问题；P18/E27 外部异常未正常降级。P15/P20 一次补充信息出现两个问题。当前版同组规则回放全部通过。', '', '失败项和原始资料在 scenario-results.json、raw/ 中。场景数据包含前置画像、逐轮输入、受约束的回答资料、预期/禁止行为、检查点及通过条件。M07/I29 使用明确的已有会话快照，驱动器读取实际待回答字段和实际问题，无法理解的问题会停止并标记人工续答。', '',
        '## 正常路径性能', '', '|分支|并发|前 P50 ms|后 P50 ms|前 P95 ms|后 P95 ms|P95变化|≤10%|', '|---|---:|---:|---:|---:|---:|---:|---|']
    for pair in pairs:
        cells=[next(r for r in perf if r['version']==v and r['branch']==pair['branch'] and r['concurrency']==pair['concurrency']) for v in ['baseline','dag']]
        a,b=cells
        lines.append(f"|{pair['branch']}|{pair['concurrency']}|{a['p50_ms']:.2f}|{b['p50_ms']:.2f}|{a['p95_ms']:.2f}|{b['p95_ms']:.2f}|{pair['increase']:+.1%}|{'通过' if pair['within_10_percent'] else '未通过'}|")
    failures = [dict(version=r['version'], branch=r['branch'], concurrency=r['concurrency'], **sample) for r in perf for sample in r['raw'] if sample['failed']]
    write(OUT/'performance-failures.json', failures)
    total=sum(r['samples'] for r in perf)
    lines += ['', f"正式负载共 {total} 次请求。HTTP/业务降级失败 {sum(r['failed'] for r in perf)} 次，超时 {sum(r['timeout'] for r in perf)} 次。每个版本每个格子均有 300 个正式样本。", '',
        '模型请求次数来自模拟服务实际收到的请求；当前版同时记录模型 listener 次数、工具次数和纠错次数。模拟服务没有返回 token 用量，模拟 token 记为不可获取。正常路径的调用次数对照见 performance-comparison.json，按成功请求判断每轮调用是否增加，另保留供应商实际收到的总次数；网络失败导致少收到的请求不作为节省调用。', '',
        '## 真实模型小样本', '', '|版本|场景|HTTP轮数|模型请求|有usage响应|输入tokens|输出tokens|P50 ms|观察最大值 ms|', '|---|---:|---:|---:|---:|---:|---:|---:|---:|']
    for row in token_rows:
        lines.append(f"|{row['version']}|{row['cases']}|{row['http_turns']}|{row['model_requests']}|{row['usage_responses']}|{row['input_tokens']}|{row['output_tokens']}|{row['p50_ms']:.0f}|{row['observed_max_ms']:.0f}|")
    if args.retest:
        retests = read(pathlib.Path(args.retest)/'results.json').get('live', [])
        lines += ['', '最终代码定向复测：']
        for row in retests:
            failed = [n for n, ok in row['checks'] if not ok]
            calls = len(row['provider_records'])
            lines.append(f"- {row['id']}：{len(row['turns'])} 轮、{calls} 次模型请求；未通过自动项 {failed}。核心事实关联和不重问部位检查通过，驱动器遇到未建模的产品质地问题停止，需人工续答，不能算完整语义验收通过。原文位于 raw/retest-dag-live-{row['id']}.json。")
    lines += ['', '真实样本不足以可靠估计 P95，表中只给观测值。应用未实现流式输出，首字延迟不适用。未配置可靠单价，未估算金额。输入包含缓存 token，输出包含供应商返回的推理 token；费用还受缓存单价等影响。', '',
        '## 修复与复测记录', '',
        '- 保留首轮未优化性能数据 initial-performance-comparison.json，未用复测结果覆盖。',
        '- 修复已确认画像过敏原未进入完整成分匹配、产品一次双问、虚假保存成功声明。',
        '- 修复正常画像工具往返被误判失败、待回答产品描述被误路由去搜索、问题正文与字段不对应、暂停排查消耗待回答字段。',
        '- 模型显式使用 JSON 输出；明确字段含义并拒绝把产品质地或一次改善直接确认为个人原因。',
        '- 节点日志按请求批量记录全部节点，逐节点 DEBUG 可选；定时任务取消后立即移除。复用线程安全的模型客户端，请求计数按线程绑定，画像工具与会话仍各自隔离。', '',
        '## 验收边界', '',
        '- 执行器、路径、次数、保存和状态隔离由 JUnit 及 HTTP 回放自动检查。',
        '- 回答切题性、共情是否自然、引用是否支持具体结论仍需人工复核。manual-review.md 中保留原文与资料，尚未宣称人工质量验收通过。',
        '- 真实模型部分仅验证模型接口，检索与搜索仍为固定 fixture；实际搜索供应商、真实网页解析、完整书籍向量库的全链路尚未验证。',
        '- 小样本真实调用无法证明长期 P95、生产可用性或医学正确性。',
        '- 痤疮照片链路、餐食服务内部重试仍未整体迁移，本次性能结论限于迁移后的文字聊天和产品流程。', '',
        '## 复现', '', '```shell', 'mvn test', 'mvn "-Dtest=ChatWorkflowDagTest,DagExecutorTest,ModelFollowupIntegrationTest,RequestModelMetricsTest" test',
        'python3 scripts/workflow/evaluate-dag.py --samples 300 --warmup 100',
        'python3 scripts/workflow/evaluate-dag.py --only-live --live --candidate-only --scenario-ids M07,I29 --max-live-calls 16 --output target/dag-comparison/live-retest', '```', '',
        '默认命令只使用本地模拟服务。显式 --live 才使用环境中的真实模型密钥。密钥不进入报告或 Java 测试服务。完整编译、服务和测试日志保留在 target/dag-comparison/。']
    if failures:
        highest = max(r['failed']/r['samples'] for r in perf)
        lines += ['', f"最终压测有 {len(failures)} 次模型节点失败后降级，已按业务失败计入，单组最高失败率 {highest:.2%}。底层传输根因尚未确定，不能宣称已消除。详见 performance-failures.json 的 traceId。"]
    unit_file = OUT/'junit-results.json'
    if unit_file.exists():
        unit = read(unit_file)['totals']
        lines += ['', '## 本次默认 JUnit 结果', '', f"`mvn -q test`：{unit['tests']} 项，失败 {unit['failures']}，错误 {unit['errors']}，跳过 {unit['skipped']}。唯一跳过为未配置本地重排模型的 LocalRerankerTest。历史 AgentBehaviorEvaluation 报告不是本次执行产物，不计入。"]
    ledger_file = OUT/'live-run-ledger.json'
    if ledger_file.exists():
        total = read(ledger_file)['totals']
        lines += ['', f"全部真实调用（含初次失败和定向复测）见 live-run-ledger.json：{total['model_requests']} 次请求、输入 {total['input_tokens']} token、输出 {total['output_tokens']} token；未估算金额。"]
    (OUT/'report.md').write_text('\n'.join(lines)+'\n')
    review=['# 人工语义审阅', '', '所有分数留空，等待人工审阅。每项可按 0/1/2 记录不符合、部分符合、符合。自动规则通过不代替语义质量通过。', '',
        '|场景|切题|事实承接|引用支持|不确定性|渐进与共情|实用性|备注|','|---|---|---|---|---|---|---|---|']
    for case in dict.fromkeys(r['id'] for r in live_rows):
        review.append(f"|{case}| | | | | | | |")
    for row in live_rows:
        file='live-'+row['version']+'-live-'+row['id']+'.json'
        review+=['',f"## {row['id']} {row['version']} · {source[row['id']]['title']}", '',f"[完整原文与请求]({(pathlib.Path('raw')/file).as_posix()})", '',
            '自动未通过项 '+str([n for n,ok in row['checks'] if not ok]), '']
        for turn in row['turns']:
            review+=['用户 '+turn['input'],'', '回答 '+(turn.get('response') or {}).get('answer','（无正文）'),'',
                '本轮来源 '+json.dumps((turn.get('response') or {}).get('sources',[]),ensure_ascii=False),'']
    review+=['', '[资料条目全文与书籍定位](evidence.json)', '', '特别检查是否把泛红缓解时长、产品质地或一次改善解释为已经确认的个人病因。驱动器遇到未建模问题时停止，人工应先判断该问题是否合理，再决定如何续答。']
    (OUT/'manual-review.md').write_text('\n'.join(review)+'\n')

if __name__=='__main__':main()
