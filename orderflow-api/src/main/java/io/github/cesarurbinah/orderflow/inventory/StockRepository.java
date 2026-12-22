package io.github.cesarurbinah.orderflow.inventory;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockRepository extends JpaRepository<Stock, Long> {

    /**
     * Crea la fila vacía de un producto solo si no existe. La base de datos lo resuelve de forma atómica:
     * si otra transacción la está insertando, esta espera a que termine y no hace nada.
     */
    @Modifying
    @Query(value = """
            INSERT INTO stock (product_id, available, reserved, version, updated_at)
            VALUES (:productId, 0, 0, 0, :now)
            ON CONFLICT (product_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(@Param("productId") Long productId, @Param("now") Instant now);
}
