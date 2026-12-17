package app.http.dto;

import jakarta.validation.constraints.NotNull;

public record AssignOwnerRequest(
        @NotNull(message = "User id must not be null")
        Long userId
) {
}
