package app.service;

import app.exception.ForbiddenException;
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

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit tests for AdminStatsService (without Spring Context)")
class AdminStatsServiceTest {

    private UserRepository userRepository;
    private GameRepository gameRepository;
    private GamingSessionRepository sessionRepository;
    private AdminStatsService adminStatsService;

    private UserPrincipal adminPrincipal;
    private UserPrincipal userPrincipal;

    @BeforeEach
    void setUp() {
        userRepository = InMemoryUserRepository.create();
        sessionRepository = InMemoryGamingSessionRepository.create();
        gameRepository = InMemoryGameRepository.create(sessionRepository);
        adminStatsService = new AdminStatsService(userRepository, gameRepository, sessionRepository);

        User admin = userRepository.save(new User(null, "Admin", "admin@test.com", SubscriptionTier.PREMIUM, "hash", Role.ADMIN));
        User user1 = userRepository.save(new User(null, "Alice", "alice@test.com", SubscriptionTier.BASIC, "hash", Role.USER));
        User user2 = userRepository.save(new User(null, "Bob", "bob@test.com", SubscriptionTier.PREMIUM, "hash", Role.USER));

        adminPrincipal = UserPrincipal.from(admin);
        userPrincipal = UserPrincipal.from(user1);

        Game g1 = gameRepository.save(new Game(null, "CS2", "Shooter", SubscriptionTier.BASIC, 5));
        Game g2 = gameRepository.save(new Game(null, "Cyberpunk", "RPG", SubscriptionTier.PREMIUM, 2));

        sessionRepository.save(new GamingSession(null, user1, g1, Instant.now(), null, 1080, SessionStatus.ACTIVE));
        sessionRepository.save(new GamingSession(null, user2, g2, Instant.now(), null, 2160, SessionStatus.PAUSED));
        sessionRepository.save(new GamingSession(null, user1, g1, Instant.now(), Instant.now(), 1080, SessionStatus.COMPLETED));
    }

    @Test
    @DisplayName("getPlatformStats() should return accurate counts for ADMIN")
    void shouldReturnPlatformStatsForAdmin() {
        AdminStatsService.PlatformStats stats = adminStatsService.getPlatformStats(adminPrincipal);

        assertEquals(3, stats.totalUsers());
        assertEquals(1, stats.adminUsers());
        assertEquals(2, stats.regularUsers());
        assertEquals(2, stats.totalGames());
        assertEquals(1, stats.activeSessions());
        assertEquals(1, stats.pausedSessions());
        assertEquals(1, stats.completedSessions());
    }

    @Test
    @DisplayName("getPlatformStats() should deny access to regular USER or unauthenticated actor")
    void shouldDenyPlatformStatsForNonAdmin() {
        assertThrows(ForbiddenException.class, () -> adminStatsService.getPlatformStats(userPrincipal));
        assertThrows(ForbiddenException.class, () -> adminStatsService.getPlatformStats(null));
    }
}
