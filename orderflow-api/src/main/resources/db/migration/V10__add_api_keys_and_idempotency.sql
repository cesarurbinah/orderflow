-- Claves personales para clientes MCP. Solo se guarda el hash.
CREATE TABLE api_key (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    name VARCHAR(50) NOT NULL,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_api_key_user_id ON api_key (user_id);

-- La clave primaria es la que impide crear dos pedidos con la misma Idempotency-Key.
CREATE TABLE idempotency_key (
    user_id BIGINT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    idem_key VARCHAR(100) NOT NULL,
    fingerprint TEXT NOT NULL,
    order_id BIGINT REFERENCES purchase_order (id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, idem_key)
);

CREATE INDEX idx_idempotency_key_created_at ON idempotency_key (created_at);
