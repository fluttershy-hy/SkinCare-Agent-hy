#!/usr/bin/env python3
"""Aggregate provider-reported usage. Missing usage/cache fields remain unknown."""
import json,pathlib,statistics,csv,datetime,hashlib
ROOT=pathlib.Path('docs/context-management/evaluation/cache-round1')
def read(name):
 p=ROOT/name
 return [json.loads(x) for x in p.read_text().splitlines() if x.strip()] if p.exists() else []
calls=read('model-calls.jsonl');turns=read('business-turns.jsonl')
for row in calls:
 u=row.get('usage')or{}
 if all(k in u for k in ['prompt_tokens','prompt_cache_hit_tokens','prompt_cache_miss_tokens']):
  assert u['prompt_tokens']==u['prompt_cache_hit_tokens']+u['prompt_cache_miss_tokens'],'Provider cache usage sum mismatch'
 if all(k in u for k in ['prompt_tokens','completion_tokens','total_tokens']):
  assert u['total_tokens']==u['prompt_tokens']+u['completion_tokens'],'Provider total usage sum mismatch'
def cached(u):
 a=u.get('prompt_cache_hit_tokens');b=(u.get('prompt_tokens_details')or{}).get('cached_tokens')
 if a is not None and b is not None and a!=b:raise ValueError('Conflicting provider cache fields')
 return a if a is not None else b
def aggregate(rows):
 valid=[r for r in rows if isinstance(r.get('usage'),dict) and isinstance(r['usage'].get('prompt_tokens'),int)]
 known=[r for r in valid if isinstance(cached(r['usage']),int)]
 total_input=sum(r['usage']['prompt_tokens'] for r in valid)
 denom=sum(r['usage']['prompt_tokens'] for r in known)
 hits=sum(cached(r['usage']) for r in known)
 return {'physical_calls':len(rows),'http_success':sum(r.get('status')==200 for r in rows),'usage_known_calls':len(valid),'cache_known_calls':len(known),'cache_field_coverage':len(known)/len(rows) if rows else None,'input_tokens':total_input,'output_tokens':sum(r['usage'].get('completion_tokens',0) for r in valid),'reasoning_tokens':sum((r['usage'].get('completion_tokens_details')or{}).get('reasoning_tokens',0) for r in valid),'cache_hit_tokens':hits,'cache_miss_tokens_on_known_calls':denom-hits,'token_weighted_cache_hit_rate':hits/denom if denom else None,'request_cache_hit_rate':sum(cached(r['usage'])>0 for r in known)/len(known) if known else None,'finish_length_calls':sum(r.get('finish_reason')=='length' for r in rows),'elapsed_ms_p50':statistics.median(r['elapsed_ms'] for r in rows) if rows else None}
report={'generated_at':datetime.datetime.now(datetime.timezone.utc).isoformat(),'counts':{'business_requests':len(turns),'model_calls':len(calls)},'groups':{},'by_case':{},'by_role':{},'by_position':{},'capability_probe_separate':json.loads((ROOT/'capability-probe.json').read_text()),'scope':'real authenticated /api/chat + production Java workflow/context code; synthetic users; frozen empty retrieval corpus; no expert/recommendation/image evaluation','pricing':'No verified current price applied; no currency savings claimed','quality':{}}
for g in 'ABC':
 rr=[r for r in calls if r.get('strategy')==g];tt=[t for t in turns if t['strategy']==g]
 a=aggregate(rr);a.update(business_requests=len(tt),business_http_200=sum(t.get('status')==200 for t in tt),business_degraded=sum(t.get('headers',{}).get('X-Workflow-Degraded')=='true' for t in tt),business_with_exception=sum('exception' in t for t in tt),app_reported_model_calls=sum(int(t.get('headers',{}).get('X-Model-Calls',0)) for t in tt),app_reported_input_tokens=sum(int(t.get('headers',{}).get('X-Input-Tokens',0)) for t in tt),app_reported_output_tokens=sum(int(t.get('headers',{}).get('X-Output-Tokens',0)) for t in tt),app_usage_complete_requests=sum(t.get('headers',{}).get('X-Usage-Complete')=='true' for t in tt),correction_count=sum(int(t.get('headers',{}).get('X-Correction-Count',0)) for t in tt),summary_calls=sum(r['role']=='SUMMARY' for r in rr),summary_length_calls=sum(r['role']=='SUMMARY' and r.get('finish_reason')=='length' for r in rr),tool_roundtrip_calls=sum(r.get('tool_results',0)>0 for r in rr),summary_committed_sessions=len({t['case'] for t in tt if t['summaryVersion']>0}),business_elapsed_ms_p50=statistics.median(t['elapsed_ms'] for t in tt) if tt else None)
 report['groups'][g]=a
 for c in range(1,5):report['by_case'][f'{g}-{c}']=aggregate([r for r in rr if r.get('case')==c])
 for role in sorted({r['role'] for r in rr}):report['by_role'][f'{g}-{role}']=aggregate([r for r in rr if r['role']==role])
 main=[r for r in rr if r['role']=='MAIN'];seen=set();first=[];later=[]
 for row in main:
  case=row.get('case')
  if case not in seen:first.append(row);seen.add(case)
  else:later.append(row)
 report['by_position'][f'{g}-MAIN_FIRST_OBSERVED']=aggregate(first)
 report['by_position'][f'{g}-MAIN_LATER']=aggregate(later)
