package io.github.cesarurbinah.orderflow.inventory;

import java.time.Instant;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Dispatch;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Release;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Restock;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.WriteOff;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Existencias de un producto. La columna {@code version} activa el bloqueo optimista de JPA:
 * si dos transacciones modifican la misma fila a la vez, la segunda falla en vez de pisar a la primera.
 */
@Entity
@Table(name = "stock")
public class Stock {

    /** Tope de unidades por producto, para que los contadores enteros nunca se desborden. */
    static final int MAX_UNITS = 1_000_000_000;

    @Id
    @Column(name = "product_id")
    private Long productId;

    @Column(nullable = false)
    private int available;

    @Column(nullable = false)
    private int reserved;

    @Version
    private Long version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Stock() { }

    public Stock(Long productId, Instant now) {
        this.productId = productId;
        this.updatedAt = now;
    }

    public void apply(StockOperation operation, Instant now) {
        switch (operation) {
            case Reserve(int q) -> {
                if (q > available) {
                    throw new ConflictException(
                            "Insufficient stock: " + available + " available, " + q + " requested");
                }
                available -= q;
                reserved += q;
            }
            case Release(int q) -> {
                if (q > reserved) {
                    throw new ConflictException(
                            "Cannot release " + q + " units: only " + reserved + " are reserved");
                }
                available += q;
                reserved -= q;
            }
            case Dispatch(int q) -> {
                if (q > reserved) {
                    throw new ConflictException(
                            "Cannot dispatch " + q + " units: only " + reserved + " are reserved");
                }
                reserved -= q;
            }
            case Restock(int q) -> {
                if ((long) available + reserved + q > MAX_UNITS) {
                    throw new ConflictException("Stock limit of " + MAX_UNITS + " units exceeded");
                }
                available += q;
            }
            case WriteOff(int q) -> {
                if (q > available) {
                    throw new ConflictException(
                            "Cannot write off " + q + " units: only " + available + " are available");
                }
                available -= q;
            }
        }
        this.updatedAt = now;
    }

    public Long getProductId() {
        return productId;
    }

    public int getAvailable() {
        return available;
    }

    public int getReserved() {
        return reserved;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
