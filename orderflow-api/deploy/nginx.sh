#!/usr/bin/env bash
# Uso: nginx.sh acme <archivo del sitio que atiende el puerto 80>
#      nginx.sh site
# Si la configuración resultante no es válida, deja Nginx como estaba.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"

reload_or_restore() {
    if nginx -t; then
        systemctl reload nginx
    else
        echo "Configuración no válida: se restaura la anterior" >&2
        "$@"
        exit 1
    fi
}

case "${1:-}" in
    acme)
        target="$(readlink -f "${2:?Indica el archivo, p. ej. /etc/nginx/sites-enabled/carcredit}")"
        mkdir -p /var/www/orderflow-acme /etc/nginx/snippets
        cp "$here/nginx/orderflow-acme.conf" /etc/nginx/snippets/
        if grep -q "orderflow-acme.conf" "$target"; then
            echo "La ruta ya estaba añadida"
        else
            backup="/root/$(basename "$target").$(date +%s).bak"
            cp "$target" "$backup"
            sed -i '0,/server_name _;/s##&\n    include /etc/nginx/snippets/orderflow-acme.conf;#' "$target"
            grep -q "orderflow-acme.conf" "$target" || { echo "No se encontró 'server_name _;'" >&2; exit 1; }
            reload_or_restore cp "$backup" "$target"
            echo "Copia del archivo original: $backup"
        fi
        ;;
    site)
        ip="$(grep -E '^PUBLIC_IP=' "$here/../.env" | cut -d= -f2)"
        sed "s/__PUBLIC_IP__/$ip/" "$here/nginx/orderflow.conf" > /etc/nginx/sites-available/orderflow
        ln -sfn /etc/nginx/sites-available/orderflow /etc/nginx/sites-enabled/orderflow
        reload_or_restore rm /etc/nginx/sites-enabled/orderflow
        ;;
    *)
        echo "Uso: $0 acme <archivo> | site" >&2
        exit 1
        ;;
esac
