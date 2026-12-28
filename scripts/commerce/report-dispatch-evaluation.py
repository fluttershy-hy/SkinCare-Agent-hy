#!/usr/bin/env python3
"""仅聚合实际回放；字节不换算为 tokens，模拟协议耗时不当作生产性能。"""
import argparse, json, statistics, gzip
from pathlib import Path

p=argparse.ArgumentParser();p.add_argument('--baseline',required=True);p.add_argument('--current',required=True);p.add_argument('--out',required=True);args=p.parse_args()
def read_report(name):
 path=Path(name)
 if path.suffix=='.gz':
  with gzip.open(path,'rt',encoding='utf-8') as stream:return json.load(stream)
 return json.loads(path.read_text())
before=read_report(args.baseline);after=read_report(args.current)
assert {(r['id'],r['mode']) for r in before['cases']}=={(r['id'],r['mode']) for r in after['cases']}
def summary(data,mode):
 rows=[r for r in data['cases'] if r['mode']==mode];lat=sorted(r['elapsedMs'] for r in rows)
 return dict(samples=len(rows),businessPassed=sum(r['businessPassed'] for r in rows),constraintViolations=sum(r['constraintViolations'] for r in rows),modelCalls=sum(r['modelCalls'] for r in rows),toolCalls=sum(r['toolCalls'] for r in rows),modelRequestUtf8Bytes=sum(r['modelRequestUtf8Bytes'] for r in rows),protocolP50Ms=statistics.median(lat),protocolP95Ms=lat[max(0,__import__('math').ceil(.95*len(lat))-1)])
transfers=[h for r in after['cases'] for t in r['rounds'] for h in (t.get('collaboration') or {}).get('handoffs',[])]
raw=sum(h['rawUtf8Bytes'] for h in transfers);sent=sum(h['sentUtf8Bytes'] for h in transfers)
report={'source':'相同本机协议模拟器、30个固定场景、相同测试商品；非真实模型质量评分','before':{m:summary(before,m) for m in ['direct','single','supervisor']},'after':{m:summary(after,m) for m in ['direct','single','supervisor']},'handoff':{'count':len(transfers),'rawUtf8Bytes':raw,'sentUtf8Bytes':sent,'reduction':None if raw==0 else round(1-sent/raw,4)},'remainingFailures':[{'id':r['id'],'mode':r['mode'],'errors':r['errors']} for r in after['cases'] if not r['businessPassed']]}
out=Path(args.out);out.mkdir(parents=True,exist_ok=True);(out/'comparison.json').write_text(json.dumps(report,ensure_ascii=False,indent=2))
lines=['# 派发与回传固定回放对照','','下表均来自本机模拟协议回放，tokens 未提供。P50/P95 仅为这组本机回放耗时，不代表真实服务性能。','','| 版本 | 模式 | 业务预期通过 | 约束违规 | 模型请求 | 工具调用 | 模型请求 UTF-8 字节 |','| --- | --- | ---: | ---: | ---: | ---: | ---: |']
for version in ['before','after']:
 for mode,r in report[version].items():lines.append(f"| {version} | {mode} | {r['businessPassed']}/{r['samples']} | {r['constraintViolations']} | {r['modelCalls']} | {r['toolCalls']} | {r['modelRequestUtf8Bytes']} |")
lines+=['',f"专家回传 {len(transfers)} 次，原始载荷合计 {raw} 字节，实际载荷 {sent} 字节；这是回传载荷压缩量，不能直接换算成真实 token 节省。",'','## 逐题中文回放','','| 场景 | 输入顺序 | 改造前协作 | 改造后协作 | 改造前/后模型调用 |','| --- | --- | --- | --- | ---: |']
old={(r['id'],r['mode']):r for r in before['cases']}
for r in after['cases']:
 if r['mode']!='supervisor':continue
 b=old[r['id'],r['mode']];inputs=' → '.join(t['input'] for t in r['rounds']);lines.append(f"| {r['id']} {r['description']} | {inputs} | {'通过' if b['businessPassed'] else '未达预期'} | {'通过' if r['businessPassed'] else '未达预期'} | {b['modelCalls']} / {r['modelCalls']} |")
(out/'comparison.md').write_text('\n'.join(lines)+'\n')
# 原始回答、来源均在JSON；人工审核列保持待复核，不能用确定性通过数冒充回答质量。
review=['场景\t模式\t轮次\t用户输入\t切题性（人工待填）\t来源支持（人工待填）\t说明']
for r in after['cases']:
 for i,t in enumerate(r['rounds'],1):review.append(f"{r['id']}\t{r['mode']}\t{i}\t{t['input']}\t待复核\t待复核\t原始回答及依据见 current-replay.json.gz")
(out/'人工复核.tsv').write_text('\n'.join(review)+'\n')
print(json.dumps(report,ensure_ascii=False,indent=2))
