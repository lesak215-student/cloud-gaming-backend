package app.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class RegisterRequest {
    @NotBlank(message = "User name cannot be empty")
    public String name;

    @NotBlank(message = "User email cannot be empty")
    @Email(message = "User email must be a valid email address")
    public String email;

    @NotBlank(message = "Password cannot be empty")
    @Size(min = 6, message = "Password must be at least 6 characters long")
    public String password;
}
