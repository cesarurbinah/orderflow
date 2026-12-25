package io.github.cesarurbinah.orderflow;

import java.time.Instant;

import io.github.cesarurbinah.orderflow.security.AppUser;
import io.github.cesarurbinah.orderflow.security.AppUserRepository;
import io.github.cesarurbinah.orderflow.security.Role;
import io.github.cesarurbinah.orderflow.security.TokenService;

/** Crea un usuario real y devuelve la cabecera Authorization que lo identifica. */
public final class TestAuth {

    private TestAuth() { }

    public static String bearer(AppUserRepository users, TokenService tokens, Role role) {
        String email = role.name().toLowerCase() + "-" + System.nanoTime() + "@test.local";
        AppUser account = new AppUser(email, "not-used-to-log-in", role, Instant.now());
        account.verifyEmail(Instant.now());
        AppUser user = users.save(account);
        return "Bearer " + tokens.issue(user).accessToken();
    }
}
