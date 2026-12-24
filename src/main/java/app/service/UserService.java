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
        String trimmedName = UserInputValidator.validateAndTrimName(name);
        String normalizedEmail = UserInputValidator.validateAndNormalizeEmail(email);
        UserInputValidator.validatePassword(rawPassword);
        if (tier == null) {
            throw new ValidationException("Subscription tier is required");
        }
        if (role == null) {
            throw new ValidationException("User role is required");
        }
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessRuleException("User with email already exists: " + normalizedEmail);
        }
        String passwordHash = passwordEncoder.encode(rawPassword);
        User user = new User(null, trimmedName, normalizedEmail, tier, passwordHash, role);
        return userRepository.save(user);
    }

    public User updateProfile(UserPrincipal actor, Long id, String name, String email) {
        UserInputValidator.validatePositiveUserId(id);
        requireSelfOrAdmin(actor, id, "You do not have permission to update another user's profile");
        String trimmedName = UserInputValidator.validateAndTrimName(name);
        String normalizedEmail = UserInputValidator.validateAndNormalizeEmail(email);

        User existing = userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));

        ensureEmailUniqueForUpdate(id, normalizedEmail);

        User updated = existing.withDetails(trimmedName, normalizedEmail);
        return userRepository.save(updated);
    }

    public User update(UserPrincipal actor, Long id, String name, String email, SubscriptionTier tier) {
        UserInputValidator.validatePositiveUserId(id);
        requireAdmin(actor, "Only administrators can update full user details including subscription tier");
        User existing = userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
        String trimmedName = UserInputValidator.validateAndTrimName(name);
        String normalizedEmail = UserInputValidator.validateAndNormalizeEmail(email);
        if (tier == null) {
            throw new ValidationException("Subscription tier is required");
        }

        ensureEmailUniqueForUpdate(id, normalizedEmail);

        if (sessionRepository.hasActiveOrPausedSessionForUser(id) && tier != existing.getSubscriptionTier()) {
            throw new BusinessRuleException("Cannot change subscription tier while user has an active or paused session");
        }

        User updated = existing.withDetails(trimmedName, normalizedEmail, tier);
        return userRepository.save(updated);
    }

    public User updateSubscriptionTier(UserPrincipal actor, Long id, SubscriptionTier tier) {
        UserInputValidator.validatePositiveUserId(id);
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
        UserInputValidator.validatePositiveUserId(id);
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

    public void resetPassword(UserPrincipal actor, Long id, String newPassword) {
        UserInputValidator.validatePositiveUserId(id);
        requireAdmin(actor, "Only administrators can set or reset another user's password");
        UserInputValidator.validatePassword(newPassword);

        User existing = userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));

        existing.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(existing);
    }

    @Transactional(readOnly = true)
    public User getById(UserPrincipal actor, Long id) {
        UserInputValidator.validatePositiveUserId(id);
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
        UserInputValidator.validatePositiveUserId(id);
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
