package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ResourceNotFoundException;
import app.exception.ValidationException;
import app.model.GamingSession;
import app.model.Role;
import app.model.SessionStatus;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.GamingSessionRepository;
import app.repository.InMemoryGamingSessionRepository;
import app.repository.InMemoryUserRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit tests for UserService (without Spring Context)")
class UserServiceTest {

    private UserRepository userRepository;
    private GamingSessionRepository sessionRepository;
    private UserService userService;
    private UserPrincipal adminPrincipal;

    @BeforeEach
    void setUp() {
        userRepository = InMemoryUserRepository.create();
        sessionRepository = InMemoryGamingSessionRepository.create();
        userService = new UserService(userRepository, sessionRepository, new BCryptPasswordEncoder(4));

        User admin = userRepository.save(new User(null, "System Admin", "admin@test.com", SubscriptionTier.PREMIUM, "hash", Role.ADMIN));
        adminPrincipal = UserPrincipal.from(admin);
    }

    @Test
    @DisplayName("create() should create User when tier is BASIC")
    void shouldCreateStandardUser() {
        User user = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);

        assertNotNull(user.getId());
        assertEquals("Alice", user.getName());
        assertEquals("alice@example.com", user.getEmail());
        assertEquals(SubscriptionTier.BASIC, user.getSubscriptionTier());
        assertEquals(Role.USER, user.getRole());
        assertEquals(1, user.getMaxConcurrentSessions());
        assertEquals(1080, user.getMaxStreamingResolution());
    }

    @Test
    @DisplayName("create() should create User when tier is PREMIUM")
    void shouldCreatePremiumUser() {
        User user = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);

        assertNotNull(user.getId());
        assertEquals("Bob", user.getName());
        assertEquals("bob@example.com", user.getEmail());
        assertEquals(SubscriptionTier.PREMIUM, user.getSubscriptionTier());
        assertEquals(3, user.getMaxConcurrentSessions());
        assertEquals(2160, user.getMaxStreamingResolution());
    }

    @Test
    @DisplayName("create() should throw ValidationException on invalid user data")
    void shouldThrowValidationExceptionOnInvalidUserData() {
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, null, "valid@email.com", "pass123", SubscriptionTier.BASIC, Role.USER));
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, "   ", "valid@email.com", "pass123", SubscriptionTier.BASIC, Role.USER));
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, "Alice", null, "pass123", SubscriptionTier.BASIC, Role.USER));
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, "Alice", "invalid-email-without-at", "pass123", SubscriptionTier.BASIC, Role.USER));
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, "Alice", "valid@email.com", "123", SubscriptionTier.BASIC, Role.USER));
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, "Alice", "valid@email.com", "pass123", null, Role.USER));
        assertThrows(ValidationException.class, () -> userService.create(adminPrincipal, "Alice", "valid@email.com", "pass123", SubscriptionTier.BASIC, null));
    }

    @Test
    @DisplayName("create() should throw BusinessRuleException on duplicate email")
    void shouldThrowBusinessRuleExceptionOnDuplicateEmail() {
        userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> userService.create(adminPrincipal, "Alice Copy", "ALICE@EXAMPLE.COM", "pass123", SubscriptionTier.BASIC, Role.USER));
        assertTrue(ex.getMessage().contains("User with email already exists"));
    }

    @Test
    @DisplayName("getById() should allow self or ADMIN and throw appropriate exceptions")
    void shouldGetByIdOrThrow() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        User bob = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        UserPrincipal alicePrincipal = UserPrincipal.from(alice);

        assertEquals(alice.getId(), userService.getById(alicePrincipal, alice.getId()).getId());
        assertEquals(bob.getId(), userService.getById(adminPrincipal, bob.getId()).getId());
        assertThrows(ForbiddenException.class, () -> userService.getById(alicePrincipal, bob.getId()));

        assertThrows(ValidationException.class, () -> userService.getById(adminPrincipal, null));
        assertThrows(ValidationException.class, () -> userService.getById(adminPrincipal, 0L));
        assertThrows(ValidationException.class, () -> userService.getById(adminPrincipal, -1L));
        assertThrows(ResourceNotFoundException.class, () -> userService.getById(adminPrincipal, 999L));
    }

    @Test
    @DisplayName("getAll() should return filtered users for ADMIN and deny regular USER")
    void shouldGetAllUsersWithTierAndRoleFilter() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        userService.create(adminPrincipal, "Charlie", "charlie@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);

        assertEquals(4, userService.getAll(adminPrincipal, null, null).size());

        List<User> basicUsers = userService.getAll(adminPrincipal, SubscriptionTier.BASIC, null);
        assertEquals(2, basicUsers.size());
        assertTrue(basicUsers.stream().allMatch(u -> u.getSubscriptionTier() == SubscriptionTier.BASIC));

        List<User> premiumRegularUsers = userService.getAll(adminPrincipal, SubscriptionTier.PREMIUM, Role.USER);
        assertEquals(1, premiumRegularUsers.size());
        assertEquals("Bob", premiumRegularUsers.getFirst().getName());

        List<User> admins = userService.getAll(adminPrincipal, null, Role.ADMIN);
        assertEquals(1, admins.size());

        assertThrows(ForbiddenException.class, () -> userService.getAll(UserPrincipal.from(alice), null, null));
    }

    @Test
    @DisplayName("updateProfile() should allow user to update own name/email only and forbid cross-user edits")
    void shouldUpdateOwnProfileAndBlockOtherUser() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        User bob = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        UserPrincipal alicePrincipal = UserPrincipal.from(alice);

        User updated = userService.updateProfile(alicePrincipal, alice.getId(), "Alice Smith", "Alice.Smith@example.com");
        assertEquals("Alice Smith", updated.getName());
        assertEquals("alice.smith@example.com", updated.getEmail());
        assertEquals(SubscriptionTier.BASIC, updated.getSubscriptionTier());
        assertEquals(Role.USER, updated.getRole());

        // Alice cannot edit Bob's profile and Bob remains unchanged
        assertThrows(ForbiddenException.class,
                () -> userService.updateProfile(alicePrincipal, bob.getId(), "Hacked", "hacked@example.com"));
        User bobAfter = userRepository.findById(bob.getId()).orElseThrow();
        assertEquals("Bob", bobAfter.getName());
        assertEquals("bob@example.com", bobAfter.getEmail());
    }

    @Test
    @DisplayName("update() and updateSubscriptionTier() should be ADMIN-only and respect active session rule")
    void shouldEnforceAdminAndActiveSessionRuleOnTierUpdate() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        User bob = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);
        UserPrincipal alicePrincipal = UserPrincipal.from(alice);

        // Regular user cannot self-upgrade tier
        assertThrows(ForbiddenException.class,
                () -> userService.update(alicePrincipal, alice.getId(), "Alice", "alice@example.com", SubscriptionTier.PREMIUM));
        assertThrows(ForbiddenException.class,
                () -> userService.updateSubscriptionTier(alicePrincipal, alice.getId(), SubscriptionTier.PREMIUM));
        assertEquals(SubscriptionTier.BASIC, userRepository.findById(alice.getId()).orElseThrow().getSubscriptionTier());

        // Admin upgrades Alice
        User upgraded = userService.updateSubscriptionTier(adminPrincipal, alice.getId(), SubscriptionTier.PREMIUM);
        assertEquals(SubscriptionTier.PREMIUM, upgraded.getSubscriptionTier());

        // Active session blocks tier change even for Admin
        sessionRepository.save(new GamingSession(null, bob.getId(), 10L, Instant.now(), null, 2160, SessionStatus.ACTIVE));
        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> userService.update(adminPrincipal, bob.getId(), "Bob", "bob@example.com", SubscriptionTier.BASIC));
        assertTrue(ex.getMessage().contains("Cannot change subscription tier while user has an active or paused session"));

        assertDoesNotThrow(() -> userService.update(adminPrincipal, bob.getId(), "Bob Updated", "bob@example.com", SubscriptionTier.PREMIUM));
    }

    @Test
    @DisplayName("update() should allow keeping same email and reject email belonging to another user")
    void shouldValidateEmailUniquenessOnUpdate() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        User bob = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.PREMIUM, Role.USER);

        assertDoesNotThrow(() -> userService.updateProfile(UserPrincipal.from(alice), alice.getId(), "Alice Updated", "alice@example.com"));
        assertThrows(BusinessRuleException.class,
                () -> userService.updateProfile(UserPrincipal.from(bob), bob.getId(), "Bob Updated", "alice@example.com"));
    }

    @Test
    @DisplayName("updateRole() should require ADMIN and prevent demoting the last administrator")
    void shouldUpdateRoleAndProtectLastAdmin() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        UserPrincipal alicePrincipal = UserPrincipal.from(alice);

        // Regular user cannot change roles
        assertThrows(ForbiddenException.class, () -> userService.updateRole(alicePrincipal, alice.getId(), Role.ADMIN));
        assertEquals(Role.USER, userRepository.findById(alice.getId()).orElseThrow().getRole());

        // Cannot demote the only admin
        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> userService.updateRole(adminPrincipal, adminPrincipal.getId(), Role.USER));
        assertTrue(ex.getMessage().contains("last administrator"));
        assertEquals(Role.ADMIN, userRepository.findById(adminPrincipal.getId()).orElseThrow().getRole());

        // Promote Alice to ADMIN, then original admin can be demoted
        User promoted = userService.updateRole(adminPrincipal, alice.getId(), Role.ADMIN);
        assertEquals(Role.ADMIN, promoted.getRole());

        User demoted = userService.updateRole(UserPrincipal.from(promoted), adminPrincipal.getId(), Role.USER);
        assertEquals(Role.USER, demoted.getRole());
    }

    @Test
    @DisplayName("delete() should enforce ownership, active session check and last-admin protection")
    void shouldEnforceAccessAndBusinessRulesOnDelete() {
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        User bob = userService.create(adminPrincipal, "Bob", "bob@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);
        UserPrincipal alicePrincipal = UserPrincipal.from(alice);

        // Alice cannot delete Bob
        assertThrows(ForbiddenException.class, () -> userService.delete(alicePrincipal, bob.getId()));
        assertTrue(userRepository.existsById(bob.getId()));

        // Cannot delete last admin
        assertThrows(BusinessRuleException.class, () -> userService.delete(adminPrincipal, adminPrincipal.getId()));
        assertTrue(userRepository.existsById(adminPrincipal.getId()));

        // Cannot delete user with active session
        sessionRepository.save(new GamingSession(null, bob.getId(), 10L, Instant.now(), null, 1080, SessionStatus.ACTIVE));
        assertThrows(BusinessRuleException.class, () -> userService.delete(adminPrincipal, bob.getId()));

        // Alice can delete own account when no active sessions
        userService.delete(alicePrincipal, alice.getId());
        assertThrows(ResourceNotFoundException.class, () -> userService.getById(adminPrincipal, alice.getId()));

        // Invalid or missing ID
        assertThrows(ValidationException.class, () -> userService.delete(adminPrincipal, 0L));
        assertThrows(ResourceNotFoundException.class, () -> userService.delete(adminPrincipal, 999L));
    }

    @Test
    @DisplayName("resetPassword() should allow ADMIN to provision password for legacy user and deny regular USER")
    void shouldResetPasswordForAdminOnly() {
        User legacy = userRepository.save(new User(null, "Legacy", "legacy@example.com", SubscriptionTier.BASIC, null, Role.USER));
        User alice = userService.create(adminPrincipal, "Alice", "alice@example.com", "pass123", SubscriptionTier.BASIC, Role.USER);

        assertThrows(ForbiddenException.class,
                () -> userService.resetPassword(UserPrincipal.from(alice), legacy.getId(), "NewPass123!"));
        assertNull(userRepository.findById(legacy.getId()).orElseThrow().getPasswordHash());

        assertThrows(ValidationException.class,
                () -> userService.resetPassword(adminPrincipal, legacy.getId(), "123"));

        userService.resetPassword(adminPrincipal, legacy.getId(), "LegacySecret123!");
        String hash = userRepository.findById(legacy.getId()).orElseThrow().getPasswordHash();
        assertNotNull(hash);
        assertNotEquals("LegacySecret123!", hash);
    }
}
