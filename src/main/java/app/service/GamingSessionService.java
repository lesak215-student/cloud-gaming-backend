package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ResourceNotFoundException;
import app.exception.ValidationException;
import app.model.Game;
import app.model.GamingSession;
import app.model.SessionStatus;
import app.model.User;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@Transactional
public class GamingSessionService {

    private final GamingSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final GameRepository gameRepository;

    public GamingSessionService(GamingSessionRepository sessionRepository,
                                UserRepository userRepository,
                                GameRepository gameRepository) {
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.gameRepository = gameRepository;
    }

    public GamingSession start(UserPrincipal actor, Long requestedUserId, Long gameId, Integer resolution) {
        requireAuthenticated(actor);
        Long targetUserId = (requestedUserId != null) ? requestedUserId : actor.getId();
        if (!actor.isAdmin() && !actor.getId().equals(targetUserId)) {
            throw new ForbiddenException("You can only start gaming sessions for your own account");
        }
        return start(targetUserId, gameId, resolution);
    }

    public GamingSession start(Long userId, Long gameId, Integer resolution) {
        if (userId == null || userId <= 0) {
            throw new ValidationException("User id must be a positive integer");
        }
        if (gameId == null || gameId <= 0) {
            throw new ValidationException("Game id must be a positive integer");
        }
        if (resolution != null && resolution <= 0) {
            throw new ValidationException("Resolution must be a positive integer");
        }

        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        Game game = gameRepository.findByIdForUpdate(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("Game not found with id: " + gameId));

        int effectiveResolution = (resolution == null) ? user.getMaxStreamingResolution() : resolution;
        if (effectiveResolution > user.getMaxStreamingResolution()) {
            throw new BusinessRuleException("Resolution " + effectiveResolution + "p exceeds maximum allowed for user tier: " + user.getMaxStreamingResolution() + "p");
        }

        if (!user.canPlayGame(game)) {
            throw new BusinessRuleException("User subscription tier " + user.getSubscriptionTier() + " does not allow playing game with required tier " + game.getRequiredTier());
        }

        long activeUserSessions = sessionRepository.countActiveOrPausedSessionsByUserId(userId);
        if (activeUserSessions >= user.getMaxConcurrentSessions()) {
            throw new BusinessRuleException("User has reached maximum concurrent sessions limit: " + user.getMaxConcurrentSessions());
        }

        long activeGameSessions = sessionRepository.countActiveOrPausedSessionsByGameId(gameId);
        if (activeGameSessions >= game.getMaxSlots()) {
            throw new BusinessRuleException("All " + game.getMaxSlots() + " slots are occupied for game: " + game.getTitle());
        }

        GamingSession session = new GamingSession(null, user, game, Instant.now(), null, effectiveResolution, SessionStatus.ACTIVE);
        return sessionRepository.save(session);
    }

    public GamingSession pause(UserPrincipal actor, Long id) {
        requireAuthenticated(actor);
        GamingSession session = lockAndAuthorize(actor, id, "You do not have permission to pause another user's session");
        return pauseLocked(session);
    }

    public GamingSession pause(Long id) {
        GamingSession session = lockSession(id);
        return pauseLocked(session);
    }

    public GamingSession resume(UserPrincipal actor, Long id) {
        requireAuthenticated(actor);
        GamingSession session = lockAndAuthorize(actor, id, "You do not have permission to resume another user's session");
        return resumeLocked(session);
    }

    public GamingSession resume(Long id) {
        GamingSession session = lockSession(id);
        return resumeLocked(session);
    }

    public GamingSession terminate(UserPrincipal actor, Long id) {
        requireAuthenticated(actor);
        GamingSession session = lockAndAuthorize(actor, id, "You do not have permission to terminate another user's session");
        return terminateLocked(session);
    }

    public GamingSession terminate(Long id) {
        GamingSession session = lockSession(id);
        return terminateLocked(session);
    }

    public GamingSession update(UserPrincipal actor, Long id, Integer newResolution, String notes) {
        requireAuthenticated(actor);
        validateUpdateParams(newResolution, notes);
        GamingSession session = lockAndAuthorize(actor, id, "You do not have permission to modify another user's session");
        return updateLocked(session, newResolution, notes);
    }

    public GamingSession update(Long id, Integer newResolution) {
        return update(id, newResolution, null);
    }

    public GamingSession update(Long id, Integer newResolution, String notes) {
        validateUpdateParams(newResolution, notes);
        GamingSession session = lockSession(id);
        return updateLocked(session, newResolution, notes);
    }

    @Transactional(readOnly = true)
    public GamingSession getById(UserPrincipal actor, Long id) {
        requireAuthenticated(actor);
        GamingSession session = getById(id);
        requireSessionAccess(actor, session, "You do not have permission to view another user's session");
        return session;
    }

