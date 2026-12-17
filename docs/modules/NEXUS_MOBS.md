# NexusMobs Specification

**Status: Planned.**

Purpose: custom mob/boss definitions, spawning, behavior orchestration, phases, equipment, drops and skill integration.

Planned capabilities: namespaced definitions; vanilla base entity; attributes; spawn rules/limits/regions; equipment/drop tables; boss bars; multi-phase state machine; NexusSkills triggers; bounded AI updates; PDC identity and runtime tracking.

Boss phases require explicit state transitions with entry/active/exit behavior and protection against repeated transition loops.

MythicMobs import maps supported definitions and reports unsupported mechanics. Runtime integration uses public APIs for the tested version.

MVP: spawn configured mob, track cleanup across death/unload/removal, apply attributes/equipment, execute a skill, test a boss phase transition and produce drops.
