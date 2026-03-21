package dev.rafex.ether.logging.core.format;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LogMessageFormatterTest {

    @Test
    void shouldReplaceBracedPlaceholders() {
        assertEquals("hello ether 42", LogMessageFormatter.format("hello {} {}", "ether", 42));
    }

    @Test
    void shouldKeepTailWhenArgumentsRunOut() {
        assertEquals("hello ether {}", LogMessageFormatter.format("hello {} {}", "ether"));
    }
}
