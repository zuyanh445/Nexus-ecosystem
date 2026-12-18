package io.github.zuyanh445.nexus.core.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void initializeCreatesSchemaAndPassesSmokeCheck() throws Exception {
        Path databaseFile = tempDir.resolve("data/nexus.db");
        SqliteStorage storage = new SqliteStorage(databaseFile);
        try {
            CompletableFuture<Void> init = storage.initialize();
            assertSame(init, storage.initialize());
            init.get(5, TimeUnit.SECONDS);
            assertTrue(storage.isReady());
            assertTrue(storage.ping().get(5, TimeUnit.SECONDS));
            assertEquals(SqliteStorage.SCHEMA_VERSION, storage.schemaVersion().get(5, TimeUnit.SECONDS));
            assertNull(storage.failure());
            assertTrue(Files.exists(databaseFile));
        } finally {
            assertTrue(storage.close(Duration.ofSeconds(5)));
        }
    }

    @Test
    void immediateInitializationAfterConstructionSucceeds() throws Exception {
        for (int i = 0; i < 5; i++) {
            Path databaseFile = tempDir.resolve("immediate-" + i + "/nexus.db");
            SqliteStorage storage = new SqliteStorage(databaseFile);
            try {
                storage.initialize().get(5, TimeUnit.SECONDS);
                assertTrue(storage.isReady());
                assertTrue(storage.ping().get(5, TimeUnit.SECONDS));
            } finally {
                assertTrue(storage.close(Duration.ofSeconds(5)));
            }
        }
    }

    @Test
    void reopenPreservesSchemaVersionAndSingleVersionRow() throws Exception {
        Path databaseFile = tempDir.resolve("data/nexus.db");
        SqliteStorage first = new SqliteStorage(databaseFile);
        try {
            first.initialize().get(5, TimeUnit.SECONDS);
        } finally {
            assertTrue(first.close(Duration.ofSeconds(5)));
        }

        SqliteStorage second = new SqliteStorage(databaseFile);
        try {
            second.initialize().get(5, TimeUnit.SECONDS);
            assertEquals(SqliteStorage.SCHEMA_VERSION, second.schemaVersion().get(5, TimeUnit.SECONDS));
            int rows = second.execute("count schema rows", connection -> {
                try (Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM nexus_schema_version")) {
                    result.next();
                    return result.getInt(1);
                }
            }).get(5, TimeUnit.SECONDS);
            assertEquals(1, rows);
        } finally {
            assertTrue(second.close(Duration.ofSeconds(5)));
        }
    }

    @Test
    void closeRejectsNewOperationsAndIsIdempotent() throws Exception {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"));
        storage.initialize().get(5, TimeUnit.SECONDS);
        assertTrue(storage.close(Duration.ofSeconds(5)));
        assertFalse(storage.isReady());

        CompletableFuture<Boolean> ping = storage.ping();
        assertTrue(ping.isCompletedExceptionally());
        ExecutionException failure = assertThrows(ExecutionException.class, () -> ping.get(1, TimeUnit.SECONDS));
        assertInstanceOf(RejectedExecutionException.class, failure.getCause());
        assertTrue(storage.close(Duration.ofSeconds(5)));
    }

    @Test
    void closeBeforeInitializeStopsWorkerAndRejectsInitialize() throws Exception {
        Path databaseFile = tempDir.resolve("data/nexus.db");
        SqliteStorage storage = new SqliteStorage(databaseFile);
        assertTrue(storage.close(Duration.ofSeconds(1)));
        assertFalse(storage.isReady());
        assertFalse(Files.exists(databaseFile));

        CompletableFuture<Void> init = storage.initialize();
        assertTrue(init.isCompletedExceptionally());
        ExecutionException failure = assertThrows(ExecutionException.class, () -> init.get(1, TimeUnit.SECONDS));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertTrue(storage.close(Duration.ofSeconds(1)));
    }

    @Test
    void operationsBeforeInitializeAreRejected() {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"));
        try {
            assertTrue(storage.ping().isCompletedExceptionally());
            assertTrue(storage.schemaVersion().isCompletedExceptionally());
        } finally {
            assertTrue(storage.close(Duration.ofSeconds(1)));
        }
    }

    @Test
    void connectionOpenFailureCompletesInitializationFutureExceptionally() throws Exception {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"), 2, path -> {
            throw new SQLException("open failed for test");
        });
        CompletableFuture<Void> init = storage.initialize();
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> init.get(5, TimeUnit.SECONDS));
        assertInstanceOf(SQLException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("open failed for test"));
        assertFalse(storage.isReady());
        assertNotNull(storage.failure());
        assertSame(init, storage.initialize());
        assertTrue(init.isCompletedExceptionally());
        assertTrue(storage.ping().isCompletedExceptionally());
        assertTrue(storage.close(Duration.ofSeconds(1)));
    }

    @Test
    void unusableDatabasePathFailsInitializationWithoutHanging() throws Exception {
        Path blocker = tempDir.resolve("not-a-directory");
        Files.writeString(blocker, "file blocks directory creation");
        SqliteStorage storage = new SqliteStorage(blocker.resolve("nexus.db"));
        CompletableFuture<Void> init = storage.initialize();
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> init.get(5, TimeUnit.SECONDS));
        assertNotNull(failure.getCause());
        assertFalse(storage.isReady());
        assertNotNull(storage.failure());
        assertTrue(storage.close(Duration.ofSeconds(1)));
    }

    @Test
    void shutdownRacingWithInitializationFailsInitializationAndStopsWorker() throws Exception {
        Path databaseFile = tempDir.resolve("data/nexus.db");
        CountDownLatch openStarted = new CountDownLatch(1);
        CountDownLatch releaseOpen = new CountDownLatch(1);
        SqliteStorage storage = new SqliteStorage(databaseFile, 2, path -> {
            openStarted.countDown();
            if (!releaseOpen.await(5, TimeUnit.SECONDS)) {
                throw new SQLException("release timeout");
            }
            throw new SQLException("open completed after close race");
        });
        CompletableFuture<Void> init = storage.initialize();
        assertTrue(openStarted.await(2, TimeUnit.SECONDS));

        long start = System.nanoTime();
        boolean closed;
        try {
            closed = storage.close(Duration.ofMillis(150));
        } finally {
            releaseOpen.countDown();
        }
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(closed);
        assertTrue(elapsedMillis < 2000, "close took " + elapsedMillis + " ms");
        assertTrue(init.isCompletedExceptionally());
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> init.get(1, TimeUnit.SECONDS));
        assertInstanceOf(RejectedExecutionException.class, failure.getCause());
        assertFalse(storage.isReady());
        assertTrue(storage.close(Duration.ofSeconds(1)));
    }

    @Test
    void closeDrainsQueuedWorkWithinTimeout() throws Exception {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"));
        storage.initialize().get(5, TimeUnit.SECONDS);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger secondRan = new AtomicInteger();
        try {
            CompletableFuture<Integer> first = storage.execute("first", connection -> {
                started.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new SQLException("release timeout");
                }
                return 1;
            });
            CompletableFuture<Integer> second = storage.execute("second", connection -> {
                secondRan.incrementAndGet();
                return 2;
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Thread releaser = Thread.ofVirtual().start(() -> {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                release.countDown();
            });

            long start = System.nanoTime();
            boolean closed = storage.close(Duration.ofSeconds(5));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertTrue(closed);
            assertTrue(elapsedMillis < 3000, "close took " + elapsedMillis + " ms");
            assertEquals(1, first.get(1, TimeUnit.SECONDS));
            assertEquals(2, second.get(1, TimeUnit.SECONDS));
            assertEquals(1, secondRan.get());
            releaser.join(1000);
        } finally {
            storage.close(Duration.ofSeconds(1));
        }
    }

    @Test
    void rejectsOperationWhenQueueIsFull() throws Exception {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"), 2);
        storage.initialize().get(5, TimeUnit.SECONDS);
        CountDownLatch activeStarted = new CountDownLatch(1);
        CountDownLatch releaseActive = new CountDownLatch(1);
        try {
            CompletableFuture<Integer> active = storage.execute("active", connection -> {
                activeStarted.countDown();
                if (!releaseActive.await(5, TimeUnit.SECONDS)) {
                    throw new SQLException("release timeout");
                }
                return 1;
            });
            assertTrue(activeStarted.await(2, TimeUnit.SECONDS));
            CompletableFuture<Integer> queued1 = storage.execute("queued-1", connection -> 2);
            CompletableFuture<Integer> queued2 = storage.execute("queued-2", connection -> 3);
            CompletableFuture<Integer> rejected = storage.execute("overflow", connection -> 4);

            assertTrue(rejected.isCompletedExceptionally());
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> rejected.get(1, TimeUnit.SECONDS));
            assertInstanceOf(RejectedExecutionException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains("queue is full"));
            assertTrue(failure.getCause().getMessage().contains("capacity 2"));
            assertTrue(failure.getCause().getMessage().contains("overflow"));

            releaseActive.countDown();
            assertEquals(1, active.get(2, TimeUnit.SECONDS));
            assertEquals(2, queued1.get(2, TimeUnit.SECONDS));
            assertEquals(3, queued2.get(2, TimeUnit.SECONDS));
            assertTrue(storage.ping().get(2, TimeUnit.SECONDS));
        } finally {
            releaseActive.countDown();
            assertTrue(storage.close(Duration.ofSeconds(5)));
        }
    }

    @Test
    void closeDrainsFullQueueThroughReservedStopSlot() throws Exception {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"), 2);
        storage.initialize().get(5, TimeUnit.SECONDS);
        CountDownLatch activeStarted = new CountDownLatch(1);
        CountDownLatch releaseActive = new CountDownLatch(1);
        CompletableFuture<Integer> active = storage.execute("active", connection -> {
            activeStarted.countDown();
            if (!releaseActive.await(5, TimeUnit.SECONDS)) {
                throw new SQLException("release timeout");
            }
            return 1;
        });
        assertTrue(activeStarted.await(2, TimeUnit.SECONDS));
        CompletableFuture<Integer> queued1 = storage.execute("queued-1", connection -> 2);
        CompletableFuture<Integer> queued2 = storage.execute("queued-2", connection -> 3);
        Thread releaser = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(150);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            releaseActive.countDown();
        });
        try {
            long start = System.nanoTime();
            boolean closed = storage.close(Duration.ofSeconds(5));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertTrue(closed);
            assertTrue(elapsedMillis < 3000, "close took " + elapsedMillis + " ms");
            assertEquals(1, active.get(1, TimeUnit.SECONDS));
            assertEquals(2, queued1.get(1, TimeUnit.SECONDS));
            assertEquals(3, queued2.get(1, TimeUnit.SECONDS));
        } finally {
            releaseActive.countDown();
            storage.close(Duration.ofSeconds(1));
            releaser.join(1000);
        }
    }

    @Test
    void closeTimeoutCancelsPendingWorkAndReleasesConnection() throws Exception {
        Path databaseFile = tempDir.resolve("data/nexus.db");
        SqliteStorage storage = new SqliteStorage(databaseFile);
        storage.initialize().get(5, TimeUnit.SECONDS);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        AtomicInteger secondRan = new AtomicInteger();
        CompletableFuture<Integer> first = storage.execute("block", connection -> {
            started.countDown();
            never.await();
            return 1;
        });
        CompletableFuture<Integer> second = storage.execute("queued", connection -> {
            secondRan.incrementAndGet();
            return 2;
        });
        assertTrue(started.await(2, TimeUnit.SECONDS));

        long start = System.nanoTime();
        boolean closed = storage.close(Duration.ofMillis(150));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(closed, "worker should stop after interruption");
        assertTrue(elapsedMillis < 2000, "close took " + elapsedMillis + " ms");
        assertTrue(first.isCancelled());
        assertTrue(second.isCancelled());
        assertTrue(first.isDone());
        assertTrue(second.isDone());
        assertEquals(0, secondRan.get());
        assertFalse(storage.isReady());

        SqliteStorage reopened = new SqliteStorage(databaseFile);
        try {
            reopened.initialize().get(5, TimeUnit.SECONDS);
            assertTrue(reopened.ping().get(5, TimeUnit.SECONDS));
            assertEquals(SqliteStorage.SCHEMA_VERSION, reopened.schemaVersion().get(5, TimeUnit.SECONDS));
        } finally {
            assertTrue(reopened.close(Duration.ofSeconds(5)));
        }
    }

    @Test
    void workerTerminationCompletesAllPendingFutures() throws Exception {
        SqliteStorage storage = new SqliteStorage(tempDir.resolve("data/nexus.db"));
        storage.initialize().get(5, TimeUnit.SECONDS);
        CountDownLatch activeStarted = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        CompletableFuture<Integer> active = storage.execute("active", connection -> {
            activeStarted.countDown();
            never.await();
            return 1;
        });
        assertTrue(activeStarted.await(2, TimeUnit.SECONDS));
        CompletableFuture<Integer> queued1 = storage.execute("queued-1", connection -> 2);
        CompletableFuture<Integer> queued2 = storage.execute("queued-2", connection -> 3);

        assertTrue(storage.close(Duration.ofMillis(100)));
        for (CompletableFuture<Integer> future : List.of(active, queued1, queued2)) {
            assertTrue(future.isDone(), "pending future remained incomplete");
            assertTrue(future.isCancelled(), "pending future was not cancelled");
        }
        assertFalse(storage.isReady());
        assertTrue(storage.close(Duration.ofSeconds(1)));
    }

    @Test
    void unsupportedSchemaVersionFailsInitialization() throws Exception {
        Path databaseFile = tempDir.resolve("data/nexus.db");
        Files.createDirectories(databaseFile.getParent());
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE nexus_schema_version (
                        version INTEGER PRIMARY KEY,
                        applied_at TEXT NOT NULL
                    )
                    """);
            statement.executeUpdate(
                    "INSERT INTO nexus_schema_version (version, applied_at) VALUES (99, 'test')");
        }

        SqliteStorage storage = new SqliteStorage(databaseFile);
        try {
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> storage.initialize().get(5, TimeUnit.SECONDS));
            assertInstanceOf(SQLException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains("Unsupported database schema version 99"));
            assertFalse(storage.isReady());
            assertNotNull(storage.failure());
        } finally {
            assertTrue(storage.close(Duration.ofSeconds(5)));
        }
    }
}
