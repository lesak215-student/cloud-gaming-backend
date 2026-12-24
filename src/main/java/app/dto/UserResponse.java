package app.dto;

import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;

public record UserResponse(
        Long id,
        String name,
        String email,
        SubscriptionTier subscriptionTier,
        Role role,
        int maxConcurrentSessions,
        int maxStreamingResolution
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getSubscriptionTier(),
                user.getRole(),
                user.getMaxConcurrentSessions(),
                user.getMaxStreamingResolution()
        );
    }
}
