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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Uploads archives with the system OpenSSH {@code sftp} client. This keeps SSH
 * protocol and key handling outside the Java code and adds no Java dependency.
 * The remote directory must already exist.
 */
public final class OpenSshSftpTransport implements LogArchiveTransport {

    private static final int MAX_DIAGNOSTIC_BYTES = 8 * 1024;

    private final String host;
    private final String username;
    private final int port;
    private final Path identityFile;
    private final Path knownHostsFile;
    private final String remoteDirectory;
    private final Duration timeout;

    public OpenSshSftpTransport(
            final String host,
            final String username,
            final int port,
            final Path identityFile,
            final Path knownHostsFile,
            final String remoteDirectory,
            final Duration timeout) {
        this.host = requireToken(host, "host", "[A-Za-z0-9.:-]+");
        this.username = requireToken(username, "username", "[A-Za-z0-9._-]+");
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
        this.port = port;
        this.identityFile = Objects.requireNonNull(identityFile, "identityFile").toAbsolutePath();
        this.knownHostsFile = Objects.requireNonNull(knownHostsFile, "knownHostsFile").toAbsolutePath();
        this.remoteDirectory = validateRemoteDirectory(remoteDirectory);
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }

    @Override
    public void upload(final Path archive) throws IOException, InterruptedException {
        Objects.requireNonNull(archive, "archive");
        final Path localArchive = archive.toAbsolutePath();
        if (!Files.isRegularFile(localArchive)) {
            throw new IOException("Log archive does not exist: " + localArchive);
        }
        if (!Files.isRegularFile(identityFile)) {
            throw new IOException("SSH identity file does not exist: " + identityFile);
        }
        if (!Files.isRegularFile(knownHostsFile)) {
            throw new IOException("SSH known_hosts file does not exist: " + knownHostsFile);
        }

        final String fileName = localArchive.getFileName().toString();
        if (!fileName.matches("[A-Za-z0-9._-]+\\.gz")) {
            throw new IOException("Archive name contains unsupported characters: " + fileName);
        }

        final String remotePath = remoteDirectory + "/" + fileName;
        final String temporaryRemotePath = remotePath + ".part";
        final String batch = "put " + quoteSftpPath(localArchive.toString()) + " "
                + quoteSftpPath(temporaryRemotePath) + "\n"
                + "-rm " + quoteSftpPath(remotePath) + "\n"
                + "rename " + quoteSftpPath(temporaryRemotePath) + " "
                + quoteSftpPath(remotePath) + "\n";

        final List<String> command = List.of(
                "sftp",
                "-q",
                "-b", "-",
                "-i", identityFile.toString(),
                "-P", Integer.toString(port),
                "-oBatchMode=yes",
                "-oIdentitiesOnly=yes",
                "-oStrictHostKeyChecking=yes",
                "-oUserKnownHostsFile=" + knownHostsFile,
                "-oConnectTimeout=" + Math.max(1, timeout.toSeconds()),
                username + "@" + host);

        final Process process;
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
        } catch (final IOException exception) {
            throw new IOException("Could not start the OpenSSH sftp client; ensure it is installed and on PATH",
                    exception);
        }

        final ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        final Thread outputDrainer = new Thread(
                () -> drainOutput(process.getInputStream(), diagnostics),
                "ether-sftp-diagnostics");
        outputDrainer.setDaemon(true);
        outputDrainer.start();

        try {
            try (OutputStream input = process.getOutputStream()) {
                input.write(batch.getBytes(StandardCharsets.UTF_8));
            }

            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                process.waitFor();
                throw new IOException("SFTP upload timed out after " + timeout);
            }
            outputDrainer.join(1_000);
            if (process.exitValue() != 0) {
                throw new IOException("SFTP upload exited with status " + process.exitValue()
                        + diagnosticSuffix(diagnostics));
            }
        } catch (final InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw exception;
        } catch (final IOException exception) {
            process.destroyForcibly();
            throw exception;
        }
    }

    private static String requireToken(final String value, final String name, final String pattern) {
        Objects.requireNonNull(value, name);
        if (!value.matches(pattern) || value.startsWith("-")) {
            throw new IllegalArgumentException(name + " contains unsupported characters");
        }
        return value;
    }

    private static String validateRemoteDirectory(final String directory) {
        Objects.requireNonNull(directory, "remoteDirectory");
        if (directory.isBlank() || directory.startsWith("-")
                || directory.contains("\n") || directory.contains("\r") || directory.contains("\0")) {
            throw new IllegalArgumentException("remoteDirectory is invalid");
        }
        for (final String part : directory.split("/")) {
            if (part.equals("..")) {
                throw new IllegalArgumentException("remoteDirectory must not contain '..'");
            }
        }
        return directory.endsWith("/") ? directory.substring(0, directory.length() - 1) : directory;
    }

    private static String quoteSftpPath(final String path) {
        if (path.contains("\n") || path.contains("\r") || path.contains("\0")) {
            throw new IllegalArgumentException("SFTP paths must not contain control characters");
        }
        return "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void drainOutput(final InputStream input, final ByteArrayOutputStream output) {
        try (input) {
            final byte[] buffer = new byte[1024];
            int remaining = MAX_DIAGNOSTIC_BYTES;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (remaining > 0) {
                    final int copy = Math.min(read, remaining);
                    output.write(buffer, 0, copy);
                    remaining -= copy;
                }
            }
        } catch (final IOException ignored) {
            // The process exit code remains the authoritative transfer result.
        }
    }

    private static String diagnosticSuffix(final ByteArrayOutputStream diagnostics) {
        final String text = diagnostics.toString(StandardCharsets.UTF_8).strip();
        return text.isEmpty() ? "" : ": " + text;
    }
}
