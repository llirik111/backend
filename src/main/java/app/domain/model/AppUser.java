package app.domain.model;

import app.domain.exception.ValidationException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;

@Entity
@Table(name = "users")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username", nullable = false, unique = true, length = 100)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    private Role role;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public AppUser() {
    }

    public AppUser(Long id) {
        this.id = id;
    }

    public AppUser(Long id, String username, String passwordHash, Role role, boolean enabled, Instant createdAt) {
        this.id = id;
        this.username = validateUsername(username);
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new ValidationException("Password hash must not be blank");
        }
        if (role == null) {
            throw new ValidationException("Role must not be null");
        }
        this.passwordHash = passwordHash;
        this.role = role;
        this.enabled = enabled;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
    }

    public static AppUser create(String username, String passwordHash, Role role) {
        return new AppUser(null, username, passwordHash, role, true, Instant.now());
    }

    public static String validateUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            throw new ValidationException("Username must not be blank");
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() < 3 || normalized.length() > 100) {
            throw new ValidationException("Username length must be between 3 and 100 characters");
        }
        if (!normalized.matches("^[a-z0-9._@-]+$")) {
            throw new ValidationException("Username contains invalid characters");
        }
        return normalized;
    }

    public static void validateRawPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.trim().isEmpty()) {
            throw new ValidationException("Password must not be blank");
        }
        if (rawPassword.length() < 6) {
            throw new ValidationException("Password length must be at least 6 characters");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ValidationException("Password must not exceed 72 UTF-8 bytes");
        }
    }

    public void changeRole(Role newRole) {
        if (newRole == null) {
            throw new ValidationException("Role must not be null");
        }
        this.role = newRole;
    }

    public void lock() {
        this.enabled = false;
    }

    public void unlock() {
        this.enabled = true;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AppUser other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return AppUser.class.hashCode();
    }
}
