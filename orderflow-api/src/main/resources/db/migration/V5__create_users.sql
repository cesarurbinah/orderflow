CREATE TABLE app_user (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Admite NULL: los pedidos anteriores a esta migración no tienen dueño y solo los ve un administrador.
ALTER TABLE purchase_order ADD COLUMN customer_id BIGINT REFERENCES app_user (id);

CREATE INDEX idx_purchase_order_customer_id ON purchase_order (customer_id);
