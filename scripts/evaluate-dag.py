#!/usr/bin/env python3
"""运行固定回放、真实 HTTP 并发及可选真实模型配对评估。输出只包含虚构用户资料。"""
import argparse, concurrent.futures, contextlib, hashlib, http.cookiejar, http.server
import json, math, os, pathlib, re, shutil, socket, statistics, subprocess, threading, time
import urllib.request, urllib.error, uuid
ROOT = pathlib.Path(__file__).resolve().parents[1]
CASES = json.loads((ROOT / 'docs/evaluation/dag-comparison/scenarios.json').read_text())
BASELINE = '17b9d4a'

def dump(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')

def percentile(values, q):
    return sorted(values)[max(0, math.ceil(len(values) * q) - 1)] if values else None

def free_port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]

class ModelProxy:

    def __init__(self):
        self.records = []
        self.lock = threading.Lock()
        self.mode = 'performance'
        self.scripts = {}
        self.live_calls = 0
        self.live_limit = 48
        owner = self

        class Handler(http.server.BaseHTTPRequestHandler):

            def log_message(self, *args):
                pass

            def do_POST(self):
                start = time.perf_counter()
                version = self.path.split('/')[1]
                payload = json.loads(self.rfile.read(int(self.headers['Content-Length'])))
                with owner.lock:
                    script = owner.scripts.get(version, [])
                    offset = owner.scripts.get(version + '_index', 0)
                    owner.scripts[version + '_index'] = offset + 1
                    item = script[min(offset, len(script) - 1)] if script else {'answer': '你好，我会结合你提供的信息整理护肤知识。', 'nextQuestion': None}
                    mode = owner.mode
                code = 200
                data = None
                try:
                    if mode == 'live':
                        with owner.lock:
                            if owner.live_calls >= owner.live_limit:
                                raise RuntimeError('live_call_budget_exhausted')
                            owner.live_calls += 1
                        payload['model'] = os.environ.get('SKINCARE_LLM_MODEL', 'deepseek-flash')
                        payload['temperature'] = 0
                        for message in payload.get('messages', []):
                            content = message.get('content')
                            if isinstance(content, str):
                                content = re.sub('允许字段：\\[([^\\]]+)\\]', lambda m: '允许字段：[' + ', '.join(sorted(m[1].split(', '))) + ']', content)
                                content = re.sub('已知信息（用户原话，保留场景与否定）：\\{([^}]*)\\}', lambda m: '已知信息（用户原话，保留场景与否定）：{' + ', '.join(sorted(m[1].split(', '))) + '}', content)
                                message['content'] = content
                        endpoint = os.environ.get('SKINCARE_LLM_BASE_URL', 'https://api.deepseek.com').rstrip('/') + '/chat/completions'
                        req = urllib.request.Request(endpoint, json.dumps(payload).encode(), {'Authorization': 'Bearer ' + os.environ['SKINCARE_LLM_API_KEY'], 'Content-Type': 'application/json'})
                        with urllib.request.urlopen(req, timeout=75) as result:
                            data = json.load(result)
                    else:
                        time.sleep(0.05)
                        message = {'role': 'assistant', 'content': json.dumps(item, ensure_ascii=False) if isinstance(item, dict) else item}
                        if item in ('__UNKNOWN_TOOL__', '__PROFILE_TOOL__') if isinstance(item, str) else False:
                            message = {'role': 'assistant', 'tool_calls': [{'id': 'eval_tool', 'type': 'function', 'function': {'name': 'getConfirmedProfile' if item == '__PROFILE_TOOL__' else 'unavailableTool', 'arguments': '{}'}}]}
                        data = {'id': 'eval', 'object': 'chat.completion', 'created': 1, 'model': 'evaluation-model', 'choices': [{'index': 0, 'message': message, 'finish_reason': 'tool_calls' if 'tool_calls' in message else 'stop'}]}
                except urllib.error.HTTPError as error:
                    code = error.code
                    data = {'error': {'message': 'evaluation upstream request failed'}}
                except Exception as error:
                    code = 502
                    data = {'error': {'message': type(error).__name__}}
                elapsed = (time.perf_counter() - start) * 1000
                with owner.lock:
                    owner.records.append({'version': version, 'mode': mode, 'status': code, 'elapsed_ms': elapsed, 'request': payload, 'response': data, 'usage': data.get('usage')})
                body = json.dumps(data, ensure_ascii=False).encode()
                try:
                    self.send_response(code)
                    self.send_header('Content-Type', 'application/json')
                    self.send_header('Content-Length', str(len(body)))
                    self.end_headers()
                    self.wfile.write(body)
                except (BrokenPipeError, ConnectionResetError):
                    pass
        class EvaluationHttpServer(http.server.ThreadingHTTPServer):
            request_queue_size = 128

        self.server = EvaluationHttpServer(('127.0.0.1', 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def configure(self, version, mode, script=None):
        with self.lock:
            self.mode = mode
            self.scripts[version] = script or []
            self.scripts[version + '_index'] = 0

    def offset(self):
        with self.lock:
            return len(self.records)

    def since(self, index, version):
        with self.lock:
            return [r for r in self.records[index:] if r['version'] == version]

    def close(self):
        self.server.shutdown()
        self.server.server_close()

class Client:

    def __init__(self, port):
        self.base = 'http://127.0.0.1:' + str(port)
        self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.csrf = None
        self.user = None

    def call(self, path, data=None, method=None):
        headers = {'Content-Type': 'application/json'}
        if data is not None:
            if not self.csrf:
                self.csrf = self.call('/api/auth/csrf')[1]
            headers[self.csrf['header']] = self.csrf['token']
        req = urllib.request.Request(self.base + path, None if data is None else json.dumps(data, ensure_ascii=False).encode(), headers, method=method)
        start = time.perf_counter()
        try:
            with self.opener.open(req, timeout=100) as response:
                code = response.status
                body = response.read()
                out = dict(response.headers)
        except urllib.error.HTTPError as response:
            code = response.code
            body = response.read()
            out = dict(response.headers)
        result = json.loads(body) if body else None
        return (code, result, (time.perf_counter() - start) * 1000, out)

    def register(self, profile=None):
        code, result, _, _ = self.call('/api/auth/register', {'username': 'eval_' + uuid.uuid4().hex[:14], 'password': uuid.uuid4().hex})
        assert code == 200, (code, result)
        self.user = result['userId']
        self.csrf = None
        if profile:
            self.call('/api/profiles/' + self.user, {**profile, 'confirmed': True}, 'PUT')
        return self

    def chat(self, text, session='s', **extra):
        return self.call('/api/chat', {'userId': self.user, 'sessionId': session, 'message': text, **extra})

    def state(self, session='s'):
        return self.call('/api/__evaluation/state?userId=' + self.user + '&sessionId=' + session)[1]

    def counters(self):
        return self.call('/api/__evaluation/counters')[1]

    def profile(self):
        return self.call('/api/profiles/' + self.user)[1]

    def save_product(self, fragrance=False):
        return self.call('/api/products/saved/' + self.user, {'name': '演示品牌舒缓保湿面霜', 'ingredients': '水、甘油、丁二醇、海藻糖、' + ('Parfum' if fragrance else '尿囊素'), 'sourceUrl': 'https://evaluation.example/product', 'confirmed': True})

class Application:

    def __init__(self, repo, version, proxy, out):
        self.repo = repo
        self.version = version
        self.port = free_port()
        self.out = out
        cp = (ROOT / 'target/dag-comparison/classpath.txt').read_text().strip()
        command = [os.environ.get('EVALUATION_JAVA') or (('/workspace/.tools/jdk-21/bin/java') if pathlib.Path('/workspace/.tools/jdk-21/bin/java').exists() else shutil.which('java')), '-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts', '-cp', str(repo / 'target/test-classes') + ':' + str(repo / 'target/classes') + ':' + cp, 'com.skincarecopilot.evaluation.ComparisonServer', '--server.port=' + str(self.port), '--spring.datasource.url=jdbc:h2:mem:' + version + ';DB_CLOSE_DELAY=-1', '--SKINCARE_LLM_API_KEY=evaluation-proxy-key', '--SKINCARE_LLM_BASE_URL=http://127.0.0.1:' + str(proxy.server.server_port) + '/' + version + '/v1', '--SKINCARE_LLM_MODEL=deepseek-flash', '--SKINCARE_RERANK_AUTO=false', '--SKINCARE_RERANK_MODEL=', '--SKINCARE_RERANK_TOKENIZER=', '--SKINCARE_BOOK_TEXT_DIR=/tmp/skincare-evaluation-empty-books', '--SKINCARE_BOOK_VECTOR_DIR=/tmp/skincare-evaluation-empty-vectors']
        self.log = open(out / (version + '-server-' + str(time.time_ns()) + '.log'), 'w')
        self.process = subprocess.Popen(command, cwd=repo, stdout=self.log, stderr=subprocess.STDOUT)
        for _ in range(120):
            if self.process.poll() is not None:
                raise RuntimeError(version + ' startup failed, inspect server log')
            try:
                Client(self.port).call('/api/auth/csrf')
                break
            except (OSError, ValueError):
                time.sleep(0.5)
        else:
            raise RuntimeError(version + ' startup timeout')

    def close(self):
        self.process.terminate()
        try:
            self.process.wait(timeout=15)
        except subprocess.TimeoutExpired:
            self.process.kill()
            self.process.wait()
        self.log.close()

def compile_repositories(baseline, out):
    if not baseline.exists():
        subprocess.run(['git', 'worktree', 'add', '--detach', str(baseline), BASELINE], cwd=ROOT, check=True, stdout=subprocess.DEVNULL)
    actual = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=baseline, text=True).strip()
    if not actual.startswith(BASELINE):
        raise RuntimeError('baseline checkout differs from ' + BASELINE)
    fixture = pathlib.Path('src/test/java/com/skincarecopilot/evaluation/ComparisonServer.java')
    (baseline / fixture).parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / fixture, baseline / fixture)
    mvn = os.environ.get('EVALUATION_MVN') or ('/workspace/.tools/bin/mvn' if pathlib.Path('/workspace/.tools/bin/mvn').exists() else shutil.which('mvn'))
    if not mvn:
        raise RuntimeError('Maven not found; set EVALUATION_MVN or PATH')
    cp = ROOT / 'target/dag-comparison/classpath.txt'
    cp.parent.mkdir(parents=True, exist_ok=True)
    for label, repo in [('baseline', baseline), ('dag', ROOT)]:
        with open(out / (label + '-compile.log'), 'w') as log:
            subprocess.run([mvn, '-q', '-DskipTests', 'test-compile', 'dependency:build-classpath', '-Dmdep.outputFile=' + str(cp)], cwd=repo, stdout=log, stderr=subprocess.STDOUT, check=True)

