package io.github.cesarurbinah.orderflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import io.github.cesarurbinah.orderflow.common.OptimisticRetry;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    StockTransactions transactions;

    InventoryService service;

    StockOperation reserveOne = new Reserve(1);
    StockResponse ok = new StockResponse(1L, 4, 1, null);

    @BeforeEach
    void setUp() {
        service = new InventoryService(transactions);
    }

    @Test
    void returnsTheResultWhenThereIsNoContention() {
        when(transactions.apply(1L, reserveOne)).thenReturn(ok);

        assertThat(service.apply(1L, reserveOne)).isEqualTo(ok);
        verify(transactions, times(1)).apply(1L, reserveOne);
    }

    @Test
    void retriesWhenAnotherTransactionModifiedTheStockFirst() {
        when(transactions.apply(1L, reserveOne))
                .thenThrow(new OptimisticLockingFailureException("stale"))
                .thenThrow(new OptimisticLockingFailureException("stale"))
                .thenReturn(ok);

        assertThat(service.apply(1L, reserveOne)).isEqualTo(ok);
        verify(transactions, times(3)).apply(1L, reserveOne);
    }

    @Test
    void givesUpAfterTheMaximumNumberOfAttempts() {
        when(transactions.apply(1L, reserveOne)).thenThrow(new OptimisticLockingFailureException("stale"));

        assertThatThrownBy(() -> service.apply(1L, reserveOne))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("concurrently");
        verify(transactions, times(OptimisticRetry.MAX_ATTEMPTS)).apply(1L, reserveOne);
    }

    @Test
    void doesNotRetryBusinessErrors() {
        when(transactions.apply(1L, reserveOne)).thenThrow(new ConflictException("Insufficient stock"));

        assertThatThrownBy(() -> service.apply(1L, reserveOne))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Insufficient stock");
        verify(transactions, times(1)).apply(1L, reserveOne);
    }
}
