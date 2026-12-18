package io.github.zuyanh445.nexus.core.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Single-connection SQLite storage using one dedicated worker thread.
 *
 * <p>The worker thread owns database work and lifecycle. It starts only when
 * {@link #initialize()} is called, after the initialization state and future
 * are established. The pending operation queue has an explicit capacity.
 * Submissions beyond the capacity are rejected with a failed future. Close
 * stops accepting operations and drains already queued work through a close
 * marker with a bounded wait. If the wait expires, queued futures are
 * cancelled, the active future is cancelled, the worker is interrupted and the
 * connection is closed to abort an active database call. A short bounded grace
 * wait follows. This method is synchronous, not a fire-and-forget shutdown.</p>
 */
public final class SqliteStorage implements StorageBackend {

    public static final String TYPE = "sqlite";
    public static final int SCHEMA_VERSION = 1;
    public static final int DEFAULT_MAX_QUEUED_TASKS = 64;
    private static final Duration FORCE_GRACE = Duration.ofMillis(200);

    private static final String CREATE_SCHEMA_TABLE = """
            CREATE TABLE IF NOT EXISTS nexus_schema_version (
                version INTEGER PRIMARY KEY,
                applied_at TEXT NOT NULL
            )
            """;
    private static final Task<?> STOP = new Task<>("stop", null);

    private final Path databaseFile;
    private final int maxQueuedTasks;
    private final ConnectionOpener connectionOpener;
    private final Object gate = new Object();
    private final Object closeLock = new Object();
    private final Object connectionLock = new Object();
    private final BlockingQueue<Task<?>> queue;
    private final CountDownLatch terminated = new CountDownLatch(1);
    private final Thread worker;

    private State state = State.NEW;
    private boolean accepting;
    private boolean closeStarted;
    private boolean workerStarted;
    private CompletableFuture<Void> initFuture;
    private volatile Task<?> activeTask;
    private volatile Throwable failure;
    private Connection connection;
    private boolean forceCloseRequested;

    public SqliteStorage(Path databaseFile) {
        this(databaseFile, DEFAULT_MAX_QUEUED_TASKS, SqliteStorage::openDefaultConnection);
    }

    SqliteStorage(Path databaseFile, int maxQueuedTasks) {
        this(databaseFile, maxQueuedTasks, SqliteStorage::openDefaultConnection);
    }

    SqliteStorage(Path databaseFile, int maxQueuedTasks, ConnectionOpener connectionOpener) {
        this.databaseFile = Objects.requireNonNull(databaseFile, "databaseFile")
                .toAbsolutePath().normalize();
        if (maxQueuedTasks < 1) {
            throw new IllegalArgumentException("maxQueuedTasks must be at least 1");
        }
        this.maxQueuedTasks = maxQueuedTasks;
        this.connectionOpener = Objects.requireNonNull(connectionOpener, "connectionOpener");
        // One extra slot is reserved for the close marker so a full queue can still shut down.
        this.queue = new LinkedBlockingQueue<>(maxQueuedTasks + 1);
        worker = new Thread(this::runWorker, "Nexus-SQLite");
        worker.setDaemon(true);
    }

    @Override
    public String type() {
        return TYPE;
    }

    /**
     * Starts the worker and initializes the database connection and schema.
     *
     * <p>Repeated calls return the same future. The initialization state and
     * future are created before the worker starts, so startup failures always
     * complete this future exceptionally.</p>
     */
    @Override
    public CompletableFuture<Void> initialize() {
        synchronized (gate) {
            if (initFuture != null) {
                return initFuture;
            }
            if (state != State.NEW || closeStarted) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("Storage cannot initialize from state " + state));
            }
            state = State.INITIALIZING;
            initFuture = new CompletableFuture<>();
            workerStarted = true;
            try {
                worker.start();
            } catch (Throwable error) {
                state = State.FAILED;
                failure = error;
                accepting = false;
                initFuture.completeExceptionally(error);
                terminated.countDown();
            }
            return initFuture;
        }
    }

    @Override
    public CompletableFuture<Boolean> ping() {
        return execute("ping", connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT 1")) {
                return result.next() && result.getInt(1) == 1;
            }
        });
    }

    @Override
    public CompletableFuture<Integer> schemaVersion() {
        return execute("schema version", SqliteStorage::readCurrentSchemaVersion);
    }

    /**
     * Submits database work to the single worker.
     *
     * <p>Internal M0 helper used by health checks and tests. New work is
     * rejected after close starts, before initialization succeeds or when the
     * pending queue is full.</p>
     */
    <T> CompletableFuture<T> execute(String description, SqlWork<T> work) {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(work, "work");
        synchronized (gate) {
            if (state != State.READY || !accepting || closeStarted) {
                return CompletableFuture.failedFuture(new RejectedExecutionException(
                        "Storage is not accepting operations (state " + state + "): " + description));
            }
            if (queue.size() >= maxQueuedTasks) {
                return CompletableFuture.failedFuture(new RejectedExecutionException(
                        "Storage queue is full (capacity " + maxQueuedTasks
                                + "); rejected operation: " + description));
            }
            Task<T> task = new Task<>(description, work);
            queue.add(task);
            return task.future;
        }
    }

    @Override
    public boolean isReady() {
        synchronized (gate) {
            return state == State.READY && accepting;
        }
    }

    @Override
    public Throwable failure() {
        return failure;
    }

    @Override
    public boolean close(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        synchronized (closeLock) {
            synchronized (gate) {
                if (!closeStarted) {
                    closeStarted = true;
                    accepting = false;
                    if (state == State.NEW) {
                        state = State.CLOSING;
                        terminated.countDown();
                    } else if (state == State.INITIALIZING) {
                        state = State.CLOSING;
                        if (initFuture != null) {
                            initFuture.completeExceptionally(new RejectedExecutionException(
                                    "Storage closed before initialization completed"));
                        }
                        queue.add(STOP);
                    } else if (state == State.READY) {
                        state = State.CLOSING;
                        queue.add(STOP);
                    }
                }
            }
            boolean interrupted = awaitTermination(timeout);
            if (terminated.getCount() == 0) {
                return true;
            }

            List<Task<?>> cancelled = new ArrayList<>();
            boolean reAddStop = false;
            synchronized (gate) {
                Task<?> task;
                while ((task = queue.poll()) != null) {
                    if (task == STOP) {
                        reAddStop = true;
                    } else {
                        cancelled.add(task);
                    }
                }
                if (reAddStop) {
                    queue.add(STOP);
                }
            }
            for (Task<?> task : cancelled) {
                task.future.cancel(false);
            }
            Task<?> active = activeTask;
            if (active != null) {
                active.future.cancel(false);
            }
            forceCloseConnection();
            worker.interrupt();
            boolean graceInterrupted = awaitTermination(FORCE_GRACE);
            if (interrupted || graceInterrupted) {
                Thread.currentThread().interrupt();
            }
            return terminated.getCount() == 0;
        }
    }

    private void runWorker() {
        Connection opened = null;
        try {
            synchronized (gate) {
                if (state != State.INITIALIZING || closeStarted) {
                    return;
                }
            }
            opened = connectionOpener.open(databaseFile);
            synchronized (connectionLock) {
                if (forceCloseRequested) {
                    closeQuietly(opened);
                    opened = null;
                    return;
                }
                connection = opened;
            }
            try {
                initializeSchema(opened);
            } catch (Throwable error) {
                recordFailure(error);
                completeInitializationFailure(error);
                return;
            }
            boolean becameReady = false;
            synchronized (gate) {
                if (state == State.INITIALIZING && !closeStarted) {
                    state = State.READY;
                    accepting = true;
                    becameReady = true;
                }
            }
            if (!becameReady) {
                completeInitializationFailure(new RejectedExecutionException(
                        "Storage closed before initialization completed"));
                return;
            }
            initFuture.complete(null);
            while (true) {
                Task<?> task = queue.take();
                if (task == STOP) {
                    break;
                }
                if (task.future.isCancelled()) {
                    continue;
                }
                activeTask = task;
                try {
                    executeTask(opened, task);
                } finally {
                    activeTask = null;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            completeInitializationFailure(new RejectedExecutionException(
                    "Storage worker interrupted before initialization completed"));
        } catch (Throwable error) {
            recordFailure(error);
            completeInitializationFailure(error);
        } finally {
            Task<?> active = activeTask;
            activeTask = null;
            if (active != null && !active.future.isDone()) {
                active.future.completeExceptionally(new RejectedExecutionException(
                        "Storage worker terminated before task completed: " + active.description));
            }
            completeInitializationFailure(new RejectedExecutionException(
                    "Storage worker terminated before initialization completed"));
            Connection toClose;
            synchronized (connectionLock) {
                toClose = connection;
                connection = null;
            }
            if (toClose != null) {
                closeQuietly(toClose);
            }
            failRemaining();
            terminated.countDown();
        }
    }

    private <T> void executeTask(Connection openConnection, Task<T> task) {
        try {
            T result = task.work.execute(openConnection);
            task.future.complete(result);
        } catch (Throwable error) {
            task.future.completeExceptionally(error);
        }
    }

    private static Connection openDefaultConnection(Path databaseFile) throws Exception {
        Path parent = databaseFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Class.forName("org.sqlite.JDBC");
        Connection opened = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
        try (Statement statement = opened.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 5000");
        } catch (Throwable error) {
            closeQuietly(opened);
            throw error;
        }
        return opened;
    }

    private Void initializeSchema(Connection openConnection) throws SQLException {
        try (Statement statement = openConnection.createStatement()) {
            statement.executeUpdate(CREATE_SCHEMA_TABLE);
        }
        CountAndVersion countAndVersion = readCountAndVersion(openConnection);
        if (countAndVersion.count() == 0) {
            try (PreparedStatement insert = openConnection.prepareStatement(
                    "INSERT INTO nexus_schema_version (version, applied_at) VALUES (?, ?)")) {
                insert.setInt(1, SCHEMA_VERSION);
                insert.setString(2, Instant.now().toString());
                insert.executeUpdate();
            }
        } else if (countAndVersion.maxVersion() != SCHEMA_VERSION) {
            throw new SQLException("Unsupported database schema version "
                    + countAndVersion.maxVersion() + " (supported: " + SCHEMA_VERSION + ")");
        }

        try (Statement statement = openConnection.createStatement();
             ResultSet result = statement.executeQuery("SELECT 1")) {
            if (!result.next() || result.getInt(1) != 1) {
                throw new SQLException("SQLite smoke check failed");
            }
        }
        int version = readCurrentSchemaVersion(openConnection);
        if (version != SCHEMA_VERSION) {
            throw new SQLException("SQLite schema version check failed: " + version);
        }
        return null;
    }

    private static int readCurrentSchemaVersion(Connection connection) throws SQLException {
        CountAndVersion result = readCountAndVersion(connection);
        if (result.count() == 0) {
            throw new SQLException("nexus_schema_version table is empty");
        }
        return result.maxVersion();
    }

    private static CountAndVersion readCountAndVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*), COALESCE(MAX(version), 0) FROM nexus_schema_version")) {
            if (!result.next()) {
                return new CountAndVersion(0, 0);
            }
            return new CountAndVersion(result.getInt(1), result.getInt(2));
        }
    }

    private void completeInitializationFailure(Throwable error) {
        CompletableFuture<Void> future;
        synchronized (gate) {
            future = initFuture;
        }
        if (future != null) {
            future.completeExceptionally(error);
        }
    }

    private void failRemaining() {
        List<Task<?>> remaining = new ArrayList<>();
        synchronized (gate) {
            Task<?> task;
            while ((task = queue.poll()) != null) {
                if (task != STOP) {
                    remaining.add(task);
                }
            }
        }
        Throwable cause = failure;
        for (Task<?> task : remaining) {
            RejectedExecutionException rejection = new RejectedExecutionException(
                    "Storage worker terminated before task ran: " + task.description);
            if (cause != null) {
                rejection.initCause(cause);
            }
            task.future.completeExceptionally(rejection);
        }
    }

    private void recordFailure(Throwable error) {
        Objects.requireNonNull(error, "error");
        failure = error;
        synchronized (gate) {
            if (state == State.INITIALIZING || state == State.READY) {
                state = State.FAILED;
            }
            accepting = false;
        }
    }

    private void forceCloseConnection() {
        Connection toClose;
        synchronized (connectionLock) {
            forceCloseRequested = true;
            toClose = connection;
        }
        if (toClose != null) {
            closeQuietly(toClose);
        }
    }

    private boolean awaitTermination(Duration timeout) {
        long nanos;
        try {
            nanos = timeout.toNanos();
        } catch (ArithmeticException overflow) {
            nanos = Long.MAX_VALUE;
        }
        try {
            terminated.await(nanos, TimeUnit.NANOSECONDS);
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    private static void closeQuietly(Connection closeable) {
        try {
            closeable.close();
        } catch (SQLException ignored) {
            // Closing during shutdown must continue to release other resources.
        }
    }

    /** Package-private database work executed on the storage worker thread. */
    @FunctionalInterface
    interface SqlWork<T> {
        T execute(Connection connection) throws Exception;
    }

    /** Package-private connection opener used by lifecycle tests. */
    @FunctionalInterface
    interface ConnectionOpener {
        Connection open(Path databaseFile) throws Exception;
    }

    private enum State {
        NEW,
        INITIALIZING,
        READY,
        CLOSING,
        FAILED
    }

    private record CountAndVersion(int count, int maxVersion) {
    }

    private static final class Task<T> {
        private final String description;
        private final SqlWork<T> work;
        private final CompletableFuture<T> future;

        private Task(String description, SqlWork<T> work, CompletableFuture<T> future) {
            this.description = description;
            this.work = work;
            this.future = future;
        }

        private Task(String description, SqlWork<T> work) {
            this(description, work, new CompletableFuture<>());
        }
    }
}
