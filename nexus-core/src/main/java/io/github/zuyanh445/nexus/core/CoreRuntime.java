package io.github.zuyanh445.nexus.core;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.common.module.ModuleMetadata;
import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import io.github.zuyanh445.nexus.core.async.BoundedSerialExecutor;
import io.github.zuyanh445.nexus.core.config.ConfigService;
import io.github.zuyanh445.nexus.core.config.CoreConfig;
import io.github.zuyanh445.nexus.core.event.SimpleEventBus;
import io.github.zuyanh445.nexus.core.module.CoreModuleCatalog;
import io.github.zuyanh445.nexus.core.service.SimpleServiceRegistry;
import io.github.zuyanh445.nexus.core.status.StatusFormatter;
import io.github.zuyanh445.nexus.core.status.StatusInfo;
import io.github.zuyanh445.nexus.core.storage.SqliteStorage;
import io.github.zuyanh445.nexus.core.storage.StorageBackend;
import io.github.zuyanh445.nexus.paper.IntegrationState;
import io.github.zuyanh445.nexus.paper.PaperPlatformInfo;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Owns NexusCore services, events, startup tasks and bounded shutdown.
 *
 * <p>This class has no Paper types so it can be constructed without a server.
 * Paper-specific values are captured by the plugin on the main thread and
 * passed in. Startup file and database work runs on background threads.
 * Status reads only thread-safe snapshots.</p>
 */
public final class CoreRuntime {

    public static final Duration CONFIG_CLOSE_TIMEOUT = Duration.ofSeconds(1);
    public static final Duration STORAGE_CLOSE_TIMEOUT = Duration.ofSeconds(5);

    private final Logger logger;
    private final Path dataDirectory;
    private final Class<?> metadataAnchor;
    private final String coreVersion;
    private final PaperPlatformInfo platform;
    private final Map<String, IntegrationState> integrations;
    private final SimpleServiceRegistry services;
    private final SimpleEventBus events;
    private final CoreNexusApi api;
    private final BoundedSerialExecutor ioExecutor;
    private final ConfigService configService;

    private final Object startLock = new Object();
    private final Object lifecycleLock = new Object();

    private boolean started;
    private boolean shuttingDown;
    private StorageBackend storage;
    private volatile String modulesSummary = "loading";
    private volatile String storageSummary = "initializing";
    private volatile List<ModuleMetadata> modules = List.of();

