package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ResourceNotFoundException;
import app.exception.ValidationException;
import app.model.Game;
import app.model.GamingSession;
import app.model.SessionStatus;
import app.model.SubscriptionTier;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@Transactional
public class GameService {

    public static final int MAX_TITLE_LENGTH = 255;
    public static final int MAX_GENRE_LENGTH = 100;
    public static final int MAX_REASON_LENGTH = 1000;

    private final GameRepository gameRepository;
    private final GamingSessionRepository sessionRepository;

    public GameService(GameRepository gameRepository, GamingSessionRepository sessionRepository) {
        this.gameRepository = gameRepository;
        this.sessionRepository = sessionRepository;
    }

    public Game create(UserPrincipal actor, String title, String genre, SubscriptionTier requiredTier, int maxSlots) {
        requireAdmin(actor, "Only administrators can add games to the catalog");
        validateGameData(title, genre, requiredTier, maxSlots);
        String trimmedTitle = title.trim();
        if (gameRepository.findByTitle(trimmedTitle).isPresent()) {
            throw new BusinessRuleException("Game with title already exists: " + trimmedTitle);
        }
        Game game = new Game(null, trimmedTitle, genre.trim(), requiredTier, maxSlots);
        return gameRepository.save(game);
    }

    public Game update(UserPrincipal actor, Long id, String title, String genre, SubscriptionTier requiredTier, int maxSlots) {
        requireAdmin(actor, "Only administrators can update games");
        if (id == null || id <= 0) {
            throw new ValidationException("Game id must be a positive integer");
        }
        Game existing = gameRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Game not found with id: " + id));
        validateGameData(title, genre, requiredTier, maxSlots);

        String trimmedTitle = title.trim();
        gameRepository.findByTitle(trimmedTitle).ifPresent(gameWithSameTitle -> {
            if (!gameWithSameTitle.getId().equals(id)) {
                throw new BusinessRuleException("Game title is already taken: " + trimmedTitle);
            }
        });

        long activeSessions = sessionRepository.countActiveOrPausedSessionsByGameId(id);
        if (maxSlots < activeSessions) {
            throw new BusinessRuleException("Cannot decrease max slots below current active sessions count: " + activeSessions);
        }

        if (existing.getRequiredTier() != requiredTier && activeSessions > 0) {
            throw new BusinessRuleException("Cannot change required tier of game that has active or paused sessions");
        }

        Game updated = existing.withDetails(trimmedTitle, genre.trim(), requiredTier, maxSlots);
        return gameRepository.save(updated);
    }

    @Transactional(readOnly = true)
    public Game getById(Long id) {
        if (id == null || id <= 0) {
            throw new ValidationException("Game id must be a positive integer");
        }
        return gameRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Game not found with id: " + id));
    }

    @Transactional(readOnly = true)
    public List<Game> getAll(String genreFilter, SubscriptionTier tierFilter, Boolean hasSlotsFilter) {
        String cleanGenre = (genreFilter != null && !genreFilter.isBlank())
                ? genreFilter.trim().toLowerCase(Locale.ROOT)
                : null;
        return gameRepository.findAllWithFilters(cleanGenre, tierFilter, hasSlotsFilter);
    }

    public void delete(UserPrincipal actor, Long id) {
        requireAdmin(actor, "Only administrators can delete games");
        if (id == null || id <= 0) {
            throw new ValidationException("Game id must be a positive integer");
        }
        gameRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Game not found with id: " + id));
        if (sessionRepository.hasActiveOrPausedSessionForGame(id)) {
            throw new BusinessRuleException("Cannot delete game that has active or paused sessions");
        }
        sessionRepository.deleteByGameId(id);
        gameRepository.deleteById(id);
    }

    @Transactional
    public Game scheduleMaintenance(UserPrincipal actor, Long id, int newMaxSlots, String reason) {
        requireAdmin(actor, "Only administrators can schedule game maintenance");
        if (id == null || id <= 0) {
            throw new ValidationException("Game id must be a positive integer");
        }
        if (newMaxSlots < 0) {
            throw new ValidationException("New max slots cannot be negative");
        }
        if (reason == null || reason.isBlank()) {
            throw new ValidationException("Maintenance reason cannot be empty");
        }
        if (reason.trim().length() > MAX_REASON_LENGTH) {
            throw new ValidationException("Maintenance reason must not exceed " + MAX_REASON_LENGTH + " characters");
        }

        Game game = gameRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Game not found with id: " + id));

        if (newMaxSlots >= game.getMaxSlots()) {
            throw new BusinessRuleException("Maintenance slots must be strictly less than current slots");
        }

        Game updatedGame = game.withDetails(game.getTitle(), game.getGenre(), game.getRequiredTier(), newMaxSlots);
        gameRepository.save(updatedGame);

        List<GamingSession> activeSessions = sessionRepository.findActiveOrPausedByGameIdForUpdate(id);

        Instant now = Instant.now();
        String note = "Terminated due to maintenance: " + reason.trim();
        for (GamingSession session : activeSessions) {
            session.setStatus(SessionStatus.COMPLETED);
            session.setEndedAt(now);
            session.setNotes(note);
            sessionRepository.save(session);
        }

        return updatedGame;
    }

    private void validateGameData(String title, String genre, SubscriptionTier requiredTier, int maxSlots) {
        if (title == null || title.isBlank()) {
            throw new ValidationException("Game title cannot be empty");
        }
        if (title.trim().length() > MAX_TITLE_LENGTH) {
            throw new ValidationException("Game title must not exceed " + MAX_TITLE_LENGTH + " characters");
        }
        if (genre == null || genre.isBlank()) {
            throw new ValidationException("Game genre cannot be empty");
        }
        if (genre.trim().length() > MAX_GENRE_LENGTH) {
            throw new ValidationException("Game genre must not exceed " + MAX_GENRE_LENGTH + " characters");
        }
        if (requiredTier == null) {
            throw new ValidationException("Required tier must be specified");
        }
        if (maxSlots <= 0) {
            throw new ValidationException("Max slots must be greater than zero");
        }
    }

    private void requireAdmin(UserPrincipal actor, String message) {
        if (actor == null || !actor.isAdmin()) {
            throw new ForbiddenException(message);
        }
    }
}