    @Transactional(readOnly = true)
    public GamingSession getById(Long id) {
        validatePositiveId(id);
        return sessionRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new ResourceNotFoundException("Session not found with id: " + id));
    }

    @Transactional(readOnly = true)
    public List<GamingSession> getAll(UserPrincipal actor, Long userIdFilter, Long gameIdFilter, SessionStatus statusFilter) {
        requireAuthenticated(actor);
        Long effectiveUserId;
        if (actor.isAdmin()) {
            effectiveUserId = userIdFilter;
        } else {
            if (userIdFilter != null && !actor.getId().equals(userIdFilter)) {
                throw new ForbiddenException("You can only view your own gaming sessions");
            }
            effectiveUserId = actor.getId();
        }
        return sessionRepository.findAll(effectiveUserId, gameIdFilter, statusFilter);
    }

    @Transactional(readOnly = true)
    public List<GamingSession> getAll(Long userIdFilter, Long gameIdFilter, SessionStatus statusFilter) {
        return sessionRepository.findAll(userIdFilter, gameIdFilter, statusFilter);
    }

    @Transactional(readOnly = true)
    public List<GamingSession> getAllDetailed(UserPrincipal actor) {
        requireAuthenticated(actor);
        if (actor.isAdmin()) {
            return sessionRepository.findAllDetailed();
        }
        return sessionRepository.findByUserId(actor.getId());
    }

    @Transactional(readOnly = true)
    public List<GamingSession> getAllDetailed() {
        return sessionRepository.findAllDetailed();
    }

    public void delete(UserPrincipal actor, Long id) {
        requireAuthenticated(actor);
        GamingSession session = lockAndAuthorize(actor, id, "You do not have permission to delete another user's session");
        deleteLocked(session);
    }

    public void delete(Long id) {
        GamingSession session = lockSession(id);
        deleteLocked(session);
    }

    private GamingSession lockSession(Long id) {
        validatePositiveId(id);
        return sessionRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Session not found with id: " + id));
    }

    private GamingSession lockAndAuthorize(UserPrincipal actor, Long id, String forbiddenMessage) {
        GamingSession session = lockSession(id);
        requireSessionAccess(actor, session, forbiddenMessage);
        return session;
    }

    private GamingSession pauseLocked(GamingSession session) {
        if (session.getStatus() != SessionStatus.ACTIVE) {
            throw new BusinessRuleException("Cannot pause session with status: " + session.getStatus());
        }
        GamingSession updated = session.paused();
        GamingSession saved = sessionRepository.save(updated);
        return reloadWithDetails(saved);
    }

    private GamingSession resumeLocked(GamingSession session) {
        if (session.getStatus() != SessionStatus.PAUSED) {
            throw new BusinessRuleException("Cannot resume session with status: " + session.getStatus());
        }
        GamingSession updated = session.resumed();
        GamingSession saved = sessionRepository.save(updated);
        return reloadWithDetails(saved);
    }

    private GamingSession terminateLocked(GamingSession session) {
        if (session.getStatus() == SessionStatus.COMPLETED) {
            throw new BusinessRuleException("Session is already completed");
        }
        GamingSession updated = session.completed(Instant.now());
        GamingSession saved = sessionRepository.save(updated);
        return reloadWithDetails(saved);
    }

    private GamingSession updateLocked(GamingSession session, Integer newResolution, String notes) {
        if (session.getStatus() == SessionStatus.COMPLETED) {
            throw new BusinessRuleException("Cannot modify completed session");
        }
        int effectiveResolution = session.getResolution();
        if (newResolution != null) {
            User user = session.getUser();
            if (user == null && session.getUserId() != null) {
                user = userRepository.findById(session.getUserId())
                        .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + session.getUserId()));
            }
            if (user != null && newResolution > user.getMaxStreamingResolution()) {
                throw new BusinessRuleException("Resolution " + newResolution + "p exceeds maximum allowed for user tier: " + user.getMaxStreamingResolution() + "p");
            }
            effectiveResolution = newResolution;
        }
        String effectiveNotes = (notes != null) ? notes : session.getNotes();
        GamingSession updated = new GamingSession(
                session.getId(),
                session.getUser(),
                session.getGame(),
                session.getStartedAt(),
                session.getEndedAt(),
                effectiveResolution,
                session.getStatus(),
                effectiveNotes
        );
        GamingSession saved = sessionRepository.save(updated);
        return reloadWithDetails(saved);
    }

    private void deleteLocked(GamingSession session) {
        if (session.getStatus() != SessionStatus.COMPLETED) {
            throw new BusinessRuleException("Cannot delete session that is not completed; terminate it first");
        }
        sessionRepository.deleteById(session.getId());
    }

    private GamingSession reloadWithDetails(GamingSession saved) {
        return sessionRepository.findByIdWithDetails(saved.getId()).orElse(saved);
    }

    private void validatePositiveId(Long id) {
        if (id == null || id <= 0) {
            throw new ValidationException("Session id must be a positive integer");
        }
    }

    private void validateUpdateParams(Integer newResolution, String notes) {
        if (newResolution == null && notes == null) {
            throw new ValidationException("At least one field (resolution or notes) must be provided for update");
        }
        if (newResolution != null && newResolution <= 0) {
            throw new ValidationException("New resolution must be a positive integer");
        }
    }

    private void requireAuthenticated(UserPrincipal actor) {
        if (actor == null || actor.getId() == null) {
            throw new ForbiddenException("Authenticated user context is required");
        }
    }

    private void requireSessionAccess(UserPrincipal actor, GamingSession session, String message) {
        if (!actor.isAdmin() && !actor.getId().equals(session.getUserId())) {
            throw new ForbiddenException(message);
        }
    }
}
