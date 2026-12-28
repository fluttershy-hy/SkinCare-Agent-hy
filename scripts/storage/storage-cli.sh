#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
command=${1:-status}
if [ "$#" -gt 0 ]; then shift; fi
mvn -q -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/storage-classpath.txt
cp="target/classes:$(cat target/storage-classpath.txt)"
case "$command" in
  migrate) java -Xmx2g -cp "$cp" com.skincarecopilot.storage.StorageMigrationCli "$@" ;;
  index) java -Xmx4g -cp "$cp" com.skincarecopilot.knowledge.KnowledgeIndexCli "$@" ;;
  status) java -cp "$cp" com.skincarecopilot.knowledge.KnowledgeIndexCli status ;;
  *) echo '用法: storage-cli.sh migrate <H2文件> [报告路径] | index | status' >&2; exit 2 ;;
esac
