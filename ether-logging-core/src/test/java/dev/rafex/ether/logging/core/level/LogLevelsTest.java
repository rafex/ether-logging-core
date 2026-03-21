package dev.rafex.ether.logging.core.level;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.logging.Level;

import org.junit.jupiter.api.Test;

class LogLevelsTest {

    @Test
    void shouldParseKnownAliases() {
        assertEquals(Level.FINE, LogLevels.parse("DEBUG", Level.INFO));
        assertEquals(Level.WARNING, LogLevels.parse("warn", Level.INFO));
        assertEquals(Level.SEVERE, LogLevels.parse("ERROR", Level.INFO));
    }

    @Test
    void shouldFallbackToDefaultForUnknownValues() {
        assertEquals(Level.INFO, LogLevels.parse("verbose", Level.INFO));
        assertEquals(Level.INFO, LogLevels.parse(null, Level.INFO));
    }

    @Test
    void shouldRecognizeSupportedLevels() {
        assertEquals(true, LogLevels.isSupported("DEBUG"));
        assertEquals(false, LogLevels.isSupported("verbose"));
    }
}
