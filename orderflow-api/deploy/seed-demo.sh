#!/usr/bin/env bash
# Carga un catálogo de demostración en una base vacía. Requiere curl y jq.
set -euo pipefail
cd "$(dirname "$0")/.."
value() { grep -E "^$1=" .env | cut -d= -f2-; }
api=http://127.0.0.1:8090/api/v1

token="$(jq -n --arg e "$(value ORDERFLOW_ADMIN_EMAIL)" --arg p "$(value ORDERFLOW_ADMIN_PASSWORD)" \
    '{email: $e, password: $p}' \
    | curl -fsS "$api/auth/login" -H 'Content-Type: application/json' -d @- | jq -r .accessToken)"

[ "$(curl -fsS "$api/products" | jq .totalElements)" = 0 ] || { echo "Ya hay productos: no se carga nada"; exit 0; }

# Crea un recurso y devuelve su id, tomado de la cabecera Location.
create() {
    curl -fsS -D - -o /dev/null "$api/$1" -H "Authorization: Bearer $token" \
        -H 'Content-Type: application/json' -d "$2" \
        | tr -d '\r' | awk -F/ 'tolower($0) ~ /^location:/ {print $NF}'
}

product() { # sku nombre precio categoría unidades
    local id
    id="$(create products "{\"sku\":\"$1\",\"name\":\"$2\",\"price\":{\"amount\":$3,\"currency\":\"USD\"},\"categoryId\":$4}")"
    curl -fsS -o /dev/null "$api/products/$id/stock/operations" -H "Authorization: Bearer $token" \
        -H 'Content-Type: application/json' -d "{\"type\":\"RESTOCK\",\"quantity\":$5}"
    echo "  $2"
}

computers="$(create categories '{"name":"Computadores"}')"
accessories="$(create categories '{"name":"Accesorios"}')"
product LAP-001 "Portátil de 14 pulgadas" 899.00 "$computers" 25
product LAP-002 "Portátil de 16 pulgadas" 1299.00 "$computers" 10
product KEY-001 "Teclado mecánico" 79.90 "$accessories" 100
product MOU-001 "Ratón inalámbrico" 29.90 "$accessories" 150
product MON-001 "Monitor de 27 pulgadas" 259.00 "$accessories" 40
echo "Catálogo de demostración cargado"
