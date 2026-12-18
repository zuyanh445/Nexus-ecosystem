# Storage Design

**Status: Approved direction; SQLite schema v1 implemented in M0.**

## Implemented in M0
- SQLite is the only supported backend.
- Default database path: `data/nexus.db` under the NexusCore plugin data folder. The path is relative, validated and must stay inside the data folder.
- Schema version 1 creates one table:

```sql
CREATE TABLE IF NOT EXISTS nexus_schema_version (
    version INTEGER PRIMARY KEY,
    applied_at TEXT NOT NULL
);
```

- Initialization inserts one row with version `1` and an ISO-8601 `applied_at` value, then runs a `SELECT 1` smoke check.
- A database with a different schema version fails initialization with a clear error. Migrations are not implemented yet.
- One dedicated daemon worker thread owns the SQLite connection. The worker starts only when `initialize()` is called; initialization state and its future exist before the worker can fail. Startup, schema work, health checks and future database operations run off the server thread.
- The pending operation queue is bounded (default capacity 64, configurable for tests). Submissions beyond the capacity are rejected with a failed future (`RejectedExecutionException`). One extra queue slot is reserved for the close marker so a full queue can still drain on shutdown.
- A startup failure completes the initialization future exceptionally. Closing before initialization is safe. Worker termination completes any active or queued futures exceptionally or cancels them.
- Shutdown stops accepting new operations, drains queued work through a close marker with a bounded wait, then cancels remaining futures, closes the connection, interrupts the worker and waits for a short bounded grace period. Shutdown is synchronous and idempotent.

## Approved direction for later milestones
- **YAML/JSON:** authored mob, skill, item, loot, dungeon, quest and module definitions. YAML is the default human-editable format. Validate schemas, IDs and ranges before loading.
- **SQL:** player profiles/progression, quest progress, dungeon records, audit data and explicitly persistent cooldowns. SQLite is default for a single server; MySQL/MariaDB optional for multi-server.
- **Paper PDC:** namespaced metadata attached to items/entities. PDC IDs are authoritative; lore and display names are not.

Requirements: no blocking database I/O on main thread; define transactions and shutdown flush behavior; version schema migrations; bounded retries and clear outage diagnostics; backups/restore guidance; never commit secrets. Candidate config snapshots validate before atomic publication.

Initial table candidates: nexus_schema_version, nexus_players, nexus_player_stats, nexus_quests, nexus_dungeons, nexus_cooldowns, nexus_audit_logs. Add tables only for concrete features. Only `nexus_schema_version` exists in M0.
