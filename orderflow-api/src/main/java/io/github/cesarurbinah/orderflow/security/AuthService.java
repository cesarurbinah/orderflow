package io.github.cesarurbinah.orderflow.security;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.UnauthorizedException;

/**
 * Sin {@code @Transactional} a propósito: BCrypt es lento y no debe retener una conexión a la base
 * de datos. Cada consulta abre su propia transacción y la restricción única protege el registro.
 */
@Service
public class AuthService {

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final Clock clock;
    private final AuthThrottle throttle;
    private final SessionService sessions;
    private final EmailVerificationService verification;
    private final boolean verificationRequired;
    private final String dummyHash;

    public AuthService(AppUserRepository users, PasswordEncoder passwordEncoder, TokenService tokens, Clock clock,
            AuthThrottle throttle, SessionService sessions, EmailVerificationService verification,
            @Value("${orderflow.verification.required}") boolean verificationRequired) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.clock = clock;
        this.throttle = throttle;
        this.sessions = sessions;
        this.verification = verification;
        this.verificationRequired = verificationRequired;
        this.dummyHash = passwordEncoder.encode("dummy-password-for-constant-time");
    }

    public UserResponse register(RegisterRequest request, String clientIp) {
        throttle.checkRegistration(clientIp);
        String email = normalize(request.email());
        PasswordPolicy.require(request.password());
        if (users.existsByEmail(email)) {
            throw new ConflictException("Email is already registered");
        }
        AppUser user = new AppUser(email, passwordEncoder.encode(request.password()), Role.CUSTOMER, clock.instant());
        // Sin correo real nadie podría abrir el enlace: la cuenta nace verificada.
        if (!verificationRequired) {
            user.verifyEmail(clock.instant());
        }
        AppUser saved = users.save(user);
        if (verificationRequired) {
            verification.sendTo(saved.getId(), saved.getEmail());
        }
        return UserResponse.from(saved);
    }

    public TokenResponse login(LoginRequest request, String clientIp) {
        throttle.checkLogin(clientIp, request.email());
        Optional<AppUser> user = users.findByEmail(normalize(request.email()));
        // Se compara siempre contra un hash para que el tiempo de respuesta no revele si el email existe.
        String hash = user.map(AppUser::getPasswordHash).orElse(dummyHash);
        boolean matches = !PasswordPolicy.tooLong(request.password()) && passwordEncoder.matches(request.password(), hash);
        if (user.isEmpty() || !matches) {
            throw new UnauthorizedException("Invalid email or password");
        }
        throttle.loginSucceeded(clientIp, request.email());
        return response(user.get(), sessions.open(user.get().getId()));
    }

    public TokenResponse refresh(String refreshToken) {
        // La excepción se lanza aquí, con la transacción de rotación ya confirmada.
        SessionService.Issued issued = sessions.rotate(refreshToken).orElseThrow(AuthService::invalidRefreshToken);
        // El rol se lee de nuevo: un cambio de permisos se aplica en la siguiente renovación.
        AppUser user = users.findById(issued.userId()).orElseThrow(AuthService::invalidRefreshToken);
        return response(user, issued);
    }

    public void logout(String refreshToken) {
        sessions.revoke(refreshToken);
    }

    private TokenResponse response(AppUser user, SessionService.Issued session) {
        AccessToken access = tokens.issue(user);
        return new TokenResponse(access.accessToken(), "Bearer", access.expiresIn(),
                session.refreshToken(), session.expiresInSeconds());
    }

    private static UnauthorizedException invalidRefreshToken() {
        return new UnauthorizedException("Invalid refresh token");
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
