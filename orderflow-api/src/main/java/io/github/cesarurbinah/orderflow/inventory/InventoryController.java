package io.github.cesarurbinah.orderflow.inventory;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.cesarurbinah.orderflow.common.PageResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/products/{productId}/stock")
public class InventoryController {

    private final InventoryService service;

    public InventoryController(InventoryService service) {
        this.service = service;
    }

    @GetMapping
    public StockResponse get(@PathVariable Long productId) {
        return service.get(productId);
    }

    @PostMapping("/operations")
    public StockResponse apply(@PathVariable Long productId, @Valid @RequestBody StockOperationRequest request) {
        return service.apply(productId, request.toOperation());
    }

    @GetMapping("/movements")
    public PageResponse<StockMovementResponse> movements(@PathVariable Long productId, @ParameterObject Pageable pageable) {
        return service.movements(productId, pageable);
    }
}