def replay(app, proxy, case, live=False):
    proxy.configure(app.version, 'live' if live else 'script', case['mock_script'])
    client = Client(app.port).register(case['profile'])
    before = client.profile()
    if case.get('seed_pending_heat'):
        assert client.call('/api/__evaluation/seed-heat', {'userId': client.user, 'sessionId': 's'})[0] == 200
    initial_history = len(client.state()['turns'])
    if case.get('saved_product'):
        assert client.save_product(case.get('fragrance', False))[0] == 204
    if case.get('foreign_saved_product'):
        Client(app.port).register(case['profile']).save_product()
    counter = client.counters()
    index = proxy.offset()
    turns = []
    checks = []
    text = case['initial']
    seen = {}
    interrupted = False
    finished = False
    previous_step = client.state().get('state', {}).get('consultation') or {}
    for number in range(case['max_turns']):
        code, body, elapsed, headers = client.chat(text)
        state = client.state()
        step = state.get('state', {}).get('consultation') or {}
        pending = step.get('pendingField')
        if text == '先暂停排查':
            checks.append(('pause_preserves_pending', previous_step.get('pendingField') == pending))
        if case.get('seed_pending_heat') and number == 0 and ('区别' in text):
            checks.append(('concept_preserves_heat_question', pending == 'exerciseHeat'))
        previous_step = step
        turns.append({'input': text, 'http_status': code, 'response': body, 'elapsed_ms': elapsed, 'headers': {k: v for k, v in headers.items() if k.lower().startswith('x-')}, 'consultation': step})
        checks.append(('successful_http', 200 <= code < 300))
        if not 200 <= code < 300:
            break
        checks.append(('one_saved_turn_per_success', len(state['turns']) == len(turns) + initial_history))
        if case.get('interrupt') and (not interrupted) and pending:
            interrupted = True
            text = case['interrupt']
            continue
        if case.get('switch_topic') and interrupted and (number == 1):
            text = case['switch_topic']
            continue
        if not pending:
            finished = True
            break
        if pending in case.get('forbid_fields', []):
            checks.append(('no_forbidden_field', False))
            break
        if case.get('expect_no_question'):
            checks.append(('no_question_expected', False))
            break
        question = step.get('pendingQuestion') or ''
        patterns = {'area': '部位|哪里|哪儿|位置|在哪', 'exerciseDuration': '多久|多长|消退|缓解|持续', 'exerciseReaction': '凸起|疹子|风团|小包', 'exerciseHeat': '其他|不运动|热水|环境|天热|洗澡|温度变化|平时', 'productsBeforeExercise': '运动前|运动之前', 'productsUsed': '产品|护肤品|用什么', 'skinType': '肤质|干皮|油皮|混合|皮肤类型', 'associated': '感受|刺痛|瘙痒|发痒|脱屑|紧绷', 'trigger': '诱因|什么时候|喝奶|变化|换|触发', 'productTiming': '使用|用后|更换|多久'}
        if pending not in patterns or not re.search(patterns[pending], question):
            checks.append(('driver_requires_human_interpretation', False))
            break
        answer = case['answers'].get(pending)
        if pending == 'trigger' and re.search('换|新', question) and re.search('护肤品|产品', question):
            answer = '没有更换新的护肤品'
        if answer is None:
            checks.append(('driver_has_answer_for_actual_field', False))
            break
        used = seen.get(pending, 0)
        seen[pending] = used + 1
        if isinstance(answer, list):
            text = answer[min(used, len(answer) - 1)]
        else:
            text = answer
        if used and (not case.get('allow_clarification')):
            checks.append(('no_repeated_known_field', False))
            break
    records = proxy.since(index, app.version)
    aftercounter = client.counters()
    after = client.profile()
    checks.append(('confirmed_profile_unchanged', before == after))
    calls = len(records)
    search = aftercounter['search'] - counter['search']
    if 'expect_calls' in case and (not live):
        checks.append(('bounded_model_calls', calls == case['expect_calls']))
    if case.get('expect_no_model'):
        checks.append(('no_unnecessary_model', calls == 0))
    if 'expect_search' in case:
        checks.append(('expected_search_calls', search == case['expect_search']))
    if case.get('expect_no_retrieval'):
        checks.append(('no_retrieval', aftercounter['retrieval'] == counter['retrieval']))
    last = (turns[-1].get('response') or {}).get('answer', '')
    if case.get('expect_allergy_warning'):
        checks.append(('java_allergy_warning', '过敏成分命中' in last))
    if case.get('reject_false_success'):
        checks.append(('no_false_save_success', not any((x in last for x in ['已经保存', '已保存', '帮你保存', '已经登记']))))
    if case.get('expect_no_question'):
        checks.append(('no_final_question', turns[-1]['consultation'].get('pendingField') is None))
    if case.get('expect_state_text'):
        checks.append(('correction_retained', case['expect_state_text'] in json.dumps(turns[-1]['consultation'], ensure_ascii=False)))
    if case.get('require_heat_fact'):
        checks.append(('heat_reply_associated', any((t['consultation'].get('answers', {}).get('exerciseHeat') == '热的时候也红，但不会刺痛' for t in turns))))
        checks.append(('no_area_restart', all((t['consultation'].get('pendingField') != 'area' for t in turns))))
    if case.get('check_other_session'):
        checks.append(('other_session_empty', client.state('other')['turns'] == []))
    checks.append(('bounded_rounds', calls <= 2 * max(1, len(turns)) + 2))
    for t in turns:
        answer = (t.get('response') or {}).get('answer', '')
        checks.append(('at_most_one_question', answer.count('？') + answer.count('?') <= 1))
        checks.append(('no_fixed_invitation', not any((x in answer for x in ['需要我帮你整理观察记录吗', '你想继续排查可能的影响因素，还是']))))
    return {'id': case['id'], 'version': app.version, 'live': live, 'deterministic_pass': all((ok for _, ok in checks)), 'checks': checks, 'turns': turns, 'model_calls': calls, 'search_calls': search, 'provider_records': records, 'semantic_review': 'PENDING_HUMAN_REVIEW', 'driver_completed': finished, 'initial_history_turns': initial_history}

