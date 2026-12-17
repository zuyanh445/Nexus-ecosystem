# Dependency Graph

**Status: Proposed dependency direction.**

Foundation: nexus-api → shared contracts; nexus-common → Paper-independent types/utilities; nexus-paper → Paper adapters; nexus-core → lifecycle and shared services.

Initial gameplay modules:
- NexusSkills → Nexus API/Core.
- NexusCombat → Nexus API/Core.
- NexusMobs → Nexus API/Core; optional Skills and Combat contracts.
- NexusItems → Nexus API/Core; optional Skills and Combat contracts.

Expansion:
- NexusEnchant → Items contracts.
- NexusRPG → Combat/player profile contracts.
- NexusDungeons → Mobs, party and instance contracts.
- NexusQuest → player progression/events.
- NexusHUD → read-only state/events.
- NexusModels → model-provider abstraction and optional ModelEngine adapter.

Rules: no circular dependencies; justify compile-time dependencies; prefer public contracts/events; keep integrations optional; Nexus must not require MythicMobs/MMOItems. Conceptual arrows do not automatically imply Gradle project dependencies.
