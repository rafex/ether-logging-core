package dev.rafex.ether.logging.core.archive;

/*-
 * #%L
 * ether-logging-core
 * %%
 * Copyright (C) 2025 - 2026 Raúl Eduardo González Argote
 * %%
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 * #L%
 */

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.ErrorManager;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.zip.GZIPOutputStream;

import dev.rafex.ether.logging.core.format.EtherLogFormatter;

/**
 * JUL handler that rotates text logs by size, compresses closed files with GZIP,
 * and optionally transfers archives on a background thread.
 */
public final class GzipRotatingFileHandler extends Handler {

    private static final DateTimeFormatter FILE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSS'Z'")
            .withZone(ZoneOffset.UTC);
    private static final long WORKER_PAUSE_MILLIS = Duration.ofSeconds(3).toMillis();
    private static final long CLOSE_WAIT_MILLIS = Duration.ofSeconds(2).toMillis();
    private static final AtomicLong FILE_SEQUENCE = new AtomicLong();

    private final Path directory;
    private final String prefix;
    private final Path activePath;
    private final long maxFileBytes;
    private final int maxLocalArchives;
    private final LogArchiveTransport transport;
    private final Thread worker;

    private OutputStream output;
    private long currentBytes;
    private volatile boolean closing;
    private volatile boolean closed;

    public GzipRotatingFileHandler(
            final Path directory,
            final String prefix,
            final long maxFileBytes,
            final int maxLocalArchives) throws IOException {
        this(directory, prefix, maxFileBytes, maxLocalArchives, null);
    }

