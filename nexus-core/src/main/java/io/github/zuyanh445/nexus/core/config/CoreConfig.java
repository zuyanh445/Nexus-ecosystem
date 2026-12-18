package io.github.zuyanh445.nexus.core.config;

import java.util.Objects;

/** Immutable, validated NexusCore M0 configuration. */
public record CoreConfig(Storage storage, Diagnostics diagnostics) {

    public static final String SQLITE_TYPE = "sqlite";

    public CoreConfig {
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /** Returns the validated relative SQLite file path using forward slashes. */
    public String sqliteFile() {
        return storage.sqlite().file();
    }

    public record Storage(String type, Sqlite sqlite) {
        public Storage {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(sqlite, "sqlite");
        }
    }

    public record Sqlite(String file) {
        public Sqlite {
            Objects.requireNonNull(file, "file");
        }
    }

    public record Diagnostics(boolean debug) {
    }
}
