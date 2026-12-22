# OrderFlow

API REST de catálogo, inventario y pedidos con Java 21 y Spring Boot, construida como **monolito modular**: un solo servicio desplegable, con un paquete por módulo (`catalog`, `inventory` y `orders`) y una capa `common` compartida.

> Estado: en construcción. Implementados catálogo, inventario y pedidos; faltan seguridad y entrega.

## Stack

- Java 21, Spring Boot, Spring Data JPA, Bean Validation
- PostgreSQL 17 con migraciones Flyway (Hibernate solo valida el esquema)
- Errores en formato `ProblemDetail` (RFC 9457)
- JUnit 5, Mockito, AssertJ y Testcontainers

## Cómo ejecutarlo

Requisitos: JDK 21 y Docker.

```bash
cd orderflow-api
./mvnw spring-boot:run   # Spring Boot levanta PostgreSQL con compose.yaml
./mvnw verify            # pruebas unitarias y de integración (Testcontainers)
```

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
| POST | `/api/v1/orders/{id}/confirm` | Confirmar (despacha lo reservado) |
| POST | `/api/v1/orders/{id}/cancel` | Cancelar (libera lo reservado) |

Ejemplo:

```bash
curl -X POST localhost:8080/api/v1/categories -H 'Content-Type: application/json' -d '{"name":"Electronics"}'
curl -X POST localhost:8080/api/v1/products -H 'Content-Type: application/json' \
  -d '{"sku":"LAP-001","name":"Laptop","price":{"amount":1200,"currency":"USD"},"categoryId":1}'
curl -X POST localhost:8080/api/v1/products/1/stock/operations -H 'Content-Type: application/json' \
  -d '{"type":"RESTOCK","quantity":10}'
curl -X POST localhost:8080/api/v1/orders -H 'Content-Type: application/json' \
  -d '{"lines":[{"productId":1,"quantity":2}]}'
```

## Decisiones de diseño

- **Dinero:** `Money` (`BigDecimal` + `Currency`) normaliza la escala por moneda y rechaza negativos o decimales de más.
- **Tiempo:** el `Clock` se inyecta, así las pruebas controlan las fechas.
- **Bajas lógicas:** un producto no se borra, se desactiva; los pedidos futuros podrán seguir referenciándolo.
- **Orden:** solo se puede ordenar por propiedades permitidas, no por cualquier columna.
- **Concurrencia en el stock:** bloqueo optimista (`@Version`) con hasta 10 reintentos fuera de la transacción. Se eligió sobre el bloqueo pesimista porque los conflictos sobre un mismo producto son poco frecuentes y no se retienen bloqueos en la base de datos. Una prueba de integración lanza 20 pedidos simultáneos sobre 5 unidades y comprueba que nunca se vende de más.
- **Operaciones de stock como tipo sellado:** `StockOperation` es una `sealed interface` con `switch` por patrones exhaustivo, así el compilador obliga a tratar cada operación nueva.
- **Auditoría:** cada operación exitosa deja un `stock_movement` en la misma transacción.
- **Pedidos atómicos:** el pedido y el stock de todas sus líneas van en una transacción; si una línea falla, no se reserva nada. Los reintentos envuelven esa transacción completa.
- **Sin interbloqueos:** las líneas se procesan ordenadas por producto, así todos los pedidos bloquean el stock en el mismo orden.
- **Estados:** `PENDING` → `CONFIRMED` o `CANCELLED`, ambos finales. `@Version` en el pedido evita confirmar y cancelar a la vez.
- **Precio congelado:** cada línea guarda el precio del momento de la compra.
- **Stock protegido:** reservar, liberar y despachar solo ocurre a través de pedidos.
- **Módulos:** `orders` e `inventory` usan los servicios de otros módulos, nunca sus repositorios.

## Hoja de ruta

- [x] Catálogo: categorías y productos
- [x] Inventario: stock con control de concurrencia (`@Version`)
- [x] Pedidos: crear, confirmar y cancelar
- [ ] Seguridad: JWT y roles
- [ ] OpenAPI, GitHub Actions y Dockerfile
