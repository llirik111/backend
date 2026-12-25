package app.domain.model;

import app.domain.exception.ValidationException;

import java.util.regex.Pattern;

public final class LockerUtils {
    private static final Pattern LOCKER_PATTERN = Pattern.compile("^L-(10[1-9]|1[1-9][0-9]|200)$");

    private LockerUtils() {
    }

    public static String normalizeOptional(String locker) {
        if (locker == null || locker.trim().isEmpty()) {
            return null;
        }
        String trimmed = locker.trim();
        if (!isValid(trimmed)) {
            throw new ValidationException("Invalid locker number: " + trimmed + ". Allowed lockers are L-101 to L-200");
        }
        return trimmed;
    }

    public static boolean isValid(String locker) {
        return locker != null && LOCKER_PATTERN.matcher(locker).matches();
    }
}
