package app.dto;

import app.model.Role;
import jakarta.validation.constraints.NotNull;

public class UpdateRoleRequest {
    @NotNull(message = "User role is required")
    public Role role;
}
