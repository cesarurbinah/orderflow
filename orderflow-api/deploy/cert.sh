#!/usr/bin/env bash
# Certificado para la IP, con un Certbot aparte en Docker para no tocar el que usan los otros sitios.
# Uso: cert.sh staging | issue | renew
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
ip="$(grep -E '^PUBLIC_IP=' "$here/../.env" | cut -d= -f2)"
image=certbot/certbot:v5.11.0

certbot() {
    local config="$1"; shift
    docker run --rm -v "$config:/etc/letsencrypt" -v /var/www/orderflow-acme:/var/www/acme "$image" "$@"
}

request=(certonly --non-interactive --agree-tos --register-unsafely-without-email
    --preferred-profile shortlived --webroot --webroot-path /var/www/acme
    --ip-address "$ip" --cert-name orderflow)

case "${1:-}" in
    staging) certbot /tmp/orderflow-le-staging "${request[@]}" --staging ;;
    issue) certbot /etc/letsencrypt-orderflow "${request[@]}" ;;
    # El certificado dura unos 6 días: se intenta renovar dos veces al día.
    renew)
        certbot /etc/letsencrypt-orderflow renew --quiet
        nginx -t -q && systemctl reload nginx
        ;;
    *) echo "Uso: $0 staging | issue | renew" >&2; exit 1 ;;
esac
