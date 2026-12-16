package app.dto;

import app.model.SubscriptionTier;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public class UpdateUserRequest {
    @NotBlank(message = "User name cannot be empty")
    public String name;

    @NotBlank(message = "User email cannot be empty")
    @Email(message = "User email must be a valid email address")
    public String email;

    public SubscriptionTier subscriptionTier;
}
