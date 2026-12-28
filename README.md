# OrderFlow

[![CI](https://github.com/cesarurbinah/orderflow/actions/workflows/ci.yml/badge.svg)](https://github.com/cesarurbinah/orderflow/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F)
[![Licencia MIT](https://img.shields.io/badge/licencia-MIT-blue)](LICENSE)

Backend de pedidos e inventario con Java 21 y Spring Boot: un **monolito modular** que no vende más de lo que hay, publica sus eventos en Kafka y se puede usar desde un agente de IA.

**[Probar la demo en vivo](https://86.48.24.91/swagger-ui.html)**

## Qué demuestra

- **Concurrencia:** bloqueo optimista, reintentos e idempotencia, para que pedidos simultáneos o repetidos no sobrevendan ni se dupliquen.
- **Eventos fiables:** outbox con Spring Modulith, Kafka, consumidor idempotente y *dead letter topic*.
- **Seguridad:** JWT con refresh tokens rotativos, límites de intentos en Redis, verificación y recuperación por correo.
- **IA:** servidor MCP con claves personales y permisos acotados.
- **Operación:** métricas y panel de Grafana, imagen publicada desde CI, HTTPS y copias de seguridad en un VPS.
- **Pruebas:** más de 150, con Testcontainers sobre PostgreSQL, Redis, Kafka y un servidor SMTP.

## Probar la demo

1. Abre [Swagger UI](https://86.48.24.91/swagger-ui.html) y crea una cuenta en `POST /api/v1/auth/register`.
2. Inicia sesión en `/api/v1/auth/login`, copia el `accessToken` y pégalo en **Authorize**.
3. Consulta el catálogo en `GET /api/v1/products`.
4. Crea un pedido en `POST /api/v1/orders` con el `id` de un producto: `{"lines":[{"productId":1,"quantity":2}]}`.

El pedido queda `PENDING` y, como confirmar es cosa de un administrador, puedes cancelarlo o esperar 30 minutos a que venza.

Es una demo: **no uses una contraseña real**, los datos pueden borrarse y no se envían correos (las cuentas nacen verificadas y la recuperación de contraseña no llega).

## Arquitectura

```mermaid
flowchart LR
    client([Cliente HTTP]) --> security[security<br/>JWT, claves y límites]
    agent([Agente de IA]) --> security
    security --> catalog & inventory & orders & notifications & mcp
    mcp --> catalog & orders
    orders --> inventory & catalog
    inventory --> catalog
    catalog & inventory & orders & security & notifications --> db[(PostgreSQL)]
    security --> redis[(Redis)]
    orders -->|eventos| kafka[(Kafka)]
    kafka --> notifications
    security & notifications --> smtp[SMTP]
```

Es un solo servicio desplegable, con un paquete por módulo y una capa `common` compartida. Un módulo usa los servicios de otro, nunca sus repositorios.

## Stack

- Java 21, Spring Boot, Spring Data JPA, Bean Validation
- PostgreSQL 17 con migraciones Flyway (Hibernate solo valida el esquema)
- Redis 8 para limitar los intentos de autenticación
- Kafka 4 y Spring Modulith (outbox) para los eventos de pedidos; correo por SMTP
- Spring Security con JWT (HS256) y roles `ADMIN` / `CUSTOMER`
- Errores en formato `ProblemDetail` (RFC 9457)
- Servidor MCP con Spring AI, claves personales e `Idempotency-Key`
- JUnit 5, Mockito, AssertJ y Testcontainers
- Observabilidad: Micrometer, Prometheus y Grafana; logs JSON (ECS) y `X-Request-ID`
- OpenAPI con Swagger UI, Docker multietapa y GitHub Actions

## Ejecutar en local

Para probarlo solo necesitas Docker:

```bash
cd orderflow-api
ORDERFLOW_ADMIN_EMAIL=admin@orderflow.local ORDERFLOW_ADMIN_PASSWORD='change-me-please' \
  docker compose -f compose.full.yaml up --build
```

Abre <http://localhost:8080/swagger-ui.html>, inicia sesión en `/api/v1/auth/login` y pega el token en **Authorize**.

Para desarrollar necesitas además JDK 21:

```bash
cd orderflow-api
./mvnw spring-boot:run   # Spring Boot levanta PostgreSQL, Redis, Kafka y Mailpit con compose.yaml
./mvnw verify            # pruebas unitarias y de integración (Testcontainers)
```

Al arrancar la aplicación siempre se ejecuta `docker compose up`, y al detenerla se paran los contenedores (los datos de PostgreSQL se conservan).

### Configuración

Los secretos se leen de variables de entorno; ninguno está en el repositorio.

| Variable | Para qué |
|----------|----------|
| `ORDERFLOW_JWT_SECRET` | Clave de firma (mínimo 32 bytes). Sin ella se genera una aleatoria en cada arranque. |
| `ORDERFLOW_ADMIN_EMAIL` / `ORDERFLOW_ADMIN_PASSWORD` | Crea el primer administrador al arrancar. |

```bash
ORDERFLOW_ADMIN_EMAIL=admin@orderflow.local ORDERFLOW_ADMIN_PASSWORD='change-me-please' ./mvnw spring-boot:run

TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@orderflow.local","password":"change-me-please"}' | jq -r .accessToken)
```

## Autenticación y permisos

El inicio de sesión devuelve un `accessToken` (15 minutos) y un `refreshToken` de un solo uso. La sesión dura como máximo 7 días.

```bash
# Renovar: devuelve un par nuevo y el refresh token anterior deja de servir
curl -X POST localhost:8080/api/v1/auth/refresh -H 'Content-Type: application/json' -d '{"refreshToken":"..."}'
# Cerrar la sesión
curl -X POST localhost:8080/api/v1/auth/logout -H 'Content-Type: application/json' -d '{"refreshToken":"..."}'
```

El cliente debe renovar de una en una: enviar dos veces el mismo refresh token se trata como un robo y cierra la sesión. Tras el `logout`, el token de acceso ya emitido sigue valiendo hasta que vence.

| Operación | Anónimo | CUSTOMER | ADMIN |
|-----------|:-------:|:--------:|:-----:|
| Registrarse e iniciar sesión | ✓ | ✓ | ✓ |
| Leer el catálogo | ✓ | ✓ | ✓ |
| Modificar el catálogo y el stock | | | ✓ |
| Crear, ver y cancelar pedidos | | solo los propios | todos |
| Confirmar pedidos | | | ✓ |

## Límite de intentos

| Qué se cuenta | Límite por defecto | Protege contra |
|---------------|--------------------|----------------|
| Login por cuenta e IP | 5 cada 15 min (se reinicia al acertar) | Probar contraseñas de una cuenta |
| Login por IP | 30 cada 15 min | Probar muchas cuentas |
| Registro por IP | 5 por hora | Creación masiva de cuentas |

Al superarlo, la API responde `429` con la cabecera `Retry-After`. Se ajusta con las propiedades `orderflow.rate-limit.*`.

## Pedidos

### Vencimiento

Un pedido `PENDING` mantiene su stock reservado 30 minutos (`orderflow.orders.pending-ttl`). Pasado el plazo ya no se puede confirmar, y una tarea que corre cada 30 segundos (`orderflow.orders.expiration-check-interval`) lo marca `EXPIRED` y devuelve el stock. La respuesta del pedido incluye `expiresAt`.

### Tope de pendientes

Cada cliente puede tener 5 pedidos sin confirmar (`orderflow.orders.max-pending-per-user`); el siguiente responde `409`. Los administradores no tienen tope.

### Repetir sin duplicar (`Idempotency-Key`)

`POST /api/v1/orders` acepta la cabecera `Idempotency-Key`. Repetir la petición con la misma clave devuelve el mismo pedido (con `Idempotent-Replayed: true`) sin reservar stock otra vez; con un contenido distinto responde `409`. Las claves son de cada usuario y se recuerdan 24 horas. En MCP es obligatoria al crear un pedido.

## Cuentas y correo

### Verificación

Al registrarse llega un enlace válido 24 horas. Se puede iniciar sesión sin abrirlo, pero **crear pedidos exige el correo verificado** (`403`). En local el mensaje aparece en Mailpit.

- El enlace muestra un botón de confirmación, para que los filtros de correo que visitan enlaces no verifiquen nada.
- Sirve una sola vez, y pedir otro invalida el anterior (máximo 3 reenvíos por hora).
- Un frontend puede recibir el enlace (`ORDERFLOW_VERIFICATION_URL`) y enviar `{"token":"..."}` por `POST` a `/api/v1/auth/verify-email`.

### Contraseñas

- **Cambiarla:** `POST /api/v1/account/password` con `currentPassword` y `newPassword`.
- **Recuperarla:** `POST /api/v1/auth/forgot-password` con `{"email": "..."}`. Responde `202` exista o no la cuenta. El enlace llega por correo, vence a los 30 minutos y sirve una vez.
- En ambos casos se cierran las sesiones y se revocan las claves personales. Un token de acceso ya emitido vale hasta que vence (15 minutos).

### Notificaciones

Cada vez que un pedido se crea, confirma, cancela o vence, su dueño recibe un correo. El evento se guarda junto al pedido (outbox), se publica en el topic `orderflow.order-events` y el módulo `notifications` lo envía.

En local no sale ningún correo: llegan a Mailpit, en <http://localhost:8025>. Para enviar de verdad se definen estas variables con los datos del proveedor SMTP (nunca en el repositorio):

| Variable | Ejemplo |
|----------|---------|
| `ORDERFLOW_SMTP_HOST` / `ORDERFLOW_SMTP_PORT` | `smtp.example.com` / `587` |
| `ORDERFLOW_SMTP_USERNAME` / `ORDERFLOW_SMTP_PASSWORD` | credenciales del proveedor |
| `ORDERFLOW_SMTP_AUTH` / `ORDERFLOW_SMTP_STARTTLS` | `true` / `true` |
| `ORDERFLOW_MAIL_FROM` | una dirección autorizada por el proveedor |

Cada usuario activa o desactiva sus correos en `/api/v1/notifications/preferences`, y un administrador los de toda la API en `/api/v1/notifications/settings`, ambos con `GET` y `PUT` y el cuerpo `{"emailEnabled": false}`.

- Si Kafka cae, los pedidos siguen funcionando y los eventos se reintentan cada minuto.
- Si el SMTP falla, el envío se reintenta hasta 5 veces con espera creciente y queda como `FAILED`.
- Un mensaje que no se puede procesar termina en `orderflow.order-events-dlt`.
- La entrega es "al menos una vez": tras una caída puede repetirse un correo.
- Lo que se omite por estar desactivado no se envía al reactivar.

## Usarlo desde un agente de IA (MCP)

La API incluye un servidor [MCP](https://modelcontextprotocol.io) en `/mcp` (HTTP, sin sesiones). Un agente puede buscar productos, crear pedidos, consultarlos y cancelarlos.

1. Con la sesión iniciada y el correo verificado, crea una clave en `POST /api/v1/account/api-keys` con `{"name": "mi-agente"}`. Solo se muestra una vez.
2. Conecta el cliente. Por ejemplo, con Claude Code:

```bash
claude mcp add --transport http orderflow http://localhost:8080/mcp \
  --header "Authorization: Bearer of_..."
```

- La clave vence a los 30 días (configurable hasta 90), se revoca con `DELETE /api/v1/account/api-keys/{id}` y solo sirve en `/mcp`. Máximo 5 activas por usuario.
- El agente actúa siempre como cliente, aunque la clave sea de un administrador: ve solo sus pedidos y no puede confirmarlos.
- La autenticación es por cabecera. Los clientes que solo admiten OAuth no pueden conectarse.
- Cada usuario puede hacer 60 peticiones por minuto a `/mcp`, sumando todas sus claves; al pasarse responde `429`.

En la demo, cambia la URL del comando por `https://86.48.24.91/mcp`.

## Observabilidad

```bash
cd orderflow-api
docker compose -f compose.full.yaml --profile monitoring up --build
```

- Grafana: <http://localhost:3000> (usuario `admin`, contraseña `orderflow-local` o `GRAFANA_ADMIN_PASSWORD`), panel **OrderFlow**.
- Prometheus: <http://localhost:9090>.
- Las métricas están en `/actuator/prometheus`, protegidas con el usuario `prometheus` y `ORDERFLOW_METRICS_PASSWORD`, o con el token de un ADMIN.

| Métrica propia | Qué indica |
|----------------|------------|
| `orderflow_orders_total{type}` | Pedidos creados, confirmados, cancelados y vencidos |
| `orderflow_notifications_total{result}` | Correos enviados, omitidos, reintentados y fallidos |
| `orderflow_notifications_pending` | Correos en cola |
| `orderflow_outbox_pending` | Eventos sin entregar a Kafka |

Cada petición lleva un `X-Request-ID` que aparece en la respuesta y en sus logs. No se propaga a las tareas en segundo plano ni a Kafka. Con el perfil `prod` los logs salen en JSON.

## API (v1)

| Método | Ruta | Descripción |
|--------|------|-------------|
| POST | `/api/v1/categories` | Crear categoría |
| GET | `/api/v1/categories` · `/{id}` | Listar / consultar |
| PUT | `/api/v1/categories/{id}` | Renombrar |
| DELETE | `/api/v1/categories/{id}` | Eliminar (409 si tiene productos) |
| POST | `/api/v1/products` | Crear producto (SKU único) |
| GET | `/api/v1/products?categoryId=&page=&size=&sort=` | Listado paginado de productos activos |
| GET | `/api/v1/products/{id}` | Consultar |
| PUT | `/api/v1/products/{id}` | Actualizar (el SKU es inmutable) |
| DELETE | `/api/v1/products/{id}` | Baja lógica |
| GET | `/api/v1/products/{id}/stock` | Stock disponible y reservado |
| POST | `/api/v1/products/{id}/stock/operations` | Ajuste manual: `RESTOCK` o `WRITE_OFF` |
| GET | `/api/v1/products/{id}/stock/movements` | Historial de operaciones, de la más reciente a la más antigua |
| POST | `/api/v1/orders` | Crear pedido (reserva el stock de todas las líneas) |
| GET | `/api/v1/orders?status=` · `/{id}` | Listar / consultar |
| POST | `/api/v1/auth/register` · `/login` | Crear cuenta / obtener tokens |
| POST | `/api/v1/auth/refresh` · `/logout` | Renovar tokens / cerrar la sesión |
| GET · POST | `/api/v1/auth/verify-email` | Página de confirmación / verificar el correo |
| GET | `/api/v1/account` | Mi cuenta y si está verificada |
| POST | `/api/v1/account/verification-email` | Reenviar el enlace |
| GET · POST | `/api/v1/account/api-keys` | Listar y crear claves para MCP |
| DELETE | `/api/v1/account/api-keys/{id}` | Revocar una clave |
| POST | `/api/v1/account/password` | Cambiar la contraseña |
| POST | `/api/v1/auth/forgot-password` | Pedir el enlace de recuperación |
| GET · POST | `/api/v1/auth/reset-password` | Formulario / fijar la contraseña nueva |
| POST | `/api/v1/orders/{id}/confirm` | Confirmar (despacha lo reservado) |
| POST | `/api/v1/orders/{id}/cancel` | Cancelar (libera lo reservado) |
| GET · PUT | `/api/v1/notifications/preferences` | Mis correos activados o no |
| GET · PUT | `/api/v1/notifications/settings` | Interruptor general (ADMIN) |

Ejemplo (las escrituras requieren `-H "Authorization: Bearer $TOKEN"`):

```bash
curl -X POST localhost:8080/api/v1/categories -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"name":"Electronics"}'
curl -X POST localhost:8080/api/v1/products -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"sku":"LAP-001","name":"Laptop","price":{"amount":1200,"currency":"USD"},"categoryId":1}'
curl -X POST localhost:8080/api/v1/products/1/stock/operations -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"type":"RESTOCK","quantity":10}'
curl -X POST localhost:8080/api/v1/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"lines":[{"productId":1,"quantity":2}]}'
```

## Decisiones de diseño

- **Dinero:** `Money` (`BigDecimal` + `Currency`) normaliza la escala por moneda y rechaza negativos o decimales de más.
- **Tiempo:** el `Clock` se inyecta, así las pruebas controlan las fechas.
- **Bajas lógicas:** un producto no se borra, se desactiva; los pedidos futuros podrán seguir referenciándolo.
- **Orden:** solo se puede ordenar por propiedades permitidas, no por cualquier columna.
- **Concurrencia en el stock:** bloqueo optimista (`@Version`) con hasta 10 reintentos fuera de la transacción. Se eligió sobre el bloqueo pesimista porque los conflictos sobre un mismo producto son poco frecuentes y no se retienen bloqueos en la base de datos. La primera fila de stock de un producto se crea con `ON CONFLICT DO NOTHING`, así dos primeras reposiciones simultáneas no chocan. Una prueba de integración lanza 20 pedidos simultáneos sobre 5 unidades y comprueba que nunca se vende de más.
- **Operaciones de stock como tipo sellado:** `StockOperation` es una `sealed interface` con `switch` por patrones exhaustivo, así el compilador obliga a tratar cada operación nueva.
- **Auditoría:** cada operación exitosa deja un `stock_movement` en la misma transacción.
- **Pedidos atómicos:** el pedido y el stock de todas sus líneas van en una transacción; si una línea falla, no se reserva nada. Los reintentos envuelven esa transacción completa.
- **Sin interbloqueos:** las líneas se procesan ordenadas por producto, así todos los pedidos bloquean el stock en el mismo orden.
- **Estados:** `PENDING` → `CONFIRMED`, `CANCELLED` o `EXPIRED`, todos finales. El estado se escribe antes de tocar el stock: con `@Version`, solo una transacción puede cerrar el pedido.
- **Vencimiento con varias instancias:** no necesita un bloqueo distribuido, porque la versión del pedido impide liberar el stock dos veces.
- **Precio congelado:** cada línea guarda el precio del momento de la compra.
- **Stock protegido:** reservar, liberar y despachar solo ocurre a través de pedidos.
- **Módulos:** `orders` e `inventory` usan los servicios de otros módulos, nunca sus repositorios.
- **Sesiones:** las peticiones se autentican sin estado con el JWT, que viaja en una cabecera y no en cookies; por eso CSRF está desactivado.
- **Refresh tokens:** aleatorios de 256 bits, guardados como SHA-256 en PostgreSQL y rotados en cada uso. Reutilizar uno revoca la sesión. Un bloqueo de fila sobre la sesión ordena las renovaciones simultáneas.
- **Pedidos ajenos:** responden 404, igual que los inexistentes, para no revelar qué identificadores existen.
- **Límite de intentos:** contadores en Redis, compartidos entre instancias. Un script Lua cuenta y fija la expiración de forma atómica. Es una ventana fija: sencilla, aunque en el cambio de ventana admite hasta el doble en poco tiempo.
- **Si Redis cae:** login y registro responden `503` (se prefiere rechazar a quedar sin protección). El resto de la API sigue funcionando.
- **IP del cliente:** en producción Nginx sobrescribe `X-Forwarded-For` y la aplicación solo confía en esa cabecera si llega desde la red privada.
- **Sin bloqueo global de cuentas:** así nadie puede dejar fuera a otro usuario. A cambio, un ataque repartido entre muchas IP contra una cuenta no queda cubierto.
- **Registro:** siempre crea un `CUSTOMER`; el primer `ADMIN` sale de variables de entorno.

## Despliegue

Compose de producción, Nginx, HTTPS para la IP, copias de seguridad y publicación de la imagen: ver [`orderflow-api/deploy`](orderflow-api/deploy/README.md).

## Licencia

[MIT](LICENSE).
