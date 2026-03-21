package dev.rafex.ether.logging.core.format;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.junit.jupiter.api.Test;

class EtherLogFormatterTest {

    @Test
    void shouldFormatRecordWithLevelLoggerAndMessage() {
        final var formatter = new EtherLogFormatter();
        final var record = new LogRecord(Level.INFO, "ether ready");
        record.setLoggerName("dev.rafex.ether.Test");
        record.setMillis(0L);

        final var rendered = formatter.format(record);

        assertTrue(rendered.contains("1970-01-01T00:00:00Z"));
        assertTrue(rendered.contains("INFO"));
        assertTrue(rendered.contains("dev.rafex.ether.Test"));
        assertTrue(rendered.contains("ether ready"));
    }
}
