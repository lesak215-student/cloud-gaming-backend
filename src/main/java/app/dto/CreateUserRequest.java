package app.dto;

import app.model.Role;
import app.model.SubscriptionTier;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class CreateUserRequest {
    @NotBlank(message = "User name cannot be empty")
    @Size(max = 255, message = "User name must not exceed 255 characters")
    public String name;

    @NotBlank(message = "User email cannot be empty")
    @Size(max = 255, message = "User email must not exceed 255 characters")
    @Pattern(regexp = "^\\s*[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\s*$",
            message = "User email must be a valid email address without spaces or colons")
    public String email;

    @NotBlank(message = "Password cannot be empty")
    @Size(min = 6, max = 72, message = "Password must be between 6 and 72 characters long")
    public String password;

    @NotNull(message = "Subscription tier is required")
    public SubscriptionTier subscriptionTier;

    public Role role;
}
