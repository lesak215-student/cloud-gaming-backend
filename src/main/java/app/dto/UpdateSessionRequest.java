package app.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class UpdateSessionRequest {
    @Positive(message = "Resolution must be a positive integer")
    public Integer resolution;

    @Size(max = 1000, message = "Session notes must not exceed 1000 characters")
    public String notes;
}