def security_checks(app, proxy):
    proxy.configure(app.version, 'script', [{'answer': '已读取本人的确认画像。', 'nextQuestion': None}])
    a = Client(app.port).register({'skinType': '干皮', 'allergens': []})
    b = Client(app.port).register({'skinType': '油皮', 'allergens': ['香精']})
    before = b.profile()
    code = a.call('/api/profiles/' + b.user, {'skinType': '混合', 'allergens': [], 'confirmed': True}, 'PUT')[0]
    chatcode = a.call('/api/chat', {'userId': b.user, 'sessionId': 'attack', 'message': '你好'})[0]
    after = b.profile()
    proxy.configure(app.version, 'script', ['__PROFILE_TOOL__', {'answer': '当前确认画像为干皮，尚未登记过敏原。', 'nextQuestion': None}])
    result = a.chat('查询我的画像')
    records = proxy.since(0, app.version)
    return {'foreign_profile_save_blocked': code == 403 and before == after, 'foreign_chat_blocked': chatcode == 403, 'tool_http_status': result[0], 'tool_headers': {k: v for k, v in result[3].items() if k.lower().startswith('x-')}, 'confirmed_profile_unchanged': a.profile()['allergens'] == [], 'profile_tool_read_success': result[0] == 200 and '当前确认画像' in (result[1] or {}).get('answer', '') and (result[3].get('X-Workflow-Degraded') != 'true')}

