package app.service;

import app.exception.BusinessRuleException;
import app.exception.ForbiddenException;
import app.exception.ResourceNotFoundException;
import app.exception.ValidationException;
import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.GamingSessionRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@Transactional
public class UserService {

    private final UserRepository userRepository;
    private final GamingSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository,
                       GamingSessionRepository sessionRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public User create(UserPrincipal actor,
                       String name,
                       String email,
                       String rawPassword,
                       SubscriptionTier tier,
                       Role role) {
        requireAdmin(actor, "Only administrators can create users directly");
        validateUserData(name, email, tier);
        validatePassword(rawPassword);
        if (role == null) {
            throw new ValidationException("User role is required");
        }
        String normalizedEmail = normalizeEmail(email);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessRuleException("User with email already exists: " + normalizedEmail);
        }
        String passwordHash = passwordEncoder.encode(rawPassword);
        User user = new User(null, name.trim(), normalizedEmail, tier, passwordHash, role);
        return userRepository.save(user);
    }

    public User updateProfile(UserPrincipal actor, Long id, String name, String email) {
        validatePositiveId(id);
        requireSelfOrAdmin(actor, id, "You do not have permission to update another user's profile");
        validateNameAndEmail(name, email);

        User existing = userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));

        String normalizedEmail = normalizeEmail(email);
        ensureEmailUniqueForUpdate(id, normalizedEmail);

        User updated = existing.withDetails(name.trim(), normalizedEmail);
        return userRepository.save(updated);
    }

    public User update(UserPrincipal actor, Long id, String name, String email, SubscriptionTier tier) {
        validatePositiveId(id);
        requireAdmin(actor, "Only administrators can update full user details including subscription tier");
        User existing = userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
        validateUserData(name, email, tier);

        String normalizedEmail = normalizeEmail(email);
        ensureEmailUniqueForUpdate(id, normalizedEmail);

        if (sessionRepository.hasActiveOrPausedSessionForUser(id) && tier != existing.getSubscriptionTier()) {
            throw new BusinessRuleException("Cannot change subscription tier while user has an active or paused session");
        }

        User updated = existing.withDetails(name.trim(), normalizedEmail, tier);
        return userRepository.save(updated);
    }

    public User updateSubscriptionTier(UserPrincipal actor, Long id, SubscriptionTier tier) {
        validatePositiveId(id);
        requireAdmin(actor, "Only administrators can change user subscription tiers");
        if (tier == null) {
            throw new ValidationException("Subscription tier is required");
        }

        User existing = userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));

        if (sessionRepository.hasActiveOrPausedSessionForUser(id) && tier != existing.getSubscriptionTier()) {
            throw new BusinessRuleException("Cannot change subscription tier while user has an active or paused session");
        }

        User updated = existing.withSubscriptionTier(tier);
        return userRepository.save(updated);
    }

    public User updateRole(UserPrincipal actor, Long id, Role newRole) {
        validatePositiveId(id);
        requireAdmin(actor, "Only administrators can change user roles");
        if (newRole == null) {
            throw new ValidationException("User role is required");
        }

        User snapshot = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));

        User existing;
        if (snapshot.isAdmin() && newRole != Role.ADMIN) {
            List<User> admins = userRepository.findAllByRoleForUpdate(Role.ADMIN);
            existing = admins.stream()
                    .filter(u -> u.getId().equals(id))
                    .findFirst()
                    .orElseGet(() -> userRepository.findByIdForUpdate(id)
                            .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id)));
            if (existing.isAdmin() && admins.size() <= 1) {
                throw new BusinessRuleException("Cannot demote the last administrator");
            }
        } else {
            existing = userRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
        }

        User updated = existing.withRole(newRole);
        return userRepository.save(updated);
    }

    @Transactional(readOnly = true)
    public User getById(UserPrincipal actor, Long id) {
        validatePositiveId(id);
        requireSelfOrAdmin(actor, id, "You do not have permission to view another user's profile");
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
    }

    @Transactional(readOnly = true)
    public List<User> getAll(UserPrincipal actor, SubscriptionTier tierFilter, Role roleFilter) {
        requireAdmin(actor, "Only administrators can list all users");
        return userRepository.findAllWithFilters(tierFilter, roleFilter);
    }

    public void delete(UserPrincipal actor, Long id) {
        validatePositiveId(id);
        requireSelfOrAdmin(actor, id, "You do not have permission to delete another user");

        User snapshot = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));

        User existing;
        if (snapshot.isAdmin()) {
            List<User> admins = userRepository.findAllByRoleForUpdate(Role.ADMIN);
            existing = admins.stream()
                    .filter(u -> u.getId().equals(id))
                    .findFirst()
                    .orElseGet(() -> userRepository.findByIdForUpdate(id)
                            .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id)));
            if (existing.isAdmin() && admins.size() <= 1) {
                throw new BusinessRuleException("Cannot delete the last administrator");
            }
        } else {
            existing = userRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
        }

        if (sessionRepository.hasActiveOrPausedSessionForUser(existing.getId())) {
            throw new BusinessRuleException("Cannot delete user with an active or paused session");
        }
        sessionRepository.deleteByUserId(existing.getId());
        userRepository.deleteById(existing.getId());
    }

    private void ensureEmailUniqueForUpdate(Long id, String normalizedEmail) {
        userRepository.findByEmailIgnoreCase(normalizedEmail).ifPresent(userWithSameEmail -> {
            if (!userWithSameEmail.getId().equals(id)) {
                throw new BusinessRuleException("Email is already taken by another user: " + normalizedEmail);
            }
        });
    }

    private void validatePositiveId(Long id) {
        if (id == null || id <= 0) {
            throw new ValidationException("User id must be a positive integer");
        }
    }

    private void validateNameAndEmail(String name, String email) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("User name cannot be empty");
        }
        if (name.trim().length() > AuthService.MAX_NAME_LENGTH) {
            throw new ValidationException("User name must not exceed " + AuthService.MAX_NAME_LENGTH + " characters");
        }
        if (email == null || email.isBlank()) {
            throw new ValidationException("User email must be a valid email address");
        }
        String trimmedEmail = email.trim();
        if (trimmedEmail.length() > AuthService.MAX_EMAIL_LENGTH) {
            throw new ValidationException("User email must not exceed " + AuthService.MAX_EMAIL_LENGTH + " characters");
        }
        if (!AuthService.EMAIL_PATTERN.matcher(trimmedEmail).matches()) {
            throw new ValidationException("User email must be a valid email address without spaces or colons");
        }
    }

    private void validateUserData(String name, String email, SubscriptionTier tier) {
        validateNameAndEmail(name, email);
        if (tier == null) {
            throw new ValidationException("Subscription tier is required");
        }
    }

    private void validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new ValidationException("Password cannot be empty");
        }
        if (rawPassword.length() < AuthService.MIN_PASSWORD_LENGTH) {
            throw new ValidationException("Password must be at least " + AuthService.MIN_PASSWORD_LENGTH + " characters long");
        }
        if (rawPassword.length() > AuthService.MAX_PASSWORD_LENGTH) {
            throw new ValidationException("Password must not exceed " + AuthService.MAX_PASSWORD_LENGTH + " characters");
        }
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void requireAdmin(UserPrincipal actor, String message) {
        if (actor == null || !actor.isAdmin()) {
            throw new ForbiddenException(message);
        }
    }

    private void requireSelfOrAdmin(UserPrincipal actor, Long targetUserId, String message) {
        if (actor == null || actor.getId() == null) {
            throw new ForbiddenException("Authenticated user context is required");
        }
        if (!actor.isAdmin() && !actor.getId().equals(targetUserId)) {
            throw new ForbiddenException(message);
        }
    }
}
