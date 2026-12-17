package app.dto;

import app.model.SubscriptionTier;
import jakarta.validation.constraints.NotNull;

public class UpdateSubscriptionRequest {
    @NotNull(message = "Subscription tier is required")
    public SubscriptionTier subscriptionTier;
}
