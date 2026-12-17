# Compatibility Strategy

**Status: Approved goal; exact coverage pending version testing.**

“Full compatibility” means broad practical interoperability and migration coverage, not a promise to reproduce every undocumented mechanic.

Mechanisms: runtime adapters using supported public APIs/events; config migrators mapping known source fields into Nexus definitions; public Nexus APIs for other plugins and scripting integrations.

Nexus must run without MythicMobs/MMOItems/MythicLib. Adapters are optional and isolated. Do not rely on private implementation classes/reflection by default. Verify licenses and redistribution rights. Never silently discard unsupported fields.

Maintain a matrix per external plugin/version: tested version, integration mechanism, supported/partial/unsupported features, fixtures and last verification date. During coexistence, only one system should own a given boss, item behavior or damage path.
