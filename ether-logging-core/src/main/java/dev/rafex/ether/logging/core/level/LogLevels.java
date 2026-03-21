package dev.rafex.ether.logging.core.level;

import java.util.Locale;
import java.util.Objects;
import java.util.logging.Level;

public final class LogLevels {

    private LogLevels() {
    }

    public static Level parse(final String rawLevel, final Level defaultLevel) {
        Objects.requireNonNull(defaultLevel, "defaultLevel");
        if (rawLevel == null || rawLevel.isBlank()) {
            return defaultLevel;
        }

        return switch (rawLevel.trim().toUpperCase(Locale.ROOT)) {
            case "TRACE" -> Level.FINER;
            case "DEBUG" -> Level.FINE;
            case "INFO" -> Level.INFO;
            case "WARN", "WARNING" -> Level.WARNING;
            case "ERROR" -> Level.SEVERE;
            default -> defaultLevel;
        };
    }

    public static boolean isSupported(final String rawLevel) {
        if (rawLevel == null || rawLevel.isBlank()) {
            return false;
        }
        return switch (rawLevel.trim().toUpperCase(Locale.ROOT)) {
            case "TRACE", "DEBUG", "INFO", "WARN", "WARNING", "ERROR" -> true;
            default -> false;
        };
    }
}
