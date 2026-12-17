package app.http.dto;

import app.domain.model.Role;
import jakarta.validation.constraints.NotNull;

public record RoleUpdateRequest(
        @NotNull(message = "Role must not be null")
        Role role
) {
}
