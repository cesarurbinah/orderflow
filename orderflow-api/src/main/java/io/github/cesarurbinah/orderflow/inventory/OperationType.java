package io.github.cesarurbinah.orderflow.inventory;

import io.github.cesarurbinah.orderflow.inventory.StockOperation.Release;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Restock;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.WriteOff;

public enum OperationType {
    RESERVE, RELEASE, RESTOCK, WRITE_OFF;

    public static OperationType of(StockOperation operation) {
        return switch (operation) {
            case Reserve r -> RESERVE;
            case Release r -> RELEASE;
            case Restock r -> RESTOCK;
            case WriteOff w -> WRITE_OFF;
        };
    }

    public StockOperation withQuantity(int quantity) {
        return switch (this) {
            case RESERVE -> new Reserve(quantity);
            case RELEASE -> new Release(quantity);
            case RESTOCK -> new Restock(quantity);
            case WRITE_OFF -> new WriteOff(quantity);
        };
    }
}
