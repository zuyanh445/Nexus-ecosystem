# NexusSkills Specification

**Status: Planned.**

Purpose: reusable skill engine callable by mobs, bosses, items, players, quests and dungeon encounters.

Pipeline: Trigger → condition evaluation → target selection → execution context → registered actions → result events → cooldown/state update.

Core concepts: Trigger, Condition, Target Selector, Action, SkillContext (caster, targets, location, variables, source/cause), Cooldown and Result. Candidate actions: damage, heal, potion effect, particle, sound, projectile, teleport, summon, explosion, message, delay and sequence/chain.

Extensions register actions/triggers/conditions/selectors through public contracts. YAML definitions are versioned and validated.

Safety: no arbitrary code; bound recursion, chain depth, action/target counts, delayed tasks and execution time; validate numeric ranges; prevent runaway trigger loops; cancel work on owner/module shutdown.

MVP: register/validate a skill, invoke a trigger, evaluate conditions, select targets, execute a small action set, enforce cooldowns and test cancellation/error paths.
