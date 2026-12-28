#!/usr/bin/env bash
set -euo pipefail
repo_dir="$(cd "$(dirname "$0")/../.." && pwd)"
baseline_dir="$(mktemp -d "${TMPDIR:-/tmp}/skincare-dispatch.XXXXXX")"
tar -xzf "$repo_dir/docs/evaluation/dispatch/baseline-source.tar.gz" -C "$baseline_dir"
# 基线允许报告旧行为不达预期；改造版要求全部预期成立。模拟器、输入和测试商品相同。
(cd "$baseline_dir" && mvn -q -Dtest=DispatchReplayEvaluationTest -Ddispatch.baseline=true \
  "-Ddispatch.output=$baseline_dir/baseline-replay.json" test)
(cd "$repo_dir" && mvn -q -Dtest=DispatchReplayEvaluationTest,HandoffAblationTest test)
gzip -c "$baseline_dir/baseline-replay.json" > "$repo_dir/docs/evaluation/dispatch/baseline-replay.json.gz"
gzip -c "$repo_dir/target/dispatch-evaluation/replay.json" > "$repo_dir/docs/evaluation/dispatch/current-replay.json.gz"
cp "$repo_dir/target/dispatch-evaluation/handoff-ablation.json" "$repo_dir/docs/evaluation/dispatch/handoff-ablation.json"
python3 "$repo_dir/scripts/commerce/report-dispatch-evaluation.py" \
  --baseline "$repo_dir/docs/evaluation/dispatch/baseline-replay.json.gz" \
  --current "$repo_dir/docs/evaluation/dispatch/current-replay.json.gz" \
  --out "$repo_dir/docs/evaluation/dispatch"
