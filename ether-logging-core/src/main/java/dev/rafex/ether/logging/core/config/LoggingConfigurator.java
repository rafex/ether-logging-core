package dev.rafex.ether.logging.core.config;

import java.util.Objects;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;

import dev.rafex.ether.logging.core.format.EtherLogFormatter;
import dev.rafex.ether.logging.core.logger.EtherLog;

public final class LoggingConfigurator {

    private LoggingConfigurator() {
    }

    public static Logger configureRootLogger(final Level level) {
        return configureRootLogger(level, new EtherLogFormatter());
    }

    public static Logger configureRootLogger(final Level level, final EtherLogFormatter formatter) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(formatter, "formatter");

        final Logger root = Logger.getLogger("");
        root.setLevel(level);
        for (final Handler handler : root.getHandlers()) {
            root.removeHandler(handler);
        }

        final var consoleHandler = new ConsoleHandler();
        consoleHandler.setLevel(level);
        consoleHandler.setFormatter(formatter);
        root.addHandler(consoleHandler);
        return root;
    }

    public static Logger getLogger(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return EtherLog.get(type);
    }
}
