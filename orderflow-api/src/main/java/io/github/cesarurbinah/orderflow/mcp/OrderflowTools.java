package io.github.cesarurbinah.orderflow.mcp;

import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.catalog.ProductService;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.ForbiddenException;
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;
import io.github.cesarurbinah.orderflow.orders.OrderLineRequest;
import io.github.cesarurbinah.orderflow.orders.OrderRequest;
import io.github.cesarurbinah.orderflow.orders.OrderService;
import io.github.cesarurbinah.orderflow.security.CurrentUser;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import jakarta.validation.Validator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lo que un agente de IA puede hacer. Usa los mismos servicios que la API, con dos límites: actúa
 * siempre como cliente, aunque la clave sea de un administrador, y no puede confirmar pedidos.
 */
@Component
class OrderflowTools {

    private static final int PAGE_SIZE = 20;
    private static final Logger log = LoggerFactory.getLogger(OrderflowTools.class);

    private final ProductService products;
    private final OrderService orders;
    private final Validator validator;
    private final JsonMapper json;

    OrderflowTools(ProductService products, OrderService orders, Validator validator, JsonMapper json) {
        this.products = products;
        this.orders = orders;
        this.validator = validator;
        this.json = json;
    }

    @McpTool(name = "search_products", description = "Search active products by name. Returns 20 per page.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    openWorldHint = false))
    public CallToolResult searchProducts(
            @McpToolParam(required = false, description = "Text contained in the name") String query,
            @McpToolParam(required = false, description = "Page number, starting at 0") Integer page) {
        return run(() -> products.search(query, PageRequest.of(pageNumber(page), PAGE_SIZE, Sort.by("name"))));
    }

    @McpTool(name = "create_order", description = "Place an order. It stays PENDING and expires unless an "
            + "administrator confirms it. Ask the user before calling this tool.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public CallToolResult createOrder(
            @McpToolParam(description = "Products and quantities") List<OrderLineRequest> lines,
            @McpToolParam(description = "Unique id for this purchase. Reuse it only to retry the same order")
            String idempotencyKey) {
        return run(() -> {
            OrderRequest request = new OrderRequest(lines);
            // Fuera del controlador nadie valida por nosotros.
            if (!validator.validate(request).isEmpty() || idempotencyKey == null) {
                throw new InvalidRequestException(
                        "Send 1 to 50 lines, quantities from 1 to 10000 and an idempotencyKey");
            }
            return orders.create(request, currentUser(), idempotencyKey);
        });
    }

    @McpTool(name = "list_my_orders", description = "List my orders, newest first. Returns 20 per page.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    openWorldHint = false))
    public CallToolResult listOrders(
            @McpToolParam(required = false, description = "Page number, starting at 0") Integer page) {
        return run(() -> orders.list(null, PageRequest.of(pageNumber(page), PAGE_SIZE), currentUser()));
    }

    @McpTool(name = "get_order", description = "Get one of my orders by id.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    openWorldHint = false))
    public CallToolResult getOrder(@McpToolParam(description = "Order id") Long orderId) {
        return run(() -> orders.get(orderId, currentUser()));
    }

    @McpTool(name = "cancel_order", description = "Cancel one of my PENDING orders. Ask the user first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true,
                    openWorldHint = false))
    public CallToolResult cancelOrder(@McpToolParam(description = "Order id") Long orderId) {
        return run(() -> orders.cancel(orderId, currentUser()));
    }

    /** La herramienta se ejecuta en el hilo de la petición, así que ve su contexto de seguridad. */
    private static CurrentUser currentUser() {
        String userId = SecurityContextHolder.getContext().getAuthentication().getName();
        return new CurrentUser(Long.valueOf(userId), false);
    }

    private static int pageNumber(Integer page) {
        return page == null ? 0 : Math.max(page, 0);
    }

    /** Los errores esperados se explican al agente; de los demás no se filtra ningún detalle. */
    private CallToolResult run(Supplier<Object> action) {
        try {
            return CallToolResult.builder().addTextContent(json.writeValueAsString(action.get())).build();
        } catch (ConflictException | InvalidRequestException | ResourceNotFoundException | ForbiddenException e) {
            return error(e.getMessage());
        } catch (RuntimeException e) {
            log.error("MCP tool failed", e);
            return error("Unexpected error");
        }
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().isError(true).addTextContent(message).build();
    }
}
