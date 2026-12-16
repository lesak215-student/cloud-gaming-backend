package app.dto;

import app.model.Game;
import app.model.SubscriptionTier;

public record GameResponse(
        Long id,
        String title,
        String genre,
        SubscriptionTier requiredTier,
        int maxSlots
) {
    public static GameResponse from(Game game) {
        return new GameResponse(
                game.getId(),
                game.getTitle(),
                game.getGenre(),
                game.getRequiredTier(),
                game.getMaxSlots()
        );
    }
}
