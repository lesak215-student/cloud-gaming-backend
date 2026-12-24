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

@Service
@Transactional
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public User register(String name, String email, String rawPassword) {
        String trimmedName = UserInputValidator.validateAndTrimName(name);
        String normalizedEmail = UserInputValidator.validateAndNormalizeEmail(email);
        UserInputValidator.validatePassword(rawPassword);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessRuleException("User with email already exists: " + normalizedEmail);
        }

        String passwordHash = passwordEncoder.encode(rawPassword);
        User user = new User(null, trimmedName, normalizedEmail, SubscriptionTier.BASIC, passwordHash, Role.USER);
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
        UserInputValidator.validatePassword(newPassword);

        User user = userRepository.findByIdForUpdate(actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + actor.getId()));

        if (user.getPasswordHash() == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ValidationException("Current password is incorrect");
        }

        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessRuleException("New password must differ from current password");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    private void requireAuthenticated(UserPrincipal actor) {
        if (actor == null || actor.getId() == null) {
            throw new ForbiddenException("Authenticated user context is required");
        }
    }
}
