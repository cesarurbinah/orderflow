package io.github.cesarurbinah.orderflow.security;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /** Devuelve solo el id para no cargar el token antes de bloquear su sesión. */
    @Query("select t.sessionId from RefreshToken t where t.tokenHash = :hash")
    Optional<Long> findSessionId(@Param("hash") String hash);

    Optional<RefreshToken> findByTokenHash(String tokenHash);
}
