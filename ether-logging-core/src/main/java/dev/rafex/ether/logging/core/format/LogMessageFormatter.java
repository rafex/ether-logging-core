package dev.rafex.ether.logging.core.format;

public final class LogMessageFormatter {

    private LogMessageFormatter() {
    }

    public static String format(final String message, final Object... args) {
        if (message == null) {
            return "null";
        }
        if (args == null || args.length == 0) {
            return message;
        }

        final var builder = new StringBuilder(message.length() + 64);
        var argumentIndex = 0;
        var start = 0;
        int placeholderIndex;
        while ((placeholderIndex = message.indexOf("{}", start)) >= 0 && argumentIndex < args.length) {
            builder.append(message, start, placeholderIndex);
            final Object value = args[argumentIndex];
            builder.append(value == null ? "null" : value);
            start = placeholderIndex + 2;
            argumentIndex++;
        }
        builder.append(message, start, message.length());
        return builder.toString();
    }
}
