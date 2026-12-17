# NexusCombat Specification

**Status: Planned.**

Purpose: centralize damage calculation so mobs, items, skills and RPG modules share consistent rules.

Planned pipeline: damage request → validation → source/target context → modifiers → mitigation/resistance → final result → application through supported Paper APIs → combat events.

Candidate features: physical/elemental types, critical chance/multiplier, armor/resistance/penetration, source attribution, scaling/caps and debug traces.

Define modifier ordering and stacking explicitly. Distinguish requested, calculated and actually applied damage. Prevent double application and test invulnerability-frame/Paper event interactions.

MVP: deterministic pure damage calculator with unit tests for modifier order, caps, invalid values, cancellation and source attribution, followed by staging integration.
