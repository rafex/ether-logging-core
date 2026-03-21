package dev.rafex.ether.logging.core.logger;

import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class EtherLogTest {

    @Test
    void shouldCacheLoggerPerClass() {
        assertSame(EtherLog.get(EtherLogTest.class), EtherLog.get(EtherLogTest.class));
    }
}
