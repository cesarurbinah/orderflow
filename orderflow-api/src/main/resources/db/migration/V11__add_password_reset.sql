-- Un enlace de recuperación vigente por usuario. Solo se guarda el hash.
CREATE TABLE password_reset (
    user_id BIGINT PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
