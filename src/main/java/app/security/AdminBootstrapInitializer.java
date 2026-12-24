package app.security;

import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.UserRepository;
import app.service.UserInputValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;
    private final String adminName;
    private final String adminEmail;
    private final String adminPassword;

    public AdminBootstrapInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.security.bootstrap-admin.enabled:true}") boolean enabled,
            @Value("${app.security.bootstrap-admin.name:System Admin}") String adminName,
            @Value("${app.security.bootstrap-admin.email:admin@cloudgaming.local}") String adminEmail,
            @Value("${app.security.bootstrap-admin.password:}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
        this.adminName = adminName;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        if (userRepository.countByRole(Role.ADMIN) > 0) {
            return;
        }

        if (adminPassword == null || adminPassword.isBlank()) {
            throw new IllegalStateException(
                    "No ADMIN account exists in database. Provide APP_ADMIN_EMAIL and APP_ADMIN_PASSWORD " +
                    "environment variables (or app.security.bootstrap-admin.password) to initialize the first administrator."
            );
        }

        String trimmedName = UserInputValidator.validateAndTrimName(adminName);
        String normalizedEmail = UserInputValidator.validateAndNormalizeEmail(adminEmail);
        UserInputValidator.validatePassword(adminPassword);
        String encodedPassword = passwordEncoder.encode(adminPassword);

        Optional<User> existing = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (existing.isPresent()) {
            User locked = userRepository.findByIdForUpdate(existing.get().getId()).orElse(existing.get());
            locked.setRole(Role.ADMIN);
            locked.setPasswordHash(encodedPassword);
            userRepository.save(locked);
            log.info("Promoted existing account '{}' to initial ADMIN", normalizedEmail);
            return;
        }

        User admin = new User(
                null,
                trimmedName,
                normalizedEmail,
                SubscriptionTier.PREMIUM,
                encodedPassword,
                Role.ADMIN
        );
        userRepository.save(admin);
        log.info("Initialized default ADMIN account '{}'", normalizedEmail);
    }
}
