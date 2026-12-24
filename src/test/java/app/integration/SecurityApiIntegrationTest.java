package app.integration;

import app.model.Game;
import app.model.GamingSession;
import app.model.Role;
import app.model.SessionStatus;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.UserRepository;
import app.security.AdminBootstrapInitializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("API Security & Access Control Integration Tests (PostgreSQL 18)")
class SecurityApiIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private GamingSessionRepository sessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User admin;
    private User alice;
    private User bob;
    private Game basicGame;
    private Game premiumGame;

    @BeforeEach
    void setUp() {
        sessionRepository.deleteAll();
        gameRepository.deleteAll();
        userRepository.deleteAll();

        admin = userRepository.save(new User(
                null, "System Admin", "admin@cloudgaming.local",
                SubscriptionTier.PREMIUM, passwordEncoder.encode("Admin123!"), Role.ADMIN
        ));
        alice = userRepository.save(new User(
                null, "Alice", "alice@example.com",
                SubscriptionTier.BASIC, passwordEncoder.encode("Alice123!"), Role.USER
        ));
        bob = userRepository.save(new User(
                null, "Bob", "bob@example.com",
                SubscriptionTier.PREMIUM, passwordEncoder.encode("Bob123!"), Role.USER
        ));

        basicGame = gameRepository.save(new Game(null, "CS2", "Shooter", SubscriptionTier.BASIC, 5));
        premiumGame = gameRepository.save(new Game(null, "Cyberpunk 2077", "RPG", SubscriptionTier.PREMIUM, 2));
    }

    @Test
    @DisplayName("Unauthenticated requests are rejected with 401 JSON except public /ping and /auth/register")
    void shouldEnforceAuthenticationAndReturnJson401() throws Exception {
        mockMvc.perform(get("/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("pong"));

        mockMvc.perform(get("/games"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("Unauthorized"));

        mockMvc.perform(get("/sessions"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/users"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/admin/stats"))
                .andExpect(status().isUnauthorized());

        // Wrong password -> 401
        mockMvc.perform(get("/auth/me").with(httpBasic("alice@example.com", "WrongPassword")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    @DisplayName("Registration creates BASIC USER, rejects duplicates, hides passwordHash and supports password change")
    void shouldRegisterAuthenticateAndChangePassword() throws Exception {
        MvcResult regResult = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Charlie\",\"email\":\"Charlie@Example.COM\",\"password\":\"Secret123!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Charlie"))
                .andExpect(jsonPath("$.email").value("charlie@example.com"))
                .andExpect(jsonPath("$.subscriptionTier").value("BASIC"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn();

        JsonNode created = objectMapper.readTree(regResult.getResponse().getContentAsString());
        assertTrue(created.get("id").asLong() > 0);

        // Duplicate email (different case) -> 409 Conflict
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Charlie 2\",\"email\":\"charlie@example.com\",\"password\":\"Other123!\"}"))
                .andExpect(status().isConflict());

        // Login via HTTP Basic works
        mockMvc.perform(get("/auth/me").with(httpBasic("charlie@example.com", "Secret123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("charlie@example.com"))
                .andExpect(jsonPath("$.role").value("USER"));

        // Change password
        mockMvc.perform(put("/auth/password")
                        .with(httpBasic("charlie@example.com", "Secret123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Secret123!\",\"newPassword\":\"NewSecret456!\"}"))
                .andExpect(status().isNoContent());

        // Old password rejected, new password accepted
        mockMvc.perform(get("/auth/me").with(httpBasic("charlie@example.com", "Secret123!")))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/auth/me").with(httpBasic("charlie@example.com", "NewSecret456!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("charlie@example.com"));
    }

    @Test
    @DisplayName("Regular users can only access and manage their own sessions and profile; 403 leaves DB unchanged")
    void shouldIsolateUserResourcesAndLeaveDataUnchangedOnForbidden() throws Exception {
        // Alice starts her own session (omitting userId -> defaults to Alice)
        MvcResult aliceSessionRes = mockMvc.perform(post("/sessions")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gameId\":" + basicGame.getId() + ",\"resolution\":1080}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(alice.getId()))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andReturn();
        long aliceSessionId = objectMapper.readTree(aliceSessionRes.getResponse().getContentAsString()).get("id").asLong();

        // Bob starts his own session
        MvcResult bobSessionRes = mockMvc.perform(post("/sessions")
                        .with(httpBasic("bob@example.com", "Bob123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gameId\":" + premiumGame.getId() + ",\"resolution\":2160}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(bob.getId()))
                .andReturn();
        long bobSessionId = objectMapper.readTree(bobSessionRes.getResponse().getContentAsString()).get("id").asLong();

        // Alice sees only her own sessions in GET /sessions and GET /sessions/detailed
        mockMvc.perform(get("/sessions").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(aliceSessionId));

        mockMvc.perform(get("/sessions/detailed").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(aliceSessionId));

        // Alice tries to start a session for Bob -> 403, Bob still has only 1 session
        mockMvc.perform(post("/sessions")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + bob.getId() + ",\"gameId\":" + basicGame.getId() + ",\"resolution\":1080}"))
                .andExpect(status().isForbidden());
        assertEquals(1, sessionRepository.findByUserId(bob.getId()).size());

        // Alice tries to read/filter/modify/pause/terminate/delete Bob's session -> all 403
        mockMvc.perform(get("/sessions?userId=" + bob.getId()).with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/sessions/" + bobSessionId).with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/sessions/" + bobSessionId)
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":720,\"notes\":\"Hacked\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/sessions/" + bobSessionId + "/pause").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/sessions/" + bobSessionId + "/terminate").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/sessions/" + bobSessionId).with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());

        // Verify Bob's session remained completely unchanged in DB
        GamingSession bobSessionAfter = sessionRepository.findById(bobSessionId).orElseThrow();
        assertEquals(SessionStatus.ACTIVE, bobSessionAfter.getStatus());
        assertEquals(2160, bobSessionAfter.getResolution());
        assertNull(bobSessionAfter.getNotes());

        // Alice tries to read/edit/delete Bob's user profile -> 403 and Bob unchanged
        mockMvc.perform(get("/users/" + bob.getId()).with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/users/" + bob.getId())
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hacked Bob\",\"email\":\"hacked@example.com\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/users/" + bob.getId()).with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
        User bobAfter = userRepository.findById(bob.getId()).orElseThrow();
        assertEquals("Bob", bobAfter.getName());
        assertEquals("bob@example.com", bobAfter.getEmail());

        // Alice tries to self-upgrade subscriptionTier -> 403 and tier remains BASIC
        mockMvc.perform(put("/users/" + alice.getId())
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Alice\",\"email\":\"alice@example.com\",\"subscriptionTier\":\"PREMIUM\"}"))
                .andExpect(status().isForbidden());
        assertEquals(SubscriptionTier.BASIC, userRepository.findById(alice.getId()).orElseThrow().getSubscriptionTier());

        // Alice updates her own profile name -> 200 OK
        mockMvc.perform(put("/users/" + alice.getId())
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Alice Updated\",\"email\":\"alice@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Alice Updated"))
                .andExpect(jsonPath("$.subscriptionTier").value("BASIC"));
    }

    @Test
    @DisplayName("Admin operations are forbidden for regular USER (DB unchanged) and allowed for ADMIN")
    void shouldEnforceAdminRoleBoundaries() throws Exception {
        GamingSession aliceSession = sessionRepository.save(
                new GamingSession(null, alice, basicGame, Instant.now(), null, 1080, SessionStatus.ACTIVE)
        );

        // Regular USER can read game catalog
        mockMvc.perform(get("/games").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        // Regular USER denied on all ADMIN endpoints
        mockMvc.perform(post("/games")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Dota 2\",\"genre\":\"MOBA\",\"requiredTier\":\"BASIC\",\"maxSlots\":5}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/games/" + basicGame.getId())
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"CS2 Hacked\",\"genre\":\"FPS\",\"requiredTier\":\"BASIC\",\"maxSlots\":10}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/games/" + basicGame.getId() + "/maintenance")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newMaxSlots\":0,\"reason\":\"Fake maintenance\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/games/" + premiumGame.getId()).with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/users").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/users/" + alice.getId() + "/role")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/users/" + alice.getId() + "/subscription")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subscriptionTier\":\"PREMIUM\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/stats").with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());

        // Verify DB remained 100% untouched after all denied attempts
        assertEquals(2, gameRepository.count());
        assertEquals(5, gameRepository.findById(basicGame.getId()).orElseThrow().getMaxSlots());
        assertEquals(SessionStatus.ACTIVE, sessionRepository.findById(aliceSession.getId()).orElseThrow().getStatus());
        assertEquals(Role.USER, userRepository.findById(alice.getId()).orElseThrow().getRole());
        assertEquals(SubscriptionTier.BASIC, userRepository.findById(alice.getId()).orElseThrow().getSubscriptionTier());

        // ADMIN can view all users, stats, all sessions, run maintenance, change roles and manage games
        mockMvc.perform(get("/users").with(httpBasic("admin@cloudgaming.local", "Admin123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));

        mockMvc.perform(get("/admin/stats").with(httpBasic("admin@cloudgaming.local", "Admin123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").value(3))
                .andExpect(jsonPath("$.adminUsers").value(1))
                .andExpect(jsonPath("$.regularUsers").value(2))
                .andExpect(jsonPath("$.totalGames").value(2))
                .andExpect(jsonPath("$.activeSessions").value(1));

        mockMvc.perform(post("/games/" + basicGame.getId() + "/maintenance")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newMaxSlots\":0,\"reason\":\"Server patch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxSlots").value(0));

        assertEquals(SessionStatus.COMPLETED, sessionRepository.findById(aliceSession.getId()).orElseThrow().getStatus());

        // Admin can upgrade Alice's tier once her session is completed
        mockMvc.perform(patch("/users/" + alice.getId() + "/subscription")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subscriptionTier\":\"PREMIUM\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionTier").value("PREMIUM"));

        // Last admin cannot demote themselves -> 409 Conflict
        mockMvc.perform(patch("/users/" + admin.getId() + "/role")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"USER\"}"))
                .andExpect(status().isConflict());
        assertEquals(Role.ADMIN, userRepository.findById(admin.getId()).orElseThrow().getRole());

        // Admin promotes Bob -> 200 OK
        mockMvc.perform(patch("/users/" + bob.getId() + "/role")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // Admin creates and deletes a game
        MvcResult newGameRes = mockMvc.perform(post("/games")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Dota 2\",\"genre\":\"MOBA\",\"requiredTier\":\"BASIC\",\"maxSlots\":10}"))
                .andExpect(status().isCreated())
                .andReturn();
        long newGameId = objectMapper.readTree(newGameRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(delete("/games/" + newGameId).with(httpBasic("admin@cloudgaming.local", "Admin123!")))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Migrated legacy user has login disabled until admin provisions an individual password")
    void shouldLockLegacyUserUntilAdminProvisionsIndividualPassword() throws Exception {
        // Legacy user migrated by V3 has passwordHash = null and role = USER (no shared password)
        User legacyUser = userRepository.save(new User(
                null,
                "Legacy Player",
                "legacy@example.com",
                SubscriptionTier.BASIC,
                null,
                Role.USER
        ));
        GamingSession legacySession = sessionRepository.save(
                new GamingSession(null, legacyUser, basicGame, Instant.now(), null, 1080, SessionStatus.ACTIVE, "Pre-migration session")
        );

        // Login attempts before password provisioning are rejected with 401
        mockMvc.perform(get("/sessions").with(httpBasic("legacy@example.com", "ChangeMe123!")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/sessions").with(httpBasic("legacy@example.com", "")))
                .andExpect(status().isUnauthorized());

        // Regular user Alice cannot provision/reset legacy user's password -> 403
        mockMvc.perform(put("/users/" + legacyUser.getId() + "/password")
                        .with(httpBasic("alice@example.com", "Alice123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"HackedPass123!\"}"))
                .andExpect(status().isForbidden());
        assertNull(userRepository.findById(legacyUser.getId()).orElseThrow().getPasswordHash());

        // Admin provisions an individual password for the migrated user -> 204 No Content
        mockMvc.perform(put("/users/" + legacyUser.getId() + "/password")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"IndividualSecret99!\"}"))
                .andExpect(status().isNoContent());

        // Legacy user logs in with their individual password and accesses their historical session
        mockMvc.perform(get("/sessions").with(httpBasic("legacy@example.com", "IndividualSecret99!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(legacySession.getId()))
                .andExpect(jsonPath("$[0].notes").value("Pre-migration session"));

        // Legacy user can terminate their own historical session
        mockMvc.perform(post("/sessions/" + legacySession.getId() + "/terminate")
                        .with(httpBasic("legacy@example.com", "IndividualSecret99!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Another user (Alice) cannot access legacy user's session
        mockMvc.perform(get("/sessions/" + legacySession.getId())
                        .with(httpBasic("alice@example.com", "Alice123!")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("API rejects HTTP Basic-incompatible emails (colon/spaces) and overly long fields with 400 Bad Request")
    void shouldReturn400ForInvalidLoginFormatAndOversizedFields() throws Exception {
        // Colon in email would break HTTP Basic -> must be rejected with 400
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Bad User\",\"email\":\"bad:user@example.com\",\"password\":\"Secret123!\"}"))
                .andExpect(status().isBadRequest());

        // Name > 255 chars -> 400 (never 500)
        String longName = "A".repeat(256);
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + longName + "\",\"email\":\"longname@example.com\",\"password\":\"Secret123!\"}"))
                .andExpect(status().isBadRequest());

        // Password > 72 chars -> 400
        String longPassword = "P".repeat(73);
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valid\",\"email\":\"longpass@example.com\",\"password\":\"" + longPassword + "\"}"))
                .andExpect(status().isBadRequest());

        // Game title > 255 chars & genre > 100 chars -> 400 (never 500)
        mockMvc.perform(post("/games")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + "T".repeat(256) + "\",\"genre\":\"RPG\",\"requiredTier\":\"BASIC\",\"maxSlots\":3}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/games")
                        .with(httpBasic("admin@cloudgaming.local", "Admin123!"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Valid Game\",\"genre\":\"" + "G".repeat(101) + "\",\"requiredTier\":\"BASIC\",\"maxSlots\":3}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("AdminBootstrapInitializer requires explicit password, promotes existing user if email matches, and stays idempotent")
    void shouldBootstrapAdminSafelyWithoutGeneratingOrLoggingPasswords() {
        sessionRepository.deleteAll();
        gameRepository.deleteAll();
        userRepository.deleteAll();

        // 1. Missing password when no ADMIN exists -> fails fast
        AdminBootstrapInitializer missingPasswordBootstrap = new AdminBootstrapInitializer(
                userRepository, passwordEncoder, true, "Bootstrap Admin", "boot@cloudgaming.local", ""
        );
        assertThrows(IllegalStateException.class, () -> missingPasswordBootstrap.run(null));
        assertEquals(0, userRepository.countByRole(Role.ADMIN));

        // 2. If configured admin email already belongs to a regular USER, promote that user to ADMIN
        User existingRegular = userRepository.save(new User(
                null, "Existing User", "boot@cloudgaming.local", SubscriptionTier.BASIC, null, Role.USER
        ));
        AdminBootstrapInitializer promoteBootstrap = new AdminBootstrapInitializer(
                userRepository, passwordEncoder, true, "Bootstrap Admin", "boot@cloudgaming.local", "InitialAdminPass123!"
        );
        transactionTemplate.executeWithoutResult(status -> promoteBootstrap.run(null));

        User promoted = userRepository.findById(existingRegular.getId()).orElseThrow();
        assertEquals(Role.ADMIN, promoted.getRole());
        assertTrue(passwordEncoder.matches("InitialAdminPass123!", promoted.getPasswordHash()));
        assertEquals(1, userRepository.countByRole(Role.ADMIN));

        // 3. Subsequent startups when an ADMIN already exists succeed even without APP_ADMIN_PASSWORD
        AdminBootstrapInitializer subsequentRestart = new AdminBootstrapInitializer(
                userRepository, passwordEncoder, true, "Another Admin", "another@cloudgaming.local", ""
        );
        assertDoesNotThrow(() -> subsequentRestart.run(null));
        assertTrue(userRepository.findByEmailIgnoreCase("another@cloudgaming.local").isEmpty());
        assertEquals(1, userRepository.countByRole(Role.ADMIN));

        // 4. Fresh database with no users creates new ADMIN account
        userRepository.deleteAll();
        AdminBootstrapInitializer freshBootstrap = new AdminBootstrapInitializer(
                userRepository, passwordEncoder, true, "Fresh Admin", "fresh@cloudgaming.local", "FreshAdminPass123!"
        );
        freshBootstrap.run(null);
        User freshAdmin = userRepository.findByEmailIgnoreCase("fresh@cloudgaming.local").orElseThrow();
        assertEquals(Role.ADMIN, freshAdmin.getRole());
        assertTrue(passwordEncoder.matches("FreshAdminPass123!", freshAdmin.getPasswordHash()));
    }
}
