package app.domain.model;

import app.domain.exception.ForbiddenException;
import app.domain.exception.UnauthorizedException;

public record Actor(Long userId, Role role) {

    @FunctionalInterface
    public interface Provider {
        Actor currentActor();
    }

    public static Actor user(Long userId) {
        return new Actor(userId, Role.USER);
    }

    public static Actor admin(Long userId) {
        return new Actor(userId, Role.ADMIN);
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public void requireAuthenticated() {
        if (role == null || (role != Role.ADMIN && userId == null)) {
            throw new UnauthorizedException("Authentication is required");
        }
    }

    public void requireAdmin() {
        requireAuthenticated();
        if (!isAdmin()) {
            throw new ForbiddenException("Administrator privileges required");
        }
    }

    public void requireOwnerOrAdmin(Long ownerId) {
        requireAuthenticated();
        if (!isAdmin() && (ownerId == null || !userId.equals(ownerId))) {
            throw new ForbiddenException("Access denied to resource owned by another user");
        }
    }
}