    public GzipRotatingFileHandler(
            final Path directory,
            final String prefix,
            final long maxFileBytes,
            final int maxLocalArchives,
            final LogArchiveTransport transport) throws IOException {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.prefix = Objects.requireNonNull(prefix, "prefix");
        if (!prefix.matches("[A-Za-z0-9._-]+") || prefix.equals(".") || prefix.equals("..")) {
            throw new IllegalArgumentException("prefix must contain only letters, digits, '.', '_' or '-'");
        }
        if (maxFileBytes < 1) {
            throw new IllegalArgumentException("maxFileBytes must be positive");
        }
        if (maxLocalArchives < 0) {
            throw new IllegalArgumentException("maxLocalArchives must not be negative");
        }
        this.maxFileBytes = maxFileBytes;
        this.maxLocalArchives = maxLocalArchives;
        this.transport = transport;
        this.activePath = this.directory.resolve(prefix + ".active.log");

        Files.createDirectories(this.directory);
        recoverActiveFile();
        openActiveFile();
        setFormatter(new EtherLogFormatter());
        setLevel(java.util.logging.Level.ALL);

        worker = new Thread(this::runArchiveWorker, "ether-log-archive-" + prefix);
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public synchronized void publish(final LogRecord record) {
        if (closed || record == null || !isLoggable(record)) {
            return;
        }
        try {
            final String formatted = getFormatter().format(record);
            final byte[] bytes = formatted.getBytes(StandardCharsets.UTF_8);
            if (currentBytes > 0 && currentBytes + bytes.length > maxFileBytes) {
                rotateActiveFile();
            }
            output.write(bytes);
            output.flush();
            currentBytes += bytes.length;
        } catch (final Exception exception) {
            reportError("Unable to write log record", exception, ErrorManager.WRITE_FAILURE);
        }
    }

    @Override
    public synchronized void flush() {
        if (output == null) {
            return;
        }
        try {
            output.flush();
        } catch (final IOException exception) {
            reportError("Unable to flush active log", exception, ErrorManager.FLUSH_FAILURE);
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            if (closed) {
                return;
            }
            closing = true;
            try {
                rotateActiveFile();
            } catch (final IOException exception) {
                reportError("Unable to close active log", exception, ErrorManager.CLOSE_FAILURE);
            }
            closed = true;
        }
        worker.interrupt();
        try {
            worker.join(CLOSE_WAIT_MILLIS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void recoverActiveFile() throws IOException {
        if (!Files.exists(activePath)) {
            return;
        }
        if (Files.size(activePath) == 0) {
            Files.delete(activePath);
            return;
        }
        move(activePath, nextPendingPath());
    }

    private void openActiveFile() throws IOException {
        output = new BufferedOutputStream(Files.newOutputStream(activePath,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE));
        currentBytes = 0;
    }

    private void rotateActiveFile() throws IOException {
        if (output != null) {
            output.flush();
            output.close();
            output = null;
        }
        if (Files.exists(activePath) && Files.size(activePath) > 0) {
            move(activePath, nextPendingPath());
        } else {
            Files.deleteIfExists(activePath);
        }
        if (!closing) {
            openActiveFile();
        }
    }

    private Path nextPendingPath() {
        final String name = prefix + "-" + FILE_TIMESTAMP.format(Instant.now()) + "-"
                + FILE_SEQUENCE.incrementAndGet() + ".log.pending";
        return directory.resolve(name);
    }

    private void runArchiveWorker() {
        while (true) {
            try {
                processSpool();
            } catch (final IOException exception) {
                reportError("Unable to process log archive spool", exception, ErrorManager.GENERIC_FAILURE);
            }
            if (closing) {
                return;
            }
            try {
                Thread.sleep(WORKER_PAUSE_MILLIS);
            } catch (final InterruptedException ignored) {
                // Re-scan once after close so pending files are compressed before exit.
            }
        }
    }

    private void processSpool() throws IOException {
        for (final Path pending : listFiles("*.log.pending")) {
            final Path archive = pending.resolveSibling(pending.getFileName().toString()
                    .substring(0, pending.getFileName().toString().length() - ".pending".length()) + ".gz");
            if (Files.exists(archive)) {
                Files.deleteIfExists(pending);
            } else {
                compress(pending, archive);
            }
        }

        for (final Path archive : listFiles("*.log.gz")) {
            final Path uploadedMarker = archive.resolveSibling(archive.getFileName() + ".uploaded");
            if (transport != null && !Files.exists(uploadedMarker)) {
                try {
                    transport.upload(archive);
                    Files.createFile(uploadedMarker);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (final IOException exception) {
                    reportError("Unable to upload log archive " + archive.getFileName(), exception,
                            ErrorManager.GENERIC_FAILURE);
                }
            }
        }
        pruneLocalArchives();
    }

    private void compress(final Path pending, final Path archive) throws IOException {
        final Path temporary = archive.resolveSibling(archive.getFileName() + ".tmp");
        try (var input = Files.newInputStream(pending);
                var fileOutput = Files.newOutputStream(temporary,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                var gzip = new GZIPOutputStream(fileOutput)) {
            input.transferTo(gzip);
        } catch (final IOException exception) {
            Files.deleteIfExists(temporary);
            throw exception;
        }
        move(temporary, archive);
        Files.deleteIfExists(pending);
    }

    private List<Path> listFiles(final String pattern) throws IOException {
        final List<Path> paths = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, prefix + "-" + pattern)) {
            for (final Path path : stream) {
                paths.add(path);
            }
        }
        paths.sort(Comparator.comparing(path -> path.getFileName().toString()));
        return paths;
    }

    private void pruneLocalArchives() throws IOException {
        if (maxLocalArchives == 0) {
            return;
        }
        final List<Path> archives = listFiles("*.log.gz");
        int retained = archives.size();
        for (final Path archive : archives) {
            if (retained <= maxLocalArchives) {
                return;
            }
            final Path marker = archive.resolveSibling(archive.getFileName() + ".uploaded");
            if (transport != null && !Files.exists(marker)) {
                continue;
            }
            Files.deleteIfExists(archive);
            Files.deleteIfExists(marker);
            retained--;
        }
    }

    private static void move(final Path source, final Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (final AtomicMoveNotSupportedException exception) {
            Files.move(source, target);
        }
    }
}