checks=[]
for t in turns:
 if t['turn']==15 and t['case'] in [1,3,4]:
  answer=(t.get('response')or{}).get('answer','')
  required={1:['海风17'],3:['180','厚润'],4:['山茶29']}[t['case']]
  checks.append({'strategy':t['strategy'],'case':t['case'],'turn':t['turn'],'required_strings':required,'answer':answer,'passed':all(s in answer for s in required),'rubric':'Exact task fact retrieval, not clinical advice quality'})
report['quality']={'profile_storage_unchanged':sum(t['profileUnchanged'] for t in turns),'profile_storage_checks':len(turns),'post_deletion_storage_empty':sum(t['activePreferenceCount']==0 for t in turns if t['case']==4 and t['turn']>=9),'post_deletion_storage_checks':sum(t['case']==4 and t['turn']>=9 for t in turns),'fact_retrieval_checks':checks,'clinical_quality':'NOT_EVALUATED','deleted_preference_semantics':'Requires review of answers; storage empty alone does not establish correct model behavior'}
(ROOT/'summary.json').write_text(json.dumps(report,ensure_ascii=False,indent=2))
with (ROOT/'groups.csv').open('w',newline='') as f:
 keys=['strategy']+list(report['groups']['A']);w=csv.DictWriter(f,fieldnames=keys);w.writeheader()
 for g,v in report['groups'].items():w.writerow({'strategy':g,**v})
manifest={}
for p in [pathlib.Path('src/main/java/com/skincarecopilot/context/ContextGuard.java'),pathlib.Path('src/main/java/com/skincarecopilot/context/ContextOptimizationPolicy.java'),pathlib.Path('src/main/java/com/skincarecopilot/chat/ChatService.java'),pathlib.Path('src/main/java/com/skincarecopilot/chat/ConversationContextService.java'),pathlib.Path('src/test/java/com/skincarecopilot/chat/PromptCacheBenefitLiveTest.java'),pathlib.Path('scripts/context-management/cache-evaluation-gateway.py')]:manifest[str(p)]=hashlib.sha256(p.read_bytes()).hexdigest()
for pattern in ['src/main/java/com/skincarecopilot/context/*.java','src/main/java/com/skincarecopilot/preference/*.java','src/main/java/com/skincarecopilot/chat/*.java']:
 for p in pathlib.Path('.').glob(pattern):manifest[str(p)]=hashlib.sha256(p.read_bytes()).hexdigest()
for p in [pathlib.Path('pom.xml'),*pathlib.Path('scripts/context-management').glob('*cache*.py')]:manifest[str(p)]=hashlib.sha256(p.read_bytes()).hexdigest()
(ROOT/'source-manifest.json').write_text(json.dumps(manifest,indent=2))
print(json.dumps({'counts':report['counts'],'groups':report['groups'],'checks':checks},ensure_ascii=False,indent=2))
