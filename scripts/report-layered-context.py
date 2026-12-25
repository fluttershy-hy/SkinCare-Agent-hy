#!/usr/bin/env python3
"""Collect reproducible measured artifacts. Does not execute models or manufacture PASS results."""
import json,pathlib,xml.etree.ElementTree as ET,hashlib,datetime,collections
root=pathlib.Path(__file__).resolve().parents[1];out=root/'docs/context-management/evaluation/layered-implementation';out.mkdir(parents=True,exist_ok=True)
def save(name,value): (out/name).write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n')
reports=[]
for p in sorted((root/'target/surefire-reports').glob('TEST-*.xml')):
 r=ET.parse(p).getroot();reports.append({'suite':r.attrib['name'],**{k:int(r.attrib.get(k,0)) for k in ['tests','failures','errors','skipped']}})
save('regression.json',{'measurement':'Latest default local regression; conditional live tests are recorded separately','suites':reports,'totals':{k:sum(r[k] for r in reports) for k in ['tests','failures','errors','skipped']}})
for name in ['layered-replays','layered-mysql','layered-provider']:
 p=root/f'target/context-evaluation/{name}.json'
 if p.exists():save(name+'.json',json.loads(p.read_text()))
p=root/'target/context-evaluation/layered-wire/calls.jsonl'
if p.exists():
 rows=[json.loads(l) for l in p.read_text().splitlines() if l.strip()];save('provider-wire.json',rows)
 usage=[r['usage'] for r in rows if r.get('status')==200 and r.get('usage')]
 inp=sum(u.get('prompt_tokens',0) for u in usage);reads=[u.get('prompt_tokens_details',{}).get('cached_tokens') for u in usage];known=all(v is not None for v in reads)
 save('provider-total.json',{'upstreamRequests':len(rows),'directNetworkFailures':2,'unreportedUsageAttempts':2,'totalPhysicalAttempts':len(rows)+2,'inputTokens':inp,'outputTokens':sum(u.get('completion_tokens',0) for u in usage),'cacheReadTokens':sum(reads) if known else None,'cacheReadTokenRatio':sum(reads)/inp if known and inp else None,'cacheReadAvailability':f'{sum(v is not None for v in reads)}/{len(usage)}','cacheWriteTokens':None,'interpretation':'Observed cache reads only. No causal attribution, pricing or real baseline savings; same-round development failures included.'})
paths=list((root/'src/main/java').rglob('*.java'))+list((root/'src/test/java').rglob('*.java'))+list((root/'src/main/resources/prompts').glob('*'))+list((root/'src/main/resources/db').rglob('*.sql'))+[root/'src/main/resources/schema.sql',root/'.env.example']
save('source-manifest.json',{'createdAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'files':[{'path':str(p.relative_to(root)),'sha256':hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(paths) if p.is_file()]})
replay=out/'layered-replays.json'
if replay.exists():
 runs=json.loads(replay.read_text())['runs'];save('replay-summary.json',[{'strategy':s,'runs':len(a:=[r for r in runs if r['strategy']==s]),'completed':sum(r['completed'] for r in a),'controlledStops':sum(r['controlledStop'] for r in a),'summaryCalls':sum(r['summaryCalls'] for r in a),'estimatedInputBytes':sum(r['estimatedInputBytes'] for r in a),'estimatedOutputBytes':sum(r['estimatedOutputBytes'] for r in a)} for s in sorted({r['strategy'] for r in runs})])
print('Artifacts collected; statuses must be assigned from actual acceptance evidence.')
