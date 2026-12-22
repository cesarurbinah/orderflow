package io.github.cesarurbinah.orderflow.inventory;

import io.github.cesarurbinah.orderflow.inventory.StockOperation.Dispatch;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Release;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Restock;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.WriteOff;

/** Tipo de operación tal como queda registrado en el historial. */
public enum OperationType {
    RESERVE, RELEASE, DISPATCH, RESTOCK, WRITE_OFF;

    public static OperationType of(StockOperation operation) {
        return switch (operation) {
            case Reserve r -> RESERVE;
            case Release r -> RELEASE;
            case Dispatch d -> DISPATCH;
            case Restock r -> RESTOCK;
            case WriteOff w -> WRITE_OFF;
        };
    }
}