    public CoreRuntime(Logger logger,
                       Path dataDirectory,
                       Supplier<InputStream> defaultConfigSupplier,
                       Class<?> metadataAnchor,
                       PaperPlatformInfo platform,
                       Map<String, IntegrationState> integrations,
                       String coreVersion) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory")
                .toAbsolutePath().normalize();
        Objects.requireNonNull(defaultConfigSupplier, "defaultConfigSupplier");
        this.metadataAnchor = Objects.requireNonNull(metadataAnchor, "metadataAnchor");
        this.platform = Objects.requireNonNull(platform, "platform");
        this.integrations = Collections.unmodifiableMap(
                new LinkedHashMap<>(Objects.requireNonNull(integrations, "integrations")));
        this.coreVersion = Objects.requireNonNull(coreVersion, "coreVersion");
        this.services = new SimpleServiceRegistry();
        this.events = new SimpleEventBus(error ->
                logger.log(Level.WARNING, "Nexus event listener failed", error));
        this.api = new CoreNexusApi(coreVersion, services, events);
        this.ioExecutor = new BoundedSerialExecutor("Nexus-Core-IO");
        this.configService = new ConfigService(ioExecutor, this.dataDirectory, defaultConfigSupplier);
    }

    /** Public API facade implemented by this runtime. */
    public NexusApi api() {
        return api;
    }

    /** Starts asynchronous metadata and configuration loading. Idempotent. */
    public void start() {
        synchronized (startLock) {
            if (started) {
                return;
            }
            started = true;
        }
        ioExecutor.submit("load bundled module metadata",
                        () -> CoreModuleCatalog.loadBundled(
                                metadataAnchor, SemanticVersion.parse(NexusApi.API_VERSION)))
                .whenComplete(this::completeModuleLoad);
        configService.loadInitial().whenComplete(this::completeInitialConfig);
    }

    /** Returns a fresh status snapshot formatted as plain text lines. */
    public List<String> statusLines() {
        StatusInfo info = new StatusInfo(
                coreVersion,
                NexusApi.API_VERSION,
                platform,
                modulesSummary,
                storageSummary,
                integrations);
        return StatusFormatter.format(info);
    }

    /** Loaded module metadata snapshot for diagnostics and tests. */
    public List<ModuleMetadata> modules() {
        return modules;
    }

    private void completeModuleLoad(CoreModuleCatalog catalog, Throwable error) {
        if (error != null) {
            String summary = "unavailable (" + summarize(error) + ")";
            synchronized (lifecycleLock) {
                if (shuttingDown) {
                    return;
                }
                modulesSummary = summary;
            }
            logger.log(Level.WARNING, "Failed to load bundled module metadata", unwrap(error));
            return;
        }
        Objects.requireNonNull(catalog, "catalog");
        modules = catalog.modules();
        String summary;
        if (catalog.valid()) {
            String names = catalog.modules().stream()
                    .map(module -> module.id() + " " + module.version())
                    .collect(Collectors.joining(", "));
            summary = (names.isEmpty() ? "none" : names) + "; metadata valid";
        } else {
            summary = "invalid (" + String.join("; ", catalog.errors()) + ")";
        }
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                return;
            }
            modulesSummary = summary;
        }
        if (catalog.valid()) {
            logger.info("Nexus module metadata loaded: " + summary);
        } else {
            logger.warning("Nexus module metadata validation failed: " + summary);
        }
    }

    private void completeInitialConfig(CoreConfig config, Throwable error) {
        if (error != null) {
            String summary = "unavailable (config: " + summarize(error) + ")";
            synchronized (lifecycleLock) {
                if (shuttingDown) {
                    return;
                }
                storageSummary = summary;
            }
            logger.log(Level.WARNING, "Nexus configuration failed to load; storage is disabled", unwrap(error));
            return;
        }
        Objects.requireNonNull(config, "config");
        StorageBackend created;
        Path databasePath;
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                return;
            }
            databasePath = dataDirectory.resolve(config.sqliteFile()).normalize();
            if (!databasePath.startsWith(dataDirectory)) {
                storageSummary = "unavailable (sqlite path escapes data directory)";
                logger.warning("Resolved SQLite path is outside the data directory; storage is disabled");
                return;
            }
            created = new SqliteStorage(databasePath);
            storage = created;
        }
        logger.info("Nexus configuration loaded; initializing SQLite storage at " + databasePath);
        created.initialize().whenComplete((ignored, initError) ->
                completeStorageInitialization(created, initError));
    }

    private void completeStorageInitialization(StorageBackend initialized, Throwable error) {
        if (error != null) {
            String summary = "unavailable (sqlite: " + summarize(error) + ")";
            synchronized (lifecycleLock) {
                if (shuttingDown) {
                    return;
                }
                storageSummary = summary;
            }
            logger.log(Level.WARNING, "Nexus SQLite storage initialization failed", unwrap(error));
            return;
        }
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                return;
            }
            storageSummary = "sqlite ready (schema v" + SqliteStorage.SCHEMA_VERSION + ")";
        }
        logger.info("Nexus SQLite storage is ready (schema v" + SqliteStorage.SCHEMA_VERSION + ")");
    }

    /**
     * Stops services and closes executors and storage with bounded waits.
     * Idempotent. Must be called on the server thread during plugin disable.
     */
    public void stop() {
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                return;
            }
            shuttingDown = true;
        }
        events.close();
        services.close();
        configService.close();
        boolean ioClosed = ioExecutor.close(CONFIG_CLOSE_TIMEOUT);
        StorageBackend storageToClose;
        synchronized (lifecycleLock) {
            storageToClose = storage;
            storage = null;
            storageSummary = "shut down";
        }
        boolean storageClosed = true;
        if (storageToClose != null) {
            storageClosed = storageToClose.close(STORAGE_CLOSE_TIMEOUT);
        }
        if (!ioClosed || !storageClosed) {
            logger.warning("NexusCore shutdown reached a bounded timeout; some worker threads did not stop cleanly");
        } else {
            logger.info("NexusCore runtime stopped cleanly");
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String summarize(Throwable error) {
        Throwable cause = unwrap(error);
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            message = cause.getClass().getSimpleName();
        }
        String singleLine = message.replaceAll("\\s+", " ").trim();
        if (singleLine.length() > 200) {
            singleLine = singleLine.substring(0, 197) + "...";
        }
        return singleLine;
    }
}
