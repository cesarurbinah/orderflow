ALTER TABLE app_user ADD COLUMN email_verified_at TIMESTAMP WITH TIME ZONE;

-- Las cuentas creadas antes de existir la verificación se dan por verificadas.
UPDATE app_user SET email_verified_at = created_at;

-- Un enlace vigente por usuario: pedir otro invalida el anterior. Solo se guarda el hash.
CREATE TABLE email_verification (
    user_id BIGINT PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
