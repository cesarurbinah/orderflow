# OrderFlow

API REST de catálogo, inventario y pedidos con Java 21 y Spring Boot, construida como **monolito modular**: un solo servicio desplegable, con un paquete por módulo (`catalog`, y próximamente `inventory` y `orders`) y una capa `common` compartida.

> Estado: en construcción. Hoy está implementado el módulo de catálogo (categorías y productos).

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

Ejemplo:

```bash
curl -X POST localhost:8080/api/v1/categories -H 'Content-Type: application/json' -d '{"name":"Electronics"}'
curl -X POST localhost:8080/api/v1/products -H 'Content-Type: application/json' \
  -d '{"sku":"LAP-001","name":"Laptop","price":{"amount":1200,"currency":"USD"},"categoryId":1}'
```

## Decisiones de diseño

- **Dinero:** `Money` (`BigDecimal` + `Currency`) normaliza la escala por moneda y rechaza negativos o decimales de más.
- **Tiempo:** el `Clock` se inyecta, así las pruebas controlan las fechas.
- **Bajas lógicas:** un producto no se borra, se desactiva; los pedidos futuros podrán seguir referenciándolo.
- **Orden:** solo se puede ordenar por propiedades permitidas, no por cualquier columna.

## Hoja de ruta

- [x] Catálogo: categorías y productos
- [ ] Inventario: stock con control de concurrencia (`@Version`)
- [ ] Pedidos: crear, confirmar y cancelar
- [ ] Seguridad: JWT y roles
- [ ] OpenAPI, GitHub Actions y Dockerfile
