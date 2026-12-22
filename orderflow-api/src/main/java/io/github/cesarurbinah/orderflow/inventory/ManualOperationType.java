package io.github.cesarurbinah.orderflow.inventory;

import io.github.cesarurbinah.orderflow.inventory.StockOperation.Restock;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.WriteOff;

/**
 * Las únicas operaciones que un cliente puede pedir directamente. Reservar, liberar y despachar
 * son consecuencia de un pedido: exponerlas permitiría liberar unidades que otro pedido apartó.
 */
public enum ManualOperationType {
    RESTOCK, WRITE_OFF;

    public StockOperation withQuantity(int quantity) {
        return switch (this) {
            case RESTOCK -> new Restock(quantity);
            case WRITE_OFF -> new WriteOff(quantity);
        };
    }
}
