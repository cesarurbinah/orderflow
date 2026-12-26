package io.github.cesarurbinah.orderflow.orders;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

    @Query("""
            select o.id from PurchaseOrder o
            where o.status = io.github.cesarurbinah.orderflow.orders.OrderStatus.PENDING and o.expiresAt <= :now
            order by o.expiresAt, o.id
            """)
    List<Long> findDueIds(@Param("now") Instant now, Limit limit);

    long countByCustomerIdAndStatus(Long customerId, OrderStatus status);

    Page<PurchaseOrder> findByStatus(OrderStatus status, Pageable pageable);

    Page<PurchaseOrder> findByCustomerId(Long customerId, Pageable pageable);

    Page<PurchaseOrder> findByCustomerIdAndStatus(Long customerId, OrderStatus status, Pageable pageable);
}
