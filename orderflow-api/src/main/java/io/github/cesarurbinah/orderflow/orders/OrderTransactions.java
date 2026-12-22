package io.github.cesarurbinah.orderflow.orders;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;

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
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Dispatch;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Release;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;
import io.github.cesarurbinah.orderflow.inventory.StockTransactions;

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

    public OrderTransactions(PurchaseOrderRepository orders, ProductService productService,
            StockTransactions stock, Clock clock) {
        this.orders = orders;
        this.productService = productService;
        this.stock = stock;
        this.clock = clock;
    }

    public OrderResponse create(OrderRequest request) {
        List<OrderLineRequest> requested = request.lines().stream()
                .sorted(Comparator.comparing(OrderLineRequest::productId))
                .toList();
        if (requested.stream().map(OrderLineRequest::productId).distinct().count() != requested.size()) {
            throw new InvalidRequestException("Each product can appear only once in an order");
        }

        Instant now = clock.instant();
        PurchaseOrder order = null;
        for (OrderLineRequest line : requested) {
            ProductResponse product = findProduct(line.productId());
            Money unitPrice = new Money(product.price().amount(),
                    Currency.getInstance(product.price().currency()));
            if (order == null) {
                order = new PurchaseOrder(unitPrice.currency(), now);
            }
            order.addLine(product.id(), product.sku(), product.name(), line.quantity(), unitPrice);
            stock.apply(product.id(), new Reserve(line.quantity()));
        }
        return OrderResponse.from(orders.save(order));
    }

    public OrderResponse confirm(Long id) {
        PurchaseOrder order = find(id);
        order.confirm(clock.instant());
        order.getLines().forEach(line -> stock.apply(line.getProductId(), new Dispatch(line.getQuantity())));
        return OrderResponse.from(order);
    }

    public OrderResponse cancel(Long id) {
        PurchaseOrder order = find(id);
        order.cancel(clock.instant());
        order.getLines().forEach(line -> stock.apply(line.getProductId(), new Release(line.getQuantity())));
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Long id) {
        return OrderResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> list(OrderStatus status, Pageable pageable) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "id"));
        Page<PurchaseOrder> page = status == null
                ? orders.findAll(newestFirst)
                : orders.findByStatus(status, newestFirst);
        return PageResponse.from(page.map(OrderResponse::from));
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
