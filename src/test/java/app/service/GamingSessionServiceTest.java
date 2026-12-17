package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ResourceNotFoundException;
import app.exception.ValidationException;
import app.model.Game;
import app.model.GamingSession;
import app.model.Role;
import app.model.SessionStatus;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.InMemoryGameRepository;
import app.repository.InMemoryGamingSessionRepository;
import app.repository.InMemoryUserRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit tests for GamingSessionService (without Spring Context)")
class GamingSessionServiceTest {

    private GamingSessionRepository sessionRepository;
    private UserRepository userRepository;
    private GameRepository gameRepository;
    private GamingSessionService sessionService;

    private User standardUser;
    private User premiumUser;
    private User adminUser;
    private UserPrincipal standardPrincipal;
    private UserPrincipal premiumPrincipal;
    private UserPrincipal adminPrincipal;

    private Game basicGame;
    private Game premiumGame;

    @BeforeEach
    void setUp() {
        sessionRepository = InMemoryGamingSessionRepository.create();
        userRepository = InMemoryUserRepository.create();
        gameRepository = InMemoryGameRepository.create(sessionRepository);
        sessionService = new GamingSessionService(sessionRepository, userRepository, gameRepository);

        standardUser = userRepository.save(new User(null, "Alice", "alice@example.com", SubscriptionTier.BASIC, "hash", Role.USER));
        premiumUser = userRepository.save(new User(null, "Bob", "bob@example.com", SubscriptionTier.PREMIUM, "hash", Role.USER));
        adminUser = userRepository.save(new User(null, "Admin", "admin@example.com", SubscriptionTier.PREMIUM, "hash", Role.ADMIN));

        standardPrincipal = UserPrincipal.from(standardUser);
        premiumPrincipal = UserPrincipal.from(premiumUser);
        adminPrincipal = UserPrincipal.from(adminUser);

        basicGame = gameRepository.save(new Game(null, "CS2", "Shooter", SubscriptionTier.BASIC, 2));
        premiumGame = gameRepository.save(new Game(null, "Cyberpunk", "RPG", SubscriptionTier.PREMIUM, 1));
    }

    @Test
    @DisplayName("start() should create active session for authenticated user (explicit or omitted userId)")
    void shouldStartSessionSuccessfully() {
        GamingSession session = sessionService.start(standardPrincipal, null, basicGame.getId(), 720);

        assertNotNull(session.getId());
        assertEquals(standardUser.getId(), session.getUserId());
        assertEquals(basicGame.getId(), session.getGameId());
        assertEquals(720, session.getResolution());
        assertEquals(SessionStatus.ACTIVE, session.getStatus());
        assertNotNull(session.getStartedAt());
        assertNull(session.getEndedAt());
    }

    @Test
    @DisplayName("start() should forbid regular USER from starting session on behalf of another user")
    void shouldForbidStartingSessionForAnotherUser() {
        assertThrows(ForbiddenException.class,
                () -> sessionService.start(standardPrincipal, premiumUser.getId(), basicGame.getId(), 1080));
        assertEquals(0, sessionRepository.count());

        // Admin can start a session for a specific user
        GamingSession adminStarted = sessionService.start(adminPrincipal, premiumUser.getId(), basicGame.getId(), 1080);
        assertEquals(premiumUser.getId(), adminStarted.getUserId());
    }

    @Test
    @DisplayName("start() with null resolution should default to user tier max resolution")
    void shouldDefaultResolutionToUserTierMax() {
        GamingSession session1 = sessionService.start(standardPrincipal, standardUser.getId(), basicGame.getId(), null);
        assertEquals(1080, session1.getResolution());

        GamingSession session2 = sessionService.start(premiumPrincipal, premiumUser.getId(), premiumGame.getId(), null);
        assertEquals(2160, session2.getResolution());
    }

    @Test
    @DisplayName("start() should throw ValidationException on negative or zero resolution")
    void shouldThrowValidationExceptionOnNegativeOrZeroResolution() {
        ValidationException exNegative = assertThrows(ValidationException.class,
                () -> sessionService.start(standardPrincipal, null, basicGame.getId(), -100));
        assertEquals("Resolution must be a positive integer", exNegative.getMessage());

        ValidationException exZero = assertThrows(ValidationException.class,
                () -> sessionService.start(standardPrincipal, null, basicGame.getId(), 0));
        assertEquals("Resolution must be a positive integer", exZero.getMessage());
    }

    @Test
    @DisplayName("start() should throw ValidationException on invalid user or game id")
    void shouldThrowOnInvalidIds() {
        assertThrows(ValidationException.class, () -> sessionService.start(adminPrincipal, 0L, basicGame.getId(), 1080));
        assertThrows(ValidationException.class, () -> sessionService.start(adminPrincipal, -5L, basicGame.getId(), 1080));
        assertThrows(ValidationException.class, () -> sessionService.start(standardPrincipal, null, null, 1080));
        assertThrows(ValidationException.class, () -> sessionService.start(standardPrincipal, null, 0L, 1080));
    }

