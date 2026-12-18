package io.github.zuyanh445.nexus.core.config;

import io.github.zuyanh445.nexus.core.async.BoundedSerialExecutor;
import io.github.zuyanh445.nexus.core.io.BoundedIo;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/**
 * Loads and reloads {@code config.yml} on a background executor.
 *
 * <p>The caller passes an absolute data-folder path and a supplier for the
 * bundled default config. All file I/O and parsing run on the worker executor,
 * not on the Paper server thread. A candidate is published only after full
 * validation and only while the service is open. Failed reloads keep the
 * last-known-good snapshot. This class does not close the supplied executor;
 * the owner must close it.</p>
 */
public final class ConfigService {

    public static final int MAX_CONFIG_BYTES = 64 * 1024;
    private static final String FILE_NAME = "config.yml";

    private final BoundedSerialExecutor executor;
    private final Path dataDirectory;
    private final Supplier<InputStream> defaultConfigSupplier;
    private final Object publishLock = new Object();

    private volatile CoreConfig current;
    private volatile boolean closed;

    public ConfigService(BoundedSerialExecutor executor, Path dataDirectory,
                         Supplier<InputStream> defaultConfigSupplier) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory")
                .toAbsolutePath().normalize();
        this.defaultConfigSupplier = Objects.requireNonNull(defaultConfigSupplier, "defaultConfigSupplier");
    }

    /** Loads configuration, creating the default file if it does not exist. */
    public CompletableFuture<CoreConfig> loadInitial() {
        return submitLoad("config initial load");
    }

    /** Reloads configuration. A failed reload keeps the previous snapshot. */
    public CompletableFuture<CoreConfig> reload() {
        return submitLoad("config reload");
    }

    /** Returns the latest successfully published configuration. */
    public Optional<CoreConfig> current() {
        return Optional.ofNullable(current);
    }

    /** Stops this service from publishing new snapshots. Does not close the executor. */
    public void close() {
        synchronized (publishLock) {
            closed = true;
        }
    }

    private CompletableFuture<CoreConfig> submitLoad(String description) {
        if (closed) {
            return CompletableFuture.failedFuture(new RejectedExecutionException("ConfigService is closed"));
        }
        return executor.submit(description, this::loadAndPublish);
    }

    private CoreConfig loadAndPublish() {
        if (closed) {
            throw new RejectedExecutionException("ConfigService is closed");
        }
        try {
            Path configPath = dataDirectory.resolve(FILE_NAME).normalize();
            if (!configPath.startsWith(dataDirectory)) {
                throw new IOException("Config path escapes data directory");
            }
            Files.createDirectories(dataDirectory);
            if (!Files.exists(configPath)) {
                writeDefaultConfig(configPath);
            }
            String yaml;
            try (InputStream input = Files.newInputStream(configPath)) {
                yaml = BoundedIo.readUtf8(input, MAX_CONFIG_BYTES, configPath.toString());
            }
            CoreConfig candidate = ConfigValidator.parse(yaml);
            synchronized (publishLock) {
                if (closed) {
                    throw new RejectedExecutionException("ConfigService is closed");
                }
                current = candidate;
            }
            return candidate;
        } catch (IOException error) {
            throw new ConfigIoException("Failed to read or write config.yml: " + error.getMessage(), error);
        }
    }

    private void writeDefaultConfig(Path configPath) throws IOException {
        InputStream stream = defaultConfigSupplier.get();
        if (stream == null) {
            throw new IOException("Bundled default config.yml is missing");
        }
        byte[] bytes;
        try (stream) {
            bytes = BoundedIo.readBytes(stream, MAX_CONFIG_BYTES, "bundled config.yml");
        }
        try {
            Files.write(configPath, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException race) {
            // Another loader created it first; the read below validates the existing file.
        }
    }

    /** Failure to read or write the config file. */
    public static final class ConfigIoException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public ConfigIoException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
