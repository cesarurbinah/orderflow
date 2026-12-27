#!/usr/bin/env bash
# Copia de PostgreSQL. Se conservan 7 días, en el mismo servidor.
set -euo pipefail
cd "$(dirname "$0")/.."
dir=/var/backups/orderflow
mkdir -p "$dir" && chmod 700 "$dir"
file="$dir/orderflow-$(date +%F-%H%M).sql.gz"
docker compose -f compose.prod.yaml exec -T postgres pg_dump -U orderflow orderflow | gzip > "$file.tmp"
mv "$file.tmp" "$file"
find "$dir" -name 'orderflow-*.sql.gz' -mtime +7 -delete
echo "Copia creada: $file"
