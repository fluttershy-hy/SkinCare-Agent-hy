#!/usr/bin/env bash
set -euo pipefail
# 从官方数据页核实的批量导出。可把已有官方文件直接交给 CatalogCli 离线导入。
destination="${1:-data/obf-export.csv.gz}"
mkdir -p "$(dirname "$destination")"
curl --fail --location --retry 2 --connect-timeout 15 --max-time 300 \
  'https://static.openbeautyfacts.org/data/en.openbeautyfacts.org.products.csv.gz' \
  --output "$destination.partial"
gzip --test "$destination.partial"
mv "$destination.partial" "$destination"
sha256sum "$destination"
