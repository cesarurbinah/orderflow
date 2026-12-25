package io.github.cesarurbinah.orderflow.security;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Crea el primer administrador a partir de variables de entorno, si se definieron. */
@Component
class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties properties;
    private final Clock clock;

    AdminBootstrap(AppUserRepository users, PasswordEncoder passwordEncoder, SecurityProperties properties,
            Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = properties.adminEmail();
        String password = properties.adminPassword();
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (password.length() < 8) {
            throw new IllegalStateException("ORDERFLOW_ADMIN_PASSWORD must be at least 8 characters long");
        }
        String normalized = AuthService.normalize(email);
        users.findByEmail(normalized).ifPresentOrElse(
                existing -> {
                    // Nunca se promueve una cuenta existente: podría haberla registrado otra persona.
                    if (existing.getRole() != Role.ADMIN) {
                        log.warn("The configured admin email already belongs to a non-admin account");
                    }
                },
                () -> {
                    AppUser admin = new AppUser(normalized, passwordEncoder.encode(password), Role.ADMIN,
                            clock.instant());
                    // El correo del administrador lo define quien despliega la aplicación.
                    admin.verifyEmail(clock.instant());
                    users.save(admin);
                });
    }
}
