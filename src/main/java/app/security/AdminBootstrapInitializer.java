package app.security;

import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.UserRepository;
import app.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Locale;

@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);
    private static final String PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%^&*";
    private static final int GENERATED_PASSWORD_LENGTH = 16;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;
    private final String adminName;
    private final String adminEmail;
    private final String adminPassword;
    private final SecureRandom secureRandom = new SecureRandom();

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

        String normalizedEmail = adminEmail.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.warn("Bootstrap admin email '{}' is already occupied by a non-admin account; skipping bootstrap", normalizedEmail);
            return;
        }

        boolean generated = (adminPassword == null || adminPassword.isBlank());
        String effectivePassword = generated ? generateRandomPassword() : adminPassword;
        if (effectivePassword.length() < AuthService.MIN_PASSWORD_LENGTH || effectivePassword.length() > AuthService.MAX_PASSWORD_LENGTH) {
            throw new IllegalStateException("Bootstrap admin password length must be between "
                    + AuthService.MIN_PASSWORD_LENGTH + " and " + AuthService.MAX_PASSWORD_LENGTH + " characters");
        }

        User admin = new User(
                null,
                adminName.trim(),
                normalizedEmail,
                SubscriptionTier.PREMIUM,
                passwordEncoder.encode(effectivePassword),
                Role.ADMIN
        );
        userRepository.save(admin);

        if (generated) {
            log.info("Initialized default ADMIN account '{}' with generated one-time password: {} (change it via PUT /auth/password)",
                    normalizedEmail, effectivePassword);
        } else {
            log.info("Initialized default ADMIN account '{}' from environment/application configuration", normalizedEmail);
        }
    }

    private String generateRandomPassword() {
        StringBuilder sb = new StringBuilder(GENERATED_PASSWORD_LENGTH);
        for (int i = 0; i < GENERATED_PASSWORD_LENGTH; i++) {
            sb.append(PASSWORD_ALPHABET.charAt(secureRandom.nextInt(PASSWORD_ALPHABET.length())));
        }
        return sb.toString();
    }
}
