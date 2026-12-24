package app.service;

import app.exception.ValidationException;

import java.util.Locale;
import java.util.regex.Pattern;

public final class UserInputValidator {

    public static final int MIN_PASSWORD_LENGTH = 6;
    public static final int MAX_PASSWORD_LENGTH = 72;
    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_EMAIL_LENGTH = 255;
    public static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private UserInputValidator() {
    }

    public static void validatePositiveUserId(Long id) {
        if (id == null || id <= 0) {
            throw new ValidationException("User id must be a positive integer");
        }
    }

    public static String validateAndTrimName(String name) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("User name cannot be empty");
        }
        String trimmed = name.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new ValidationException("User name must not exceed " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    public static String validateAndNormalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new ValidationException("User email must be a valid email address");
        }
        String trimmed = email.trim();
        if (trimmed.length() > MAX_EMAIL_LENGTH) {
            throw new ValidationException("User email must not exceed " + MAX_EMAIL_LENGTH + " characters");
        }
        if (!EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new ValidationException("User email must be a valid email address without spaces or colons");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public static void validatePassword(String rawPassword) {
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
}
