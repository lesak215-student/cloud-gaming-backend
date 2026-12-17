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
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.InMemoryGameRepository;
import app.repository.InMemoryGamingSessionRepository;
import app.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit tests for GameService (without Spring Context)")
class GameServiceTest {

    private GameRepository gameRepository;
    private GamingSessionRepository sessionRepository;
    private GameService gameService;
    private UserPrincipal adminPrincipal;
    private UserPrincipal regularUserPrincipal;

    @BeforeEach
    void setUp() {
        sessionRepository = InMemoryGamingSessionRepository.create();
        gameRepository = InMemoryGameRepository.create(sessionRepository);
        gameService = new GameService(gameRepository, sessionRepository);
        adminPrincipal = new UserPrincipal(1L, "admin@test.com", "hash", Role.ADMIN);
        regularUserPrincipal = new UserPrincipal(2L, "alice@test.com", "hash", Role.USER);
    }

    @Test
    @DisplayName("create() should create game for ADMIN and forbid regular USER")
    void shouldCreateGameForAdminAndDenyUser() {
        assertThrows(ForbiddenException.class,
                () -> gameService.create(regularUserPrincipal, "Unauthorized Game", "RPG", SubscriptionTier.BASIC, 5));
        assertEquals(0, gameRepository.count());

        Game game = gameService.create(adminPrincipal, "Cyberpunk 2077", "RPG", SubscriptionTier.PREMIUM, 5);

        assertNotNull(game.getId());
        assertEquals("Cyberpunk 2077", game.getTitle());
        assertEquals("RPG", game.getGenre());
        assertEquals(SubscriptionTier.PREMIUM, game.getRequiredTier());
        assertEquals(5, game.getMaxSlots());
    }

