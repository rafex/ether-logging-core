package dev.rafex.ether.logging.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;

import dev.rafex.ether.logging.core.logger.EtherLog;

class LoggingConfiguratorTest {

    @Test
    void shouldConfigureRootLoggerWithSingleConsoleHandler() {
        final Logger root = LoggingConfigurator.configureRootLogger(Level.WARNING);

        assertEquals(Level.WARNING, root.getLevel());
        assertEquals(1, root.getHandlers().length);
        assertInstanceOf(ConsoleHandler.class, root.getHandlers()[0]);
    }

    @Test
    void shouldReturnJulLoggerForType() {
        assertSame(Logger.getLogger(LoggingConfiguratorTest.class.getName()),
                LoggingConfigurator.getLogger(LoggingConfiguratorTest.class));
    }
}
