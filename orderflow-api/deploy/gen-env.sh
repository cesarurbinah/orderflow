#!/usr/bin/env bash
# Crea ../.env con secretos aleatorios. Uso: gen-env.sh <IP pública> <correo del administrador>
set -euo pipefail
cd "$(dirname "$0")/.."
[ $# -eq 2 ] || { echo "Uso: $0 <IP pública> <correo del administrador>" >&2; exit 1; }
[ ! -e .env ] || { echo ".env ya existe y no se sobrescribe" >&2; exit 1; }
umask 077
cat > .env <<EOF
PUBLIC_IP=$1
ORDERFLOW_ADMIN_EMAIL=$2
ORDERFLOW_ADMIN_PASSWORD=$(openssl rand -hex 16)
POSTGRES_PASSWORD=$(openssl rand -hex 24)
ORDERFLOW_JWT_SECRET=$(openssl rand -hex 32)
ORDERFLOW_METRICS_PASSWORD=$(openssl rand -hex 24)
GRAFANA_ADMIN_PASSWORD=$(openssl rand -hex 16)
EOF
echo "Creado $(pwd)/.env. Las contraseñas de administrador y de Grafana están dentro."
