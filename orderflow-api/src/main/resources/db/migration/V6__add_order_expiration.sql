ALTER TABLE purchase_order ADD COLUMN expires_at TIMESTAMP WITH TIME ZONE;

-- Los pedidos que ya estaban pendientes reciben un plazo completo a partir de la migración.
UPDATE purchase_order SET expires_at = now() + INTERVAL '30 minutes' WHERE status = 'PENDING';

ALTER TABLE purchase_order ADD CONSTRAINT purchase_order_pending_has_deadline
    CHECK (status <> 'PENDING' OR expires_at IS NOT NULL);

CREATE INDEX idx_purchase_order_pending_expiry ON purchase_order (expires_at, id) WHERE status = 'PENDING';
