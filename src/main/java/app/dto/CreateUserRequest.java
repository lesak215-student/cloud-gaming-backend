package app.dto;

import app.model.Role;
import app.model.SubscriptionTier;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class CreateUserRequest {
    @NotBlank(message = "User name cannot be empty")
    public String name;

    @NotBlank(message = "User email cannot be empty")
    @Email(message = "User email must be a valid email address")
    public String email;

    @NotBlank(message = "Password cannot be empty")
    @Size(min = 6, message = "Password must be at least 6 characters long")
    public String password;

    @NotNull(message = "Subscription tier is required")
    public SubscriptionTier subscriptionTier;

    public Role role;
}
