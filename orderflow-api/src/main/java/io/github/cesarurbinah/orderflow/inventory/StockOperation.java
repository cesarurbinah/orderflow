package io.github.cesarurbinah.orderflow.inventory;

/**
 * Operaciones posibles sobre el stock de un producto. Al ser una interfaz sellada, el
 * {@code switch} de {@link Stock#apply} es exhaustivo sin necesidad de {@code default}.
 */
public sealed interface StockOperation {

    int quantity();

    /** Aparta unidades disponibles para un pedido. */
    record Reserve(int quantity) implements StockOperation {
        public Reserve {
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive: " + quantity);
            }
        }
    }

    /** Devuelve unidades reservadas al stock disponible (pedido cancelado). */
    record Release(int quantity) implements StockOperation {
        public Release {
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive: " + quantity);
            }
        }
    }

    /** Salida definitiva de unidades reservadas (pedido confirmado). */
    record Dispatch(int quantity) implements StockOperation {
        public Dispatch {
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive: " + quantity);
            }
        }
    }

    /** Ingresa unidades nuevas al stock disponible. */
    record Restock(int quantity) implements StockOperation {
        public Restock {
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive: " + quantity);
            }
        }
    }

    /** Da de baja unidades disponibles (daño, pérdida, caducidad). */
    record WriteOff(int quantity) implements StockOperation {
        public WriteOff {
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive: " + quantity);
            }
        }
    }
}
