package app.dto;

import app.model.GamingSession;
import app.model.SessionStatus;

import java.time.Instant;

public record GamingSessionResponse(
        Long id,
        Long userId,
        Long gameId,
        UserResponse user,
        GameResponse game,
        Instant startedAt,
        Instant endedAt,
        int resolution,
        SessionStatus status,
        String notes
) {
    public static GamingSessionResponse from(GamingSession session) {
        UserResponse userResponse = session.getUser() != null ? UserResponse.from(session.getUser()) : null;
        GameResponse gameResponse = session.getGame() != null ? GameResponse.from(session.getGame()) : null;
        return new GamingSessionResponse(
                session.getId(),
                session.getUserId(),
                session.getGameId(),
                userResponse,
                gameResponse,
                session.getStartedAt(),
                session.getEndedAt(),
                session.getResolution(),
                session.getStatus(),
                session.getNotes()
        );
    }
}
