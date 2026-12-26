package io.github.cesarurbinah.orderflow.orders;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.cesarurbinah.orderflow.catalog.ProductResponse;
import io.github.cesarurbinah.orderflow.catalog.ProductService;
import io.github.cesarurbinah.orderflow.common.Money;
import io.github.cesarurbinah.orderflow.common.PageResponse;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Dispatch;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Release;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;
import io.github.cesarurbinah.orderflow.inventory.StockTransactions;
import io.github.cesarurbinah.orderflow.security.CurrentUser;

/**
 * Cada método es una sola transacción que abarca el pedido y el stock de todas sus líneas:
 * o se aplica todo, o no se aplica nada.
 */
@Component
@Transactional
public class OrderTransactions {

    private final PurchaseOrderRepository orders;
    private final ProductService productService;
    private final StockTransactions stock;
    private final Clock clock;
    private final OrderProperties properties;
    private final ApplicationEventPublisher events;
    private final IdempotencyStore idempotency;
    private final PendingOrderLimit pendingLimit;

    public OrderTransactions(PurchaseOrderRepository orders, ProductService productService,
            StockTransactions stock, Clock clock, OrderProperties properties,
            ApplicationEventPublisher events, IdempotencyStore idempotency, PendingOrderLimit pendingLimit) {
        this.orders = orders;
        this.productService = productService;
        this.stock = stock;
        this.clock = clock;
        this.properties = properties;
        this.events = events;
        this.idempotency = idempotency;
        this.pendingLimit = pendingLimit;
    }

    public OrderCreation create(OrderRequest request, CurrentUser customer, String idempotencyKey) {
        Long customerId = customer.id();
        List<OrderLineRequest> requested = request.lines().stream()
                .sorted(Comparator.comparing(OrderLineRequest::productId))
                .toList();
        if (requested.stream().map(OrderLineRequest::productId).distinct().count() != requested.size()) {
            throw new InvalidRequestException("Each product can appear only once in an order");
        }

        // La clave se reserva antes de tocar el stock, en la misma transacción que el pedido.
        String fingerprint = requested.stream()
                .map(line -> line.productId() + ":" + line.quantity())
                .collect(Collectors.joining(","));
        if (idempotencyKey != null && !idempotency.claim(customerId, idempotencyKey, fingerprint)) {
            return replay(customerId, idempotencyKey, fingerprint);
        }
        // Va después de la repetición: reintentar un pedido ya creado nunca choca con el tope.
        if (!customer.admin()) {
            pendingLimit.check(customerId);
        }

        Instant now = clock.instant();
        PurchaseOrder order = null;
        for (OrderLineRequest line : requested) {
            ProductResponse product = findProduct(line.productId());
            Money unitPrice = new Money(product.price().amount(),
                    Currency.getInstance(product.price().currency()));
            if (order == null) {
                order = new PurchaseOrder(customerId, unitPrice.currency(), now,
                        now.plus(properties.pendingTtl()));
            }
            order.addLine(product.id(), product.sku(), product.name(), line.quantity(), unitPrice);
            stock.apply(product.id(), new Reserve(line.quantity()));
        }
        PurchaseOrder saved = orders.save(order);
        publish(saved, OrderEvent.Type.CREATED, now);
        if (idempotencyKey != null) {
            idempotency.complete(customerId, idempotencyKey, saved.getId());
        }
        return new OrderCreation(OrderResponse.from(saved), false);
    }

    private OrderCreation replay(Long customerId, String key, String fingerprint) {
        IdempotencyStore.Stored stored = idempotency.find(customerId, key);
        if (!stored.fingerprint().equals(fingerprint)) {
            throw new ConflictException("Idempotency-Key was already used with a different order");
        }
        return new OrderCreation(OrderResponse.from(find(stored.orderId())), true);
    }

    public OrderResponse confirm(Long id) {
        PurchaseOrder order = find(id);
        order.confirm(clock.instant());
        claim();
        order.getLines().forEach(line -> stock.apply(line.getProductId(), new Dispatch(line.getQuantity())));
        publish(order, OrderEvent.Type.CONFIRMED, order.getUpdatedAt());
        return OrderResponse.from(order);
    }

    public OrderResponse cancel(Long id, CurrentUser user) {
        PurchaseOrder order = findVisibleTo(id, user);
        order.cancel(clock.instant());
        claim();
        order.getLines().forEach(line -> stock.apply(line.getProductId(), new Release(line.getQuantity())));
        publish(order, OrderEvent.Type.CANCELLED, order.getUpdatedAt());
        return OrderResponse.from(order);
    }

    /** Devuelve {@code false} si otro proceso ya cerró el pedido o todavía está en plazo. */
    public boolean expire(Long id) {
        PurchaseOrder order = find(id);
        Instant now = clock.instant();
        if (!order.isDue(now)) {
            return false;
        }
        order.expire(now);
        claim();
        order.getLines().forEach(line -> stock.apply(line.getProductId(), new Release(line.getQuantity())));
        publish(order, OrderEvent.Type.EXPIRED, now);
        return true;
    }

    /** El evento se guarda dentro de esta transacción: si se deshace, no se publica. */
    private void publish(PurchaseOrder order, OrderEvent.Type type, Instant now) {
        events.publishEvent(OrderEvent.of(order, type, now));
    }

    /**
     * Escribe el nuevo estado antes de tocar el stock. Así, si dos transacciones cierran el mismo
     * pedido, la segunda espera y falla por versión, y al reintentar ve el estado real.
     */
    private void claim() {
        orders.flush();
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Long id, CurrentUser user) {
        return OrderResponse.from(findVisibleTo(id, user));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> list(OrderStatus status, Pageable pageable, CurrentUser user) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "id"));
        Page<PurchaseOrder> page;
        if (user.admin()) {
            page = status == null ? orders.findAll(newestFirst) : orders.findByStatus(status, newestFirst);
        } else {
            page = status == null
                    ? orders.findByCustomerId(user.id(), newestFirst)
                    : orders.findByCustomerIdAndStatus(user.id(), status, newestFirst);
        }
        return PageResponse.from(page.map(OrderResponse::from));
    }

    /** Un pedido ajeno responde igual que uno inexistente, para no revelar que existe. */
    private PurchaseOrder findVisibleTo(Long id, CurrentUser user) {
        PurchaseOrder order = find(id);
        if (!user.admin() && !Objects.equals(order.getCustomerId(), user.id())) {
            throw new ResourceNotFoundException("Order not found: " + id);
        }
        return order;
    }

    private PurchaseOrder find(Long id) {
        return orders.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + id));
    }

    /** Un producto inexistente en el cuerpo de la petición es un dato inválido (400), no un 404. */
    private ProductResponse findProduct(Long productId) {
        try {
            return productService.get(productId);
        } catch (ResourceNotFoundException e) {
            throw new InvalidRequestException("Product " + productId + " does not exist");
        }
    }
}
