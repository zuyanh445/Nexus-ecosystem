# Coding Standards

**Status: Approved baseline.**

Prefer cohesive classes, explicit dependencies, constructor injection and immutable value objects. Avoid mutable global state and service-locator sprawl. Validate external/config input and use stable namespaced IDs.

Pin Java, Paper and dependency versions; avoid dynamic versions. Use supported Paper APIs and correct scheduler semantics. Avoid NMS/reflection without an ADR. Never block the main thread on I/O. Track and clean up listeners, tasks and resources.

Failed config reload retains last-known-good state. Document API thread-safety/lifecycle requirements and breaking changes. Bound loops, recursion, target selection and scheduled work. Never execute arbitrary scripts from config. Measure before optimizing.
