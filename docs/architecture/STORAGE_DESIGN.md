# Storage Design

**Status: Approved direction; schema pending.**

- **YAML/JSON:** authored mob, skill, item, loot, dungeon, quest and module definitions. YAML is the default human-editable format. Validate schemas, IDs and ranges before loading.
- **SQL:** player profiles/progression, quest progress, dungeon records, audit data and explicitly persistent cooldowns. SQLite is default for a single server; MySQL/MariaDB optional for multi-server.
- **Paper PDC:** namespaced metadata attached to items/entities. PDC IDs are authoritative; lore and display names are not.

Requirements: no blocking database I/O on main thread; define transactions and shutdown flush behavior; version schema migrations; bounded retries and clear outage diagnostics; backups/restore guidance; never commit secrets. Candidate config snapshots validate before atomic publication.

Initial table candidates: nexus_schema_version, nexus_players, nexus_player_stats, nexus_quests, nexus_dungeons, nexus_cooldowns, nexus_audit_logs. Add tables only for concrete features.
