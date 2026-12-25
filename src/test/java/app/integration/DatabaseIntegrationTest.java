package app.integration;

import app.exception.BusinessRuleException;
import app.model.Game;
import app.model.GamingSession;
import app.model.Role;
import app.model.SessionStatus;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import app.service.GameService;
import app.service.GamingSessionService;
import app.service.UserService;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@DisplayName("PostgreSQL 18 Database Integration Tests - Persistence, Relationships, Rollback, N+1 & Legacy Migration")
class DatabaseIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private UserService userService;

    @Autowired
    private GameService gameService;

    @Autowired
    private GamingSessionService sessionService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GameRepository gameRepository;

    @SpyBean
    private GamingSessionRepository sessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private EntityManager entityManager;

    private Statistics stats;
    private UserPrincipal adminPrincipal;

    @BeforeEach
    void cleanUp() {
        Mockito.reset(sessionRepository);
        sessionRepository.deleteAll();
        gameRepository.deleteAll();
        userRepository.deleteAll();

        User admin = userRepository.save(new User(
                null,
                "Test Admin",
                "admin@test.local",
                SubscriptionTier.PREMIUM,
                passwordEncoder.encode("Admin123!"),
                Role.ADMIN
        ));
        adminPrincipal = UserPrincipal.from(admin);
        stats = entityManager.unwrap(Session.class).getSessionFactory().getStatistics();
    }

    @Test
    @DisplayName("Requirements 1 & 2: Persist related User, Game and GamingSession with foreign key integrity")
    void shouldPersistRelatedEntitiesWithReferentialIntegrity() {
        User user = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        assertNotNull(user.getId());

        Game game = gameService.create(adminPrincipal, "Cyberpunk 2077", "RPG", SubscriptionTier.PREMIUM, 10);
        assertNotNull(game.getId());

        UserPrincipal alicePrincipal = UserPrincipal.from(user);
        GamingSession session = sessionService.start(alicePrincipal, null, game.getId(), 2160);
        assertNotNull(session.getId());

        GamingSession reloaded = sessionService.getById(alicePrincipal, session.getId());
        assertEquals(SessionStatus.ACTIVE, reloaded.getStatus());
        assertEquals(2160, reloaded.getResolution());
        assertNotNull(reloaded.getUser());
        assertEquals(user.getId(), reloaded.getUser().getId());
        assertEquals("Alice", reloaded.getUser().getName());
        assertNotNull(reloaded.getGame());
        assertEquals(game.getId(), reloaded.getGame().getId());
        assertEquals("Cyberpunk 2077", reloaded.getGame().getTitle());
    }

    @Test
    @DisplayName("Requirement 2: Referential integrity prevents dangling links on deletion")
    void shouldProtectReferentialIntegrityOnDeletion() {
        User user = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        Game game = gameService.create(adminPrincipal, "CS2", "Shooter", SubscriptionTier.BASIC, 5);
        UserPrincipal bobPrincipal = UserPrincipal.from(user);
        GamingSession session = sessionService.start(bobPrincipal, null, game.getId(), 1080);

        assertThrows(BusinessRuleException.class, () -> userService.delete(adminPrincipal, user.getId()));
        assertThrows(BusinessRuleException.class, () -> gameService.delete(adminPrincipal, game.getId()));

        sessionService.terminate(bobPrincipal, session.getId());

        userService.delete(adminPrincipal, user.getId());
        assertFalse(userRepository.existsById(user.getId()));
        assertTrue(sessionRepository.findByUserId(user.getId()).isEmpty());
    }

    @Test
    @DisplayName("Requirement 3: Atomic operation modifying multiple related resources with full rollback on failure")
    void shouldRollbackAllChangesWhenErrorOccursInTransaction() {
        User user1 = userService.create(adminPrincipal, "Player1", "p1@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        User user2 = userService.create(adminPrincipal, "Player2", "p2@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        Game game = gameService.create(adminPrincipal, "Witcher 3", "RPG", SubscriptionTier.BASIC, 5);

        GamingSession s1 = sessionService.start(UserPrincipal.from(user1), null, game.getId(), 1080);
        GamingSession s2 = sessionService.start(UserPrincipal.from(user2), null, game.getId(), 1080);
        sessionService.pause(UserPrincipal.from(user2), s2.getId());

        doThrow(new DataIntegrityViolationException("Simulated DB constraint failure during session termination"))
                .when(sessionRepository).save(argThat(s -> s != null && s.getStatus() == SessionStatus.COMPLETED));

        assertThrows(DataIntegrityViolationException.class, () ->
                gameService.scheduleMaintenance(adminPrincipal, game.getId(), 0, "Emergency patch"));

        Mockito.reset(sessionRepository);

        Game gameAfterRollback = gameRepository.findById(game.getId()).orElseThrow();
        assertEquals(5, gameAfterRollback.getMaxSlots(), "Game slots must remain 5 after rollback");

        GamingSession s1AfterRollback = sessionRepository.findById(s1.getId()).orElseThrow();
        assertEquals(SessionStatus.ACTIVE, s1AfterRollback.getStatus(), "Session s1 status must remain ACTIVE after rollback");
        assertNull(s1AfterRollback.getEndedAt(), "Session s1 endedAt must remain null after rollback");
        assertNull(s1AfterRollback.getNotes(), "Session s1 notes must remain null after rollback");

        GamingSession s2AfterRollback = sessionRepository.findById(s2.getId()).orElseThrow();
        assertEquals(SessionStatus.PAUSED, s2AfterRollback.getStatus(), "Session s2 status must remain PAUSED after rollback");
        assertNull(s2AfterRollback.getEndedAt(), "Session s2 endedAt must remain null after rollback");
        assertNull(s2AfterRollback.getNotes(), "Session s2 notes must remain null after rollback");
    }

    @Test
    @DisplayName("Requirement 5: Fetch list of resources with related objects without N+1 problem (verified with query count)")
    void shouldFetchDetailedListWithoutNPlusOneProblem() {
        Game game = gameRepository.save(new Game(null, "Massive MMO", "MMO", SubscriptionTier.PREMIUM, 100));
        List<GamingSession> created = new ArrayList<>();
        User firstGamer = null;

        for (int i = 1; i <= 35; i++) {
            User user = userRepository.save(new User(
                    null, "Gamer-" + i, "gamer" + i + "@test.com", SubscriptionTier.PREMIUM, "hash", Role.USER
            ));
            if (firstGamer == null) {
                firstGamer = user;
            }
            GamingSession session = new GamingSession(null, user, game, Instant.now(), null, 1080, SessionStatus.ACTIVE, "Session-" + i);
            created.add(sessionRepository.save(session));
        }

        assertEquals(35, created.size());

        // 1. Admin /sessions/detailed with JOIN FETCH executes exactly 1 SQL query
        stats.clear();
        List<GamingSession> detailedList = sessionService.getAllDetailed(adminPrincipal);
        assertEquals(35, detailedList.size());
        assertEquals(1, stats.getPrepareStatementCount(), "getAllDetailed(admin) must execute exactly 1 query with JOIN FETCH");
        for (GamingSession s : detailedList) {
            assertNotNull(s.getUser().getName());
            assertEquals("Massive MMO", s.getGame().getTitle());
        }

        // 2. Regular user /sessions/detailed with JOIN FETCH executes exactly 1 SQL query and isolates own sessions
        UserPrincipal gamerPrincipal = UserPrincipal.from(firstGamer);
        stats.clear();
        List<GamingSession> userDetailedList = sessionService.getAllDetailed(gamerPrincipal);
        assertEquals(1, userDetailedList.size());
        assertEquals(1, stats.getPrepareStatementCount(), "getAllDetailed(user) must execute exactly 1 query with JOIN FETCH");
        assertEquals(firstGamer.getId(), userDetailedList.getFirst().getUser().getId());

        // 3. Standard GET /sessions (getAll) executes exactly 1 SQL query
        stats.clear();
        List<GamingSession> standardList = sessionService.getAll(adminPrincipal, null, null, null);
        assertEquals(35, standardList.size());
        assertEquals(1, stats.getPrepareStatementCount(), "getAll() must execute exactly 1 query with JOIN FETCH");

        // 4. GET /games?hasSlots=true executes exactly 1 SQL query
        stats.clear();
        List<Game> gamesWithSlots = gameService.getAll(null, null, true);
        assertEquals(1, gamesWithSlots.size());
        assertEquals(1, stats.getPrepareStatementCount(), "gameService.getAll with hasSlots must execute exactly 1 SQL query");
    }

    @Test
    @DisplayName("Assignment 4 Requirement 6: PostgreSQL 18 Flyway V3 preserves legacy data, resolves case-colliding emails and sets no shared password")
    void shouldPreserveLegacyDataAndResolveCaseCollidingEmailsOnPostgresMigration() throws Exception {
        String schema = "legacy_migration_test";

        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            st.execute("CREATE SCHEMA " + schema);
        }

        try {
            // 1. Apply Lab 3 schema (V1 + V2) on PostgreSQL 18
            Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .defaultSchema(schema)
                    .locations("classpath:db/migration")
                    .target("2")
                    .load()
                    .migrate();

            // 2. Insert legacy V1/V2 data including case-colliding emails ('Alice@example.com' and 'alice@example.com')
            try (Connection conn = dataSource.getConnection();
                 Statement st = conn.createStatement()) {
                st.execute("INSERT INTO " + schema + ".users (name, email, subscription_tier) VALUES ('Alice Upper', 'Alice@example.com', 'BASIC')");
                st.execute("INSERT INTO " + schema + ".users (name, email, subscription_tier) VALUES ('Alice Lower', 'alice@example.com', 'PREMIUM')");
                st.execute("INSERT INTO " + schema + ".users (name, email, subscription_tier) VALUES ('Alice Legacy Preexisting', 'alice+legacy2@example.com', 'BASIC')");
                st.execute("INSERT INTO " + schema + ".users (name, email, subscription_tier) VALUES ('Bob Mixed', '  Bob@Example.COM ', 'BASIC')");
                st.execute("INSERT INTO " + schema + ".games (title, genre, required_tier, max_slots) VALUES ('CS2', 'Shooter', 'BASIC', 5)");
                st.execute("INSERT INTO " + schema + ".gaming_sessions (user_id, game_id, started_at, resolution, status, notes) " +
                        "VALUES (1, 1, CURRENT_TIMESTAMP, 1080, 'ACTIVE', 'Session of Alice Upper')");
                st.execute("INSERT INTO " + schema + ".gaming_sessions (user_id, game_id, started_at, resolution, status, notes) " +
                        "VALUES (2, 1, CURRENT_TIMESTAMP, 2160, 'PAUSED', 'Session of Alice Lower')");
            }

            // 3. Apply V3 on top of legacy data
            Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .defaultSchema(schema)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();

            // 4. Verify all users & sessions preserved, case collision resolved, and password_hash is NULL (no shared password)
            try (Connection conn = dataSource.getConnection();
                 Statement st = conn.createStatement()) {
                try (ResultSet rs = st.executeQuery("SELECT id, name, email, role, password_hash FROM " + schema + ".users ORDER BY id")) {
                    assertTrue(rs.next());
                    assertEquals("Alice Upper", rs.getString("name"));
                    assertEquals("alice@example.com", rs.getString("email"));
                    assertEquals("USER", rs.getString("role"));
                    assertNull(rs.getString("password_hash"), "Legacy user must not receive a shared password");

                    assertTrue(rs.next());
                    assertEquals("Alice Lower", rs.getString("name"));
                    assertEquals("alice+legacy2_1@example.com", rs.getString("email"));
                    assertEquals("USER", rs.getString("role"));
                    assertNull(rs.getString("password_hash"), "Legacy user must not receive a shared password");

                    assertTrue(rs.next());
                    assertEquals("Alice Legacy Preexisting", rs.getString("name"));
                    assertEquals("alice+legacy2@example.com", rs.getString("email"));
                    assertEquals("USER", rs.getString("role"));
                    assertNull(rs.getString("password_hash"));

                    assertTrue(rs.next());
                    assertEquals("Bob Mixed", rs.getString("name"));
                    assertEquals("bob@example.com", rs.getString("email"));
                    assertEquals("USER", rs.getString("role"));
                    assertNull(rs.getString("password_hash"));

                    assertFalse(rs.next());
                }

                try (ResultSet rs = st.executeQuery("SELECT user_id, status, notes FROM " + schema + ".gaming_sessions ORDER BY id")) {
                    assertTrue(rs.next());
                    assertEquals(1L, rs.getLong("user_id"));
                    assertEquals("ACTIVE", rs.getString("status"));
                    assertEquals("Session of Alice Upper", rs.getString("notes"));

                    assertTrue(rs.next());
                    assertEquals(2L, rs.getLong("user_id"));
                    assertEquals("PAUSED", rs.getString("status"));
                    assertEquals("Session of Alice Lower", rs.getString("notes"));

                    assertFalse(rs.next());
                }
            }
        } finally {
            try (Connection conn = dataSource.getConnection();
                 Statement st = conn.createStatement()) {
                st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }
}
