package app.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class MaintenanceRequest {

    @NotNull(message = "New max slots must be specified")
    @Min(value = 0, message = "New max slots cannot be negative")
    public Integer newMaxSlots;

    @NotBlank(message = "Maintenance reason cannot be empty")
    @Size(max = 1000, message = "Maintenance reason must not exceed 1000 characters")
    public String reason;

    public MaintenanceRequest() {}

    public MaintenanceRequest(Integer newMaxSlots, String reason) {
        this.newMaxSlots = newMaxSlots;
        this.reason = reason;
    }
}
