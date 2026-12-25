package app.http.dto;

import app.domain.model.AppUser;
import app.domain.model.Role;

import java.time.Instant;

public record UserResponse(
        Long id,
        String username,
        Role role,
        boolean enabled,
        Instant createdAt
) {
    public static UserResponse fromDomain(AppUser user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.isEnabled(),
                user.getCreatedAt()
        );
    }
}
