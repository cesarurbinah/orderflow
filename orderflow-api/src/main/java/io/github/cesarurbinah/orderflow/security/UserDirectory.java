package io.github.cesarurbinah.orderflow.security;

import java.util.Optional;

import org.springframework.stereotype.Service;

/** Lo único que otros módulos pueden preguntar sobre un usuario. */
@Service
public class UserDirectory {

    private final AppUserRepository users;

    public UserDirectory(AppUserRepository users) {
        this.users = users;
    }

    public Optional<String> findEmail(Long userId) {
        return users.findById(userId).map(AppUser::getEmail);
    }

    public boolean isEmailVerified(Long userId) {
        return users.findById(userId).map(AppUser::isEmailVerified).orElse(false);
    }
}
