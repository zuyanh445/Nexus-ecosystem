# MythicMobs Compatibility

**Status: Planned; inventory and version verification required.**

Objectives: import supported mob/skill definitions, detect existing entities through supported APIs, allow staged coexistence and report unsupported mechanics.

Inventory mob types/attributes, equipment/drops, spawn rules, skills/triggers/targeters/conditions, boss bars/phases, variables/placeholders and external dependencies.

Migrator reads source files and writes converted output elsewhere. Never overwrite source configs. Classify each result as converted, partially converted, unsupported or invalid, with reasons.

Runtime integration must use documented public API/events for the exact targeted MythicMobs version. Do not guess API names. Build fixture tests before claiming compatibility.