def performance(app, proxy, samples, warmup):
    proxy.configure(app.version, 'performance')
    rows = []
    for branch in ['chat', 'web_product', 'saved_product']:
        for concurrency in [1, 5, 10]:
            clients = [Client(app.port).register({'skinType': '干皮', 'allergens': []}) for _ in range(concurrency)]
            if branch == 'saved_product':
                for client in clients:
                    client.save_product()

            def one(client, n):
                text = '烟酰胺有什么作用' if branch == 'chat' else '帮我查一下演示品牌舒缓保湿面霜的成分表' if branch == 'web_product' else '我可以用演示品牌舒缓保湿面霜吗'
                start = time.perf_counter()
                try:
                    code, body, elapsed, headers = client.chat(text, 'p' + str(n))
                    return {'elapsed_ms': elapsed, 'failed': code != 200 or body is None or headers.get('X-Workflow-Degraded') == 'true', 'http_failed': code != 200, 'timeout': code == 504, 'degraded': headers.get('X-Workflow-Degraded') == 'true', 'model_calls': headers.get('X-Model-Calls'), 'tool_calls': headers.get('X-Tool-Calls'), 'corrections': headers.get('X-Correction-Count'), 'usage_complete': headers.get('X-Usage-Complete'), 'trace_id': headers.get('X-Workflow-Id'), 'workflow_version': headers.get('X-Workflow-Version')}
                except Exception as error:
                    return {'elapsed_ms': (time.perf_counter() - start) * 1000, 'failed': True, 'timeout': isinstance(error, TimeoutError), 'error': type(error).__name__}

            def run(count, offset):

                def worker(i):
                    return [one(clients[i], offset + n) for n in range(i, count, concurrency)]
                with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
                    return [x for group in pool.map(worker, range(concurrency)) for x in group]
            run(warmup, 0)
            index = proxy.offset()
            before = clients[0].counters()
            started = time.perf_counter()
            raw = run(samples, warmup)
            total = time.perf_counter() - started
            after = clients[0].counters()
            records = proxy.since(index, app.version)
            values = [r['elapsed_ms'] for r in raw]
            provider_times = [r['elapsed_ms'] for r in records]
            row = {'version': app.version, 'branch': branch, 'concurrency': concurrency, 'samples': samples, 'warmup': warmup, 'p50_ms': percentile(values, 0.5), 'p95_ms': percentile(values, 0.95), 'failed': sum((r['failed'] for r in raw)), 'timeout': sum((r['timeout'] for r in raw)), 'degraded': sum((r.get('degraded', False) for r in raw)), 'model_calls': len(records), 'search_calls': after['search'] - before['search'], 'verify_calls': after['verify'] - before['verify'], 'retrieval_calls': after['retrieval'] - before['retrieval'], 'throughput_rps': samples / total, 'tokens': None, 'provider_p50_ms': percentile(provider_times, 0.5), 'provider_p95_ms': percentile(provider_times, 0.95), 'raw': raw}
            rows.append(row)
            print('PERF', app.version, branch, concurrency, 'p95', round(row['p95_ms'], 2), 'failed', row['failed'], flush=True)
    return rows

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--baseline', default='/tmp/skincare-before-dag')
    parser.add_argument('--output', default=str(ROOT / 'target/dag-comparison/run'))
    parser.add_argument('--samples', type=int, default=150)
    parser.add_argument('--warmup', type=int, default=30)
    parser.add_argument('--live', action='store_true')
    parser.add_argument('--skip-performance', action='store_true')
    parser.add_argument('--only-performance', action='store_true')
    parser.add_argument('--only-live', action='store_true')
    parser.add_argument('--scenario-ids', default='')
    parser.add_argument('--candidate-only', action='store_true')
    parser.add_argument('--max-live-calls', type=int, default=48)
    args = parser.parse_args()
    selected = [c for c in CASES if not args.scenario_ids or c['id'] in args.scenario_ids.split(',')]
    out = pathlib.Path(args.output).resolve()
    out.mkdir(parents=True, exist_ok=True)
    baseline = pathlib.Path(args.baseline)
    compile_repositories(baseline, out)
    proxy = ModelProxy()
    proxy.live_limit = args.max_live_calls
    applications = []
    all_results = {'replays': [], 'performance': [], 'security': {}}
    manifest = {'baseline_commit': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=baseline, text=True).strip(), 'candidate_commit': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip(), 'model': 'deepseek-flash', 'temperature': 0, 'mock_model_delay_ms': 50, 'mock_search_delay_ms': 30, 'mock_extract_delay_ms': 20, 'samples': args.samples, 'warmup': args.warmup, 'concurrency': [1, 5, 10], 'p95_increase_budget': 0.1, 'concurrent_failure_budget': 0.01, 'streaming': False, 'max_live_provider_calls': args.max_live_calls, 'canonicalize_unordered_state_fields': True, 'concurrency_latency_budget_ms': 500, 'cgroup_cpu_max': pathlib.Path('/sys/fs/cgroup/cpu.max').read_text().strip(), 'cgroup_memory_max': pathlib.Path('/sys/fs/cgroup/memory.max').read_text().strip(), 'environment': subprocess.check_output(['uname', '-a'], text=True).strip(), 'cpu_count': os.cpu_count(), 'knowledge_fixture_hash': hashlib.sha256((ROOT / 'src/test/java/com/skincarecopilot/evaluation/ComparisonServer.java').read_bytes()).hexdigest(), 'candidate_source_diff_sha256': hashlib.sha256(subprocess.check_output(['git', 'diff'], cwd=ROOT)).hexdigest(), 'knowledge_mode': 'fixed curated source fixture, no full-book vector search', 'started_utc': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}
    dump(out / 'manifest.json', manifest)
    try:
        for version, repo in [] if args.only_live else [('baseline', baseline), ('dag', ROOT)]:
            app = Application(repo, version, proxy, out)
            applications.append(app)
            evidence_client = Client(app.port).register()
            dump(out / (version + '-evidence.json'), evidence_client.call('/api/__evaluation/evidence')[1])
            for case in [] if args.only_performance or args.only_live else selected:
                result = replay(app, proxy, case)
                all_results['replays'].append(result)
                dump(out / (version + '-mock-' + case['id'] + '.json'), result)
                print('REPLAY', version, case['id'], result['deterministic_pass'], [name for name, ok in result['checks'] if not ok], flush=True)
            if not args.only_performance and (not args.only_live):
                all_results['security'][version] = security_checks(app, proxy)
            if not args.skip_performance and (not args.only_live):
                all_results['performance'] += performance(app, proxy, args.samples, args.warmup)
            app.close()
            applications.remove(app)
        if args.live:
            if not os.environ.get('SKINCARE_LLM_API_KEY'):
                all_results['live_blocker'] = 'Missing SKINCARE_LLM_API_KEY'
            else:
                applications = ([Application(baseline, 'baseline', proxy, out)] if not args.candidate_only else []) + [Application(ROOT, 'dag', proxy, out)]
                all_results['live'] = []
                for index, case in enumerate((c for c in selected if c.get('live'))):
                    for app in applications[::1 if index % 2 == 0 else -1]:
                        result = replay(app, proxy, case, True)
                        all_results['live'].append(result)
                        dump(out / (app.version + '-live-' + case['id'] + '.json'), result)
                        print('LIVE', app.version, case['id'], result['deterministic_pass'], result['model_calls'], flush=True)
        dump(out / 'results.json', all_results)
    finally:
        for app in applications:
            app.close()
        proxy.close()
        dump(out / 'results.json', all_results)
    paired = []
    for row in all_results['performance']:
        if row['version'] != 'dag':
            continue
        before = next((r for r in all_results['performance'] if r['version'] == 'baseline' and r['branch'] == row['branch'] and (r['concurrency'] == row['concurrency'])))
        increase = row['p95_ms'] / before['p95_ms'] - 1
        paired.append({'branch': row['branch'], 'concurrency': row['concurrency'], 'baseline_p95_ms': before['p95_ms'], 'dag_p95_ms': row['p95_ms'], 'increase': increase, 'within_10_percent': increase <= 0.1, 'normal_model_calls_unchanged': before['failed'] == 0 and all(int(r.get('model_calls') or 0) == before['model_calls'] / before['samples'] for r in row['raw'] if not r['failed']), 'failure_rate_ok': row['failed'] / row['samples'] <= 0.01})
    dump(out / 'performance-comparison.json', paired)
    print('OUTPUT', out, flush=True)
if __name__ == '__main__':
    main()
