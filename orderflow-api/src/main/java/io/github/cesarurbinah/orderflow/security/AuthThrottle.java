package io.github.cesarurbinah.orderflow.security;

import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.common.error.TooManyRequestsException;

/** Qué se limita en la autenticación y con qué clave. */
@Component
class AuthThrottle {

    private final RateLimiter limiter;
    private final RateLimitProperties properties;

    AuthThrottle(RateLimiter limiter, RateLimitProperties properties) {
        this.limiter = limiter;
        this.properties = properties;
    }

    /**
     * El intento se cuenta antes de comprobar la contraseña. El límite por IP frena a quien prueba
     * muchas cuentas; el de cuenta e IP, a quien prueba muchas contraseñas. No se bloquea la cuenta
     * a secas para que nadie pueda dejar fuera a otro usuario fallando a propósito.
     */
    void checkLogin(String clientIp, String email) {
        require("rate:login:ip:" + ClientAddress.bucket(clientIp), properties.loginPerIp());
        require(accountKey(clientIp, email), properties.loginPerAccount());
    }

    void loginSucceeded(String clientIp, String email) {
        limiter.reset(accountKey(clientIp, email));
    }

    void checkRegistration(String clientIp) {
        require("rate:register:ip:" + ClientAddress.bucket(clientIp), properties.registerPerIp());
    }

    void checkVerificationEmail(Long userId) {
        require("rate:verify:user:" + userId, properties.verificationPerUser());
    }

    void checkMcp(String userId) {
        require("rate:mcp:user:" + userId, properties.mcpPerUser());
    }

    void checkPasswordChange(Long userId) {
        require("rate:password:user:" + userId, properties.loginPerAccount());
    }

    /** Por IP y por correo, exista o no la cuenta: el límite no revela quién está registrado. */
    void checkPasswordReset(String clientIp, String email) {
        require("rate:reset:ip:" + ClientAddress.bucket(clientIp), properties.registerPerIp());
        require("rate:reset:email:" + Sha256.hex(AuthService.normalize(email)), properties.verificationPerUser());
    }

    private void require(String key, RateLimitProperties.Rule rule) {
        limiter.tryAcquire(key, rule).ifPresent(wait -> {
            throw new TooManyRequestsException(wait);
        });
    }

    /** Se guarda un hash para no dejar correos en Redis. */
    private static String accountKey(String clientIp, String email) {
        return "rate:login:account:"
                + Sha256.hex(ClientAddress.bucket(clientIp) + "|" + AuthService.normalize(email));
    }
}