    @Test
    @DisplayName("start() should throw ResourceNotFoundException when user or game not found")
    void shouldThrowNotFoundWhenUserOrGameMissing() {
        assertThrows(ResourceNotFoundException.class, () -> sessionService.start(adminPrincipal, 999L, basicGame.getId(), 1080));
        assertThrows(ResourceNotFoundException.class, () -> sessionService.start(standardPrincipal, null, 999L, 1080));
    }

    @Test
    @DisplayName("start() should throw BusinessRuleException when resolution exceeds user tier")
    void shouldThrowWhenResolutionExceedsTierLimit() {
        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> sessionService.start(standardPrincipal, null, basicGame.getId(), 1440));
        assertTrue(ex.getMessage().contains("exceeds maximum allowed for user tier"));
    }

    @Test
    @DisplayName("start() should prevent StandardUser from launching PREMIUM game")
    void shouldPreventStandardUserFromPlayingPremiumGame() {
        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> sessionService.start(standardPrincipal, null, premiumGame.getId(), 1080));
        assertTrue(ex.getMessage().contains("does not allow playing game with required tier"));
    }

    @Test
    @DisplayName("start() should enforce concurrent sessions limit per user")
    void shouldEnforceUserConcurrentSessionsLimit() {
        sessionService.start(standardPrincipal, null, basicGame.getId(), 1080);

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> sessionService.start(standardPrincipal, null, basicGame.getId(), 720));
        assertTrue(ex.getMessage().contains("User has reached maximum concurrent sessions limit"));

        Game g2 = gameRepository.save(new Game(null, "Game 2", "Action", SubscriptionTier.BASIC, 5));
        Game g3 = gameRepository.save(new Game(null, "Game 3", "Action", SubscriptionTier.BASIC, 5));
        Game g4 = gameRepository.save(new Game(null, "Game 4", "Action", SubscriptionTier.BASIC, 5));

        sessionService.start(premiumPrincipal, null, basicGame.getId(), 1080);
        sessionService.start(premiumPrincipal, null, g2.getId(), 1080);
        sessionService.start(premiumPrincipal, null, g3.getId(), 1080);

        assertThrows(BusinessRuleException.class,
                () -> sessionService.start(premiumPrincipal, null, g4.getId(), 1080));
    }

    @Test
    @DisplayName("start() should enforce max slots limit per game")
    void shouldEnforceGameSlotsLimit() {
        sessionService.start(premiumPrincipal, null, premiumGame.getId(), 1080);

        User premium2 = userRepository.save(new User(null, "Carol", "carol@example.com", SubscriptionTier.PREMIUM, "hash", Role.USER));

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> sessionService.start(UserPrincipal.from(premium2), null, premiumGame.getId(), 1080));
        assertTrue(ex.getMessage().contains("slots are occupied for game"));
    }

    @Test
    @DisplayName("pause() and resume() should transition session states properly for owner and forbid other user")
    void shouldPauseAndResumeSessionWithOwnershipCheck() {
        GamingSession session = sessionService.start(standardPrincipal, null, basicGame.getId(), 1080);

        // Bob cannot pause Alice's session
        assertThrows(ForbiddenException.class, () -> sessionService.pause(premiumPrincipal, session.getId()));
        assertEquals(SessionStatus.ACTIVE, sessionRepository.findById(session.getId()).orElseThrow().getStatus());

        GamingSession paused = sessionService.pause(standardPrincipal, session.getId());
        assertEquals(SessionStatus.PAUSED, paused.getStatus());
        assertTrue(paused.isPaused());

        // Pausing already paused session should fail
        assertThrows(BusinessRuleException.class, () -> sessionService.pause(standardPrincipal, session.getId()));

        // Bob cannot resume Alice's session
        assertThrows(ForbiddenException.class, () -> sessionService.resume(premiumPrincipal, session.getId()));
        assertEquals(SessionStatus.PAUSED, sessionRepository.findById(session.getId()).orElseThrow().getStatus());

        GamingSession resumed = sessionService.resume(standardPrincipal, session.getId());
        assertEquals(SessionStatus.ACTIVE, resumed.getStatus());
        assertTrue(resumed.isActive());

        // Resuming already active session should fail
        assertThrows(BusinessRuleException.class, () -> sessionService.resume(standardPrincipal, session.getId()));
    }

    @Test
    @DisplayName("terminate() should complete session for owner or ADMIN and forbid other user")
    void shouldTerminateSessionWithAccessControl() {
        GamingSession session = sessionService.start(standardPrincipal, null, basicGame.getId(), 1080);

        assertThrows(ForbiddenException.class, () -> sessionService.terminate(premiumPrincipal, session.getId()));
        assertEquals(SessionStatus.ACTIVE, sessionRepository.findById(session.getId()).orElseThrow().getStatus());

        GamingSession terminated = sessionService.terminate(adminPrincipal, session.getId());
        assertEquals(SessionStatus.COMPLETED, terminated.getStatus());
        assertTrue(terminated.isCompleted());
        assertNotNull(terminated.getEndedAt());

        assertThrows(BusinessRuleException.class, () -> sessionService.terminate(standardPrincipal, session.getId()));
    }

    @Test
    @DisplayName("update() should update resolution/notes for owner and forbid other user without mutating data")
    void shouldUpdateResolutionAndNotesWithAccessControl() {
        GamingSession session = sessionService.start(standardPrincipal, null, basicGame.getId(), 720);

        // Bob cannot modify Alice's session
        assertThrows(ForbiddenException.class,
                () -> sessionService.update(premiumPrincipal, session.getId(), 1080, "Tampered"));
        GamingSession untouched = sessionRepository.findById(session.getId()).orElseThrow();
        assertEquals(720, untouched.getResolution());
        assertNull(untouched.getNotes());

        GamingSession updated = sessionService.update(standardPrincipal, session.getId(), 1080, "Upgraded stream");
        assertEquals(1080, updated.getResolution());
        assertEquals("Upgraded stream", updated.getNotes());

        assertThrows(BusinessRuleException.class, () -> sessionService.update(standardPrincipal, session.getId(), 2160, null));
        assertThrows(ValidationException.class, () -> sessionService.update(standardPrincipal, session.getId(), 0, null));
        assertThrows(ValidationException.class, () -> sessionService.update(standardPrincipal, session.getId(), -50, null));
        assertThrows(ValidationException.class, () -> sessionService.update(standardPrincipal, session.getId(), null, null));

        sessionService.terminate(standardPrincipal, session.getId());
        assertThrows(BusinessRuleException.class, () -> sessionService.update(standardPrincipal, session.getId(), 720, null));
    }

    @Test
    @DisplayName("delete() should only delete COMPLETED session and enforce ownership")
    void shouldDeleteCompletedSessionWithAccessControl() {
        GamingSession session = sessionService.start(standardPrincipal, null, basicGame.getId(), 1080);

        assertThrows(BusinessRuleException.class, () -> sessionService.delete(standardPrincipal, session.getId()));

        sessionService.pause(standardPrincipal, session.getId());
        assertThrows(BusinessRuleException.class, () -> sessionService.delete(standardPrincipal, session.getId()));

        sessionService.terminate(standardPrincipal, session.getId());

        // Bob cannot delete Alice's completed session
        assertThrows(ForbiddenException.class, () -> sessionService.delete(premiumPrincipal, session.getId()));
        assertTrue(sessionRepository.existsById(session.getId()));

        assertDoesNotThrow(() -> sessionService.delete(standardPrincipal, session.getId()));
        assertThrows(ResourceNotFoundException.class, () -> sessionService.getById(adminPrincipal, session.getId()));
    }

    @Test
    @DisplayName("getAll(), getAllDetailed() and getById() should isolate regular users and expose all data to ADMIN")
    void shouldIsolateSessionsBetweenUsersAndAllowAdminFullView() {
        GamingSession s1 = sessionService.start(standardPrincipal, null, basicGame.getId(), 1080);
        GamingSession s2 = sessionService.start(premiumPrincipal, null, basicGame.getId(), 1080);
        sessionService.pause(premiumPrincipal, s2.getId());

        // Alice sees only her own sessions
        List<GamingSession> aliceSessions = sessionService.getAll(standardPrincipal, null, null, null);
        assertEquals(1, aliceSessions.size());
        assertEquals(s1.getId(), aliceSessions.getFirst().getId());

        assertEquals(1, sessionService.getAllDetailed(standardPrincipal).size());
        assertEquals(s1.getId(), sessionService.getById(standardPrincipal, s1.getId()).getId());

        // Alice cannot view Bob's session by id or filter by Bob's userId
        assertThrows(ForbiddenException.class, () -> sessionService.getById(standardPrincipal, s2.getId()));
        assertThrows(ForbiddenException.class, () -> sessionService.getAll(standardPrincipal, premiumUser.getId(), null, null));

        // Admin sees all sessions and can filter by any user/game/status
        assertEquals(2, sessionService.getAll(adminPrincipal, null, null, null).size());
        assertEquals(2, sessionService.getAllDetailed(adminPrincipal).size());
        assertEquals(1, sessionService.getAll(adminPrincipal, standardUser.getId(), null, null).size());
        assertEquals(2, sessionService.getAll(adminPrincipal, null, basicGame.getId(), null).size());
        assertEquals(1, sessionService.getAll(adminPrincipal, null, null, SessionStatus.ACTIVE).size());
        assertEquals(1, sessionService.getAll(adminPrincipal, null, null, SessionStatus.PAUSED).size());
        assertEquals(0, sessionService.getAll(adminPrincipal, null, null, SessionStatus.COMPLETED).size());
    }
}
