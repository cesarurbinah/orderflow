# OrderFlow

API REST de catálogo, inventario y pedidos con Java 21 y Spring Boot, construida como **monolito modular**: un solo servicio desplegable, con un paquete por módulo (`catalog`, `inventory` y próximamente `orders`) y una capa `common` compartida.

> Estado: en construcción. Implementados los módulos de catálogo (categorías y productos) e inventario (stock con control de concurrencia).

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
| POST | `/api/v1/products/{id}/stock/operations` | `RESERVE`, `RELEASE`, `RESTOCK` o `WRITE_OFF` |
| GET | `/api/v1/products/{id}/stock/movements` | Historial de operaciones, de la más reciente a la más antigua |

Ejemplo:

```bash
curl -X POST localhost:8080/api/v1/categories -H 'Content-Type: application/json' -d '{"name":"Electronics"}'
curl -X POST localhost:8080/api/v1/products -H 'Content-Type: application/json' \
  -d '{"sku":"LAP-001","name":"Laptop","price":{"amount":1200,"currency":"USD"},"categoryId":1}'
curl -X POST localhost:8080/api/v1/products/1/stock/operations -H 'Content-Type: application/json' \
  -d '{"type":"RESTOCK","quantity":10}'
```

## Decisiones de diseño

- **Dinero:** `Money` (`BigDecimal` + `Currency`) normaliza la escala por moneda y rechaza negativos o decimales de más.
- **Tiempo:** el `Clock` se inyecta, así las pruebas controlan las fechas.
- **Bajas lógicas:** un producto no se borra, se desactiva; los pedidos futuros podrán seguir referenciándolo.
- **Orden:** solo se puede ordenar por propiedades permitidas, no por cualquier columna.
- **Concurrencia en el stock:** bloqueo optimista (`@Version`) con hasta 10 reintentos fuera de la transacción. Se eligió sobre el bloqueo pesimista porque los conflictos sobre un mismo producto son poco frecuentes y no se retienen bloqueos en la base de datos. Una prueba de integración lanza 20 reservas simultáneas sobre 5 unidades y comprueba que nunca se vende de más.
- **Operaciones de stock como tipo sellado:** `StockOperation` es una `sealed interface` con `switch` por patrones exhaustivo, así el compilador obliga a tratar cada operación nueva.
- **Auditoría:** cada operación exitosa deja un `stock_movement` en la misma transacción.
- **Módulos:** `inventory` solo usa la API pública de `catalog` (`ProductService`), nunca sus repositorios.

## Hoja de ruta

- [x] Catálogo: categorías y productos
- [x] Inventario: stock con control de concurrencia (`@Version`)
- [ ] Pedidos: crear, confirmar y cancelar
- [ ] Seguridad: JWT y roles
- [ ] OpenAPI, GitHub Actions y Dockerfile
