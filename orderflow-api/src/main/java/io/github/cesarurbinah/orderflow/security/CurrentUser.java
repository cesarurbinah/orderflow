package io.github.cesarurbinah.orderflow.security;

import java.util.List;

import org.springframework.security.oauth2.jwt.Jwt;

/** Quién hace la petición, ya validado. Los módulos de negocio no necesitan conocer el token. */
public record CurrentUser(Long id, boolean admin) {

    public static CurrentUser from(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return new CurrentUser(Long.valueOf(jwt.getSubject()),
                roles != null && roles.contains(Role.ADMIN.name()));
    }
}
