package io.github.cesarurbinah.orderflow.security;

public record UserResponse(Long id, String email, Role role) {

    public static UserResponse from(AppUser user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRole());
    }
}
