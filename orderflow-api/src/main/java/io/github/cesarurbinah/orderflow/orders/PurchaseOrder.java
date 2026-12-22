package io.github.cesarurbinah.orderflow.orders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.List;

import org.hibernate.annotations.BatchSize;

import io.github.cesarurbinah.orderflow.common.Money;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "purchase_order")
public class PurchaseOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(nullable = false, length = 3)
    private Currency currency;

    /** Dueño del pedido. Solo es nulo en pedidos anteriores a la existencia de usuarios. */
    @Column(name = "customer_id", updatable = false)
    private Long customerId;

    /** Ordenadas por producto para que todas las transacciones bloqueen el stock en el mismo orden. */
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("productId")
    @BatchSize(size = 50)
    private List<OrderLine> lines = new ArrayList<>();

    /** Impide que dos peticiones confirmen o cancelen el mismo pedido a la vez. */
    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PurchaseOrder() { }

    public PurchaseOrder(Long customerId, Currency currency, Instant now) {
        this.customerId = customerId;
        this.status = OrderStatus.PENDING;
        this.currency = currency;
        this.totalAmount = BigDecimal.ZERO;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** El precio se copia al pedido: cambios posteriores en el catálogo no lo alteran. */
    public void addLine(Long productId, String sku, String productName, int quantity, Money unitPrice) {
        if (!currency.equals(unitPrice.currency())) {
            throw new InvalidRequestException("All products of an order must use the same currency: "
                    + currency.getCurrencyCode() + " vs " + unitPrice.currency().getCurrencyCode());
        }
        lines.add(new OrderLine(this, productId, sku, productName, quantity, unitPrice.amount()));
        totalAmount = total().plus(unitPrice.times(quantity)).amount();
    }

    public void confirm(Instant now) {
        transitionTo(OrderStatus.CONFIRMED, now);
    }

    public void cancel(Instant now) {
        transitionTo(OrderStatus.CANCELLED, now);
    }

    private void transitionTo(OrderStatus target, Instant now) {
        if (status != OrderStatus.PENDING) {
            throw new ConflictException("Order " + id + " is " + status + " and cannot become " + target);
        }
        status = target;
        updatedAt = now;
    }

    public Money total() {
        return new Money(totalAmount, currency);
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Currency getCurrency() {
        return currency;
    }

    public List<OrderLine> getLines() {
        return Collections.unmodifiableList(lines);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
