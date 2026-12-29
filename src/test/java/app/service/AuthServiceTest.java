package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ValidationException;
import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.InMemoryUserRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Unit tests for AuthService (without Spring Context)")
class AuthServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = InMemoryUserRepository.create();
        passwordEncoder = new BCryptPasswordEncoder(4);
        authService = new AuthService(userRepository, passwordEncoder);
    }

    @Test
    @DisplayName("register() should create BASIC USER with normalized email and encoded password")
    void shouldRegisterUserWithDefaultRoleAndTier() {
        User registered = authService.register("  Alice  ", "  Alice@Example.COM ", "secret123");

        assertNotNull(registered.getId());
        assertEquals("Alice", registered.getName());
        assertEquals("alice@example.com", registered.getEmail());
        assertEquals(SubscriptionTier.BASIC, registered.getSubscriptionTier());
        // Intentional failure to demonstrate CI red check and test-results artifact upload on PR
        assertEquals(Role.ADMIN, registered.getRole(), "Intentional CI failure check: registered user must not be ADMIN");
        assertNotEquals("secret123", registered.getPasswordHash());
        assertTrue(passwordEncoder.matches("secret123", registered.getPasswordHash()));
    }

    @Test
    @DisplayName("register() should reject duplicate email regardless of letter case")
    void shouldRejectDuplicateEmailCaseInsensitive() {
        authService.register("Alice", "alice@example.com", "secret123");

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> authService.register("Alice Clone", "  ALICE@EXAMPLE.COM  ", "another123"));
        assertTrue(ex.getMessage().contains("User with email already exists"));
        assertEquals(1, userRepository.count());
    }

    @Test
    @DisplayName("register() should validate name, email format (no colon/spaces), length limits and password length")
    void shouldValidateRegistrationFields() {
        assertThrows(ValidationException.class, () -> authService.register(null, "a@b.com", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("  ", "a@b.com", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("A".repeat(256), "a@b.com", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "not-an-email", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "bad:colon@example.com", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "bad space@example.com", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "a".repeat(250) + "@example.com", "secret123"));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "a@b.com", null));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "a@b.com", "12345"));
        assertThrows(ValidationException.class, () -> authService.register("Alice", "a@b.com", "p".repeat(73)));
        assertEquals(0, userRepository.count());
    }

    @Test
    @DisplayName("getCurrentUser() should return authenticated user or deny null principal")
    void shouldReturnCurrentUserOrDenyUnauthenticated() {
        User user = authService.register("Alice", "alice@example.com", "secret123");
        UserPrincipal principal = UserPrincipal.from(user);

        User current = authService.getCurrentUser(principal);
        assertEquals(user.getId(), current.getId());
        assertEquals("alice@example.com", current.getEmail());

        assertThrows(ForbiddenException.class, () -> authService.getCurrentUser(null));
    }

    @Test
    @DisplayName("changePassword() should update hash when current password matches and leave unchanged on failure")
    void shouldChangePasswordAndPreserveStateOnFailure() {
        User user = authService.register("Alice", "alice@example.com", "oldPass123");
        UserPrincipal principal = UserPrincipal.from(user);
        String originalHash = user.getPasswordHash();

        // Wrong current password -> ValidationException and hash unchanged
        assertThrows(ValidationException.class,
                () -> authService.changePassword(principal, "wrongPass", "newPass123"));
        assertEquals(originalHash, userRepository.findById(user.getId()).orElseThrow().getPasswordHash());

        // Same password -> BusinessRuleException and hash unchanged
        assertThrows(BusinessRuleException.class,
                () -> authService.changePassword(principal, "oldPass123", "oldPass123"));
        assertEquals(originalHash, userRepository.findById(user.getId()).orElseThrow().getPasswordHash());

        // Short new password -> ValidationException and hash unchanged
        assertThrows(ValidationException.class,
                () -> authService.changePassword(principal, "oldPass123", "123"));
        assertEquals(originalHash, userRepository.findById(user.getId()).orElseThrow().getPasswordHash());

        // Valid password change
        authService.changePassword(principal, "oldPass123", "newPass456");
        User updated = userRepository.findById(user.getId()).orElseThrow();
        assertTrue(passwordEncoder.matches("newPass456", updated.getPasswordHash()));
        assertFalse(passwordEncoder.matches("oldPass123", updated.getPasswordHash()));
    }
}
