package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ResourceNotFoundException;
import app.exception.ValidationException;
import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.regex.Pattern;

@Service
@Transactional
public class AuthService {

    public static final int MIN_PASSWORD_LENGTH = 6;
    public static final int MAX_PASSWORD_LENGTH = 72;
    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_EMAIL_LENGTH = 255;
    public static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public User register(String name, String email, String rawPassword) {
        validateRegistrationData(name, email, rawPassword);
        String normalizedEmail = normalizeEmail(email);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessRuleException("User with email already exists: " + normalizedEmail);
        }

        String passwordHash = passwordEncoder.encode(rawPassword);
        User user = new User(null, name.trim(), normalizedEmail, SubscriptionTier.BASIC, passwordHash, Role.USER);
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public User getCurrentUser(UserPrincipal actor) {
        requireAuthenticated(actor);
        return userRepository.findById(actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + actor.getId()));
    }

    public void changePassword(UserPrincipal actor, String currentPassword, String newPassword) {
        requireAuthenticated(actor);
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new ValidationException("Current password cannot be empty");
        }
        validatePassword(newPassword);

        User user = userRepository.findByIdForUpdate(actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + actor.getId()));

        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ValidationException("Current password is incorrect");
        }

        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessRuleException("New password must differ from current password");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    private void validateRegistrationData(String name, String email, String rawPassword) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("User name cannot be empty");
        }
        if (name.trim().length() > MAX_NAME_LENGTH) {
            throw new ValidationException("User name must not exceed " + MAX_NAME_LENGTH + " characters");
        }
        if (email == null || email.isBlank()) {
            throw new ValidationException("User email must be a valid email address");
        }
        String trimmedEmail = email.trim();
        if (trimmedEmail.length() > MAX_EMAIL_LENGTH) {
            throw new ValidationException("User email must not exceed " + MAX_EMAIL_LENGTH + " characters");
        }
        if (!EMAIL_PATTERN.matcher(trimmedEmail).matches()) {
            throw new ValidationException("User email must be a valid email address without spaces or colons");
        }
        validatePassword(rawPassword);
    }

    private void validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new ValidationException("Password cannot be empty");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new ValidationException("Password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
        if (rawPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new ValidationException("Password must not exceed " + MAX_PASSWORD_LENGTH + " characters");
        }
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void requireAuthenticated(UserPrincipal actor) {
        if (actor == null || actor.getId() == null) {
            throw new ForbiddenException("Authenticated user context is required");
        }
    }
}
