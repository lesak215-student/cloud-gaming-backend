package app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AdminResetPasswordRequest {
    @NotBlank(message = "New password cannot be empty")
    @Size(min = 6, max = 72, message = "Password must be between 6 and 72 characters long")
    public String newPassword;
}
