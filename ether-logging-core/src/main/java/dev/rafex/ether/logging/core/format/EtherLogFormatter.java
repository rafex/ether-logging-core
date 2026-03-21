package dev.rafex.ether.logging.core.format;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.logging.Formatter;
import java.util.logging.LogRecord;

public final class EtherLogFormatter extends Formatter {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .withZone(ZoneOffset.UTC);

    @Override
    public String format(final LogRecord record) {
        final var builder = new StringBuilder();
        builder.append(TIMESTAMP_FORMATTER.format(Instant.ofEpochMilli(record.getMillis()))).append(' ');
        builder.append(record.getLevel().getName()).append(' ');
        builder.append(record.getLoggerName()).append(" - ");
        builder.append(formatMessage(record)).append(System.lineSeparator());

        if (record.getThrown() != null) {
            final var writer = new StringWriter();
            try (var printer = new PrintWriter(writer)) {
                record.getThrown().printStackTrace(printer);
            }
            builder.append(writer);
        }
        return builder.toString();
    }
}
