package app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ChangePasswordRequest {
    @NotBlank(message = "Current password cannot be empty")
    @Size(max = 72, message = "Password must not exceed 72 characters")
    public String currentPassword;

    @NotBlank(message = "New password cannot be empty")
    @Size(min = 6, max = 72, message = "Password must be between 6 and 72 characters long")
    public String newPassword;
}