    @Test
    @DisplayName("create() should throw ValidationException on invalid game data")
    void shouldThrowValidationExceptionOnInvalidGameData() {
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, null, "RPG", SubscriptionTier.BASIC, 2));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "   ", "RPG", SubscriptionTier.BASIC, 2));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "Dota 2", null, SubscriptionTier.BASIC, 2));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "Dota 2", "   ", SubscriptionTier.BASIC, 2));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "Dota 2", "MOBA", null, 2));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "Dota 2", "MOBA", SubscriptionTier.BASIC, 0));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "Dota 2", "MOBA", SubscriptionTier.BASIC, -5));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "T".repeat(256), "MOBA", SubscriptionTier.BASIC, 2));
        assertThrows(ValidationException.class, () -> gameService.create(adminPrincipal, "Dota 2", "G".repeat(101), SubscriptionTier.BASIC, 2));
    }

    @Test
    @DisplayName("create() should throw BusinessRuleException on duplicate title")
    void shouldThrowOnDuplicateTitle() {
        gameService.create(adminPrincipal, "CS2", "Shooter", SubscriptionTier.BASIC, 2);

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> gameService.create(adminPrincipal, "cs2", "Shooter", SubscriptionTier.PREMIUM, 3));
        assertTrue(ex.getMessage().contains("Game with title already exists"));
    }

    @Test
    @DisplayName("getById() should return game or throw appropriate exception")
    void shouldGetByIdOrThrow() {
        Game created = gameService.create(adminPrincipal, "Witcher 3", "RPG", SubscriptionTier.BASIC, 1);

        Game found = gameService.getById(created.getId());
        assertEquals(created.getId(), found.getId());

        assertThrows(ValidationException.class, () -> gameService.getById(null));
        assertThrows(ValidationException.class, () -> gameService.getById(0L));
        assertThrows(ValidationException.class, () -> gameService.getById(-1L));
        assertThrows(ResourceNotFoundException.class, () -> gameService.getById(999L));
    }

    @Test
    @DisplayName("getAll() should filter games by genre, tier and available slots")
    void shouldFilterGamesProperly() {
        Game g1 = gameService.create(adminPrincipal, "CS2", "Shooter", SubscriptionTier.BASIC, 1);
        gameService.create(adminPrincipal, "Apex Legends", "Shooter", SubscriptionTier.BASIC, 2);
        gameService.create(adminPrincipal, "Cyberpunk 2077", "RPG", SubscriptionTier.PREMIUM, 2);

        assertEquals(3, gameService.getAll(null, null, null).size());

        List<Game> shooters = gameService.getAll("Shooter", null, null);
        assertEquals(2, shooters.size());

        List<Game> premiumGames = gameService.getAll(null, SubscriptionTier.PREMIUM, null);
        assertEquals(1, premiumGames.size());
        assertEquals("Cyberpunk 2077", premiumGames.getFirst().getTitle());

        sessionRepository.save(new GamingSession(null, 1L, g1.getId(), Instant.now(), null, 1080, SessionStatus.ACTIVE));

        List<Game> gamesWithSlots = gameService.getAll(null, null, true);
        assertEquals(2, gamesWithSlots.size());
        assertFalse(gamesWithSlots.stream().anyMatch(g -> g.getId().equals(g1.getId())));

        List<Game> gamesWithoutSlots = gameService.getAll(null, null, false);
        assertEquals(1, gamesWithoutSlots.size());
        assertEquals(g1.getId(), gamesWithoutSlots.getFirst().getId());
    }

    @Test
    @DisplayName("update() should update game fields for ADMIN and reject regular USER without mutating data")
    void shouldUpdateGameSuccessfullyAndDenyUser() {
        Game game = gameService.create(adminPrincipal, "CS", "Shooter", SubscriptionTier.BASIC, 2);

        assertThrows(ForbiddenException.class,
                () -> gameService.update(regularUserPrincipal, game.getId(), "Hacked", "Action", SubscriptionTier.BASIC, 99));
        assertEquals("CS", gameService.getById(game.getId()).getTitle());
        assertEquals(2, gameService.getById(game.getId()).getMaxSlots());

        Game updated = gameService.update(adminPrincipal, game.getId(), "Counter-Strike 2", "FPS", SubscriptionTier.BASIC, 4);

        assertEquals("Counter-Strike 2", updated.getTitle());
        assertEquals("FPS", updated.getGenre());
        assertEquals(4, updated.getMaxSlots());
    }

    @Test
    @DisplayName("update() should prevent decreasing maxSlots below active sessions count")
    void shouldPreventDecreasingMaxSlotsBelowActiveSessions() {
        Game game = gameService.create(adminPrincipal, "CS2", "Shooter", SubscriptionTier.BASIC, 3);
        sessionRepository.save(new GamingSession(null, 1L, game.getId(), Instant.now(), null, 1080, SessionStatus.ACTIVE));
        sessionRepository.save(new GamingSession(null, 2L, game.getId(), Instant.now(), null, 1080, SessionStatus.PAUSED));

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> gameService.update(adminPrincipal, game.getId(), "CS2", "Shooter", SubscriptionTier.BASIC, 1));
        assertTrue(ex.getMessage().contains("Cannot decrease max slots below current active sessions count"));

        assertDoesNotThrow(() -> gameService.update(adminPrincipal, game.getId(), "CS2", "Shooter", SubscriptionTier.BASIC, 2));
    }

    @Test
    @DisplayName("update() should prevent changing requiredTier when active or paused sessions exist")
    void shouldPreventChangingRequiredTierWhenActiveSessionsExist() {
        Game game = gameService.create(adminPrincipal, "Dota 2", "MOBA", SubscriptionTier.BASIC, 5);
        sessionRepository.save(new GamingSession(null, 1L, game.getId(), Instant.now(), null, 1080, SessionStatus.ACTIVE));

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> gameService.update(adminPrincipal, game.getId(), "Dota 2", "MOBA", SubscriptionTier.PREMIUM, 5));
        assertTrue(ex.getMessage().contains("Cannot change required tier of game that has active or paused sessions"));
    }

    @Test
    @DisplayName("delete() should enforce ADMIN role and prevent deletion with active sessions")
    void shouldDeleteGameOrThrowForbiddenOrConflict() {
        Game game = gameService.create(adminPrincipal, "Portal", "Puzzle", SubscriptionTier.BASIC, 1);
        Long id = game.getId();

        assertThrows(ForbiddenException.class, () -> gameService.delete(regularUserPrincipal, id));
        assertTrue(gameRepository.existsById(id));

        gameService.delete(adminPrincipal, id);
        assertThrows(ResourceNotFoundException.class, () -> gameService.getById(id));

        Game activeGame = gameService.create(adminPrincipal, "Portal 2", "Puzzle", SubscriptionTier.BASIC, 1);
        sessionRepository.save(new GamingSession(null, 1L, activeGame.getId(), Instant.now(), null, 1080, SessionStatus.ACTIVE));

        assertThrows(BusinessRuleException.class, () -> gameService.delete(adminPrincipal, activeGame.getId()));
    }

    @Test
    @DisplayName("scheduleMaintenance() should require ADMIN, update slots and terminate active sessions")
    void shouldExecuteMaintenanceAndTerminateActiveSessionsSuccessfully() {
        Game game = gameService.create(adminPrincipal, "Witcher 3", "RPG", SubscriptionTier.BASIC, 5);
        GamingSession s1 = sessionRepository.save(new GamingSession(null, 1L, game.getId(), Instant.now(), null, 1080, SessionStatus.ACTIVE));
        GamingSession s2 = sessionRepository.save(new GamingSession(null, 2L, game.getId(), Instant.now(), null, 1080, SessionStatus.PAUSED));

        Game otherGame = gameService.create(adminPrincipal, "Doom", "Shooter", SubscriptionTier.BASIC, 3);
        GamingSession otherSession = sessionRepository.save(new GamingSession(null, 3L, otherGame.getId(), Instant.now(), null, 1080, SessionStatus.ACTIVE));

        // Regular user cannot trigger maintenance; game and sessions stay untouched
        assertThrows(ForbiddenException.class,
                () -> gameService.scheduleMaintenance(regularUserPrincipal, game.getId(), 0, "Unauthorized maintenance"));
        assertEquals(5, gameService.getById(game.getId()).getMaxSlots());
        assertEquals(SessionStatus.ACTIVE, sessionRepository.findById(s1.getId()).orElseThrow().getStatus());

        Game updatedGame = gameService.scheduleMaintenance(adminPrincipal, game.getId(), 0, "GPU cluster upgrade");

        assertEquals(0, updatedGame.getMaxSlots());
        assertEquals(0, gameService.getById(game.getId()).getMaxSlots());

        GamingSession reloadedS1 = sessionRepository.findById(s1.getId()).orElseThrow();
        assertEquals(SessionStatus.COMPLETED, reloadedS1.getStatus());
        assertNotNull(reloadedS1.getEndedAt());
        assertEquals("Terminated due to maintenance: GPU cluster upgrade", reloadedS1.getNotes());

        GamingSession reloadedS2 = sessionRepository.findById(s2.getId()).orElseThrow();
        assertEquals(SessionStatus.COMPLETED, reloadedS2.getStatus());
        assertNotNull(reloadedS2.getEndedAt());
        assertEquals("Terminated due to maintenance: GPU cluster upgrade", reloadedS2.getNotes());

        GamingSession reloadedOther = sessionRepository.findById(otherSession.getId()).orElseThrow();
        assertEquals(SessionStatus.ACTIVE, reloadedOther.getStatus());
        assertNull(reloadedOther.getNotes());
    }

    @Test
    @DisplayName("scheduleMaintenance() should throw BusinessRuleException when newMaxSlots is not less than current maxSlots")
    void shouldThrowExceptionWhenNewMaxSlotsNotLessThanCurrentSlots() {
        Game game = gameService.create(adminPrincipal, "Cyberpunk", "RPG", SubscriptionTier.PREMIUM, 3);
        sessionRepository.save(new GamingSession(null, 1L, game.getId(), Instant.now(), null, 2160, SessionStatus.ACTIVE));

        assertThrows(BusinessRuleException.class,
                () -> gameService.scheduleMaintenance(adminPrincipal, game.getId(), 3, "Maintenance slots same"));
        assertThrows(BusinessRuleException.class,
                () -> gameService.scheduleMaintenance(adminPrincipal, game.getId(), 5, "Maintenance slots greater"));
    }

    @Test
    @DisplayName("scheduleMaintenance() should validate input parameters")
    void shouldValidateMaintenanceInputParameters() {
        Game game = gameService.create(adminPrincipal, "Elden Ring", "RPG", SubscriptionTier.PREMIUM, 4);

        assertThrows(ValidationException.class, () -> gameService.scheduleMaintenance(adminPrincipal, game.getId(), -1, "Reason"));
        assertThrows(ValidationException.class, () -> gameService.scheduleMaintenance(adminPrincipal, game.getId(), 0, ""));
        assertThrows(ValidationException.class, () -> gameService.scheduleMaintenance(adminPrincipal, game.getId(), 0, null));
        assertThrows(ResourceNotFoundException.class, () -> gameService.scheduleMaintenance(adminPrincipal, 999L, 0, "Reason"));
    }
}
