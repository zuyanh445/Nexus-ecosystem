# Testing Strategy

**Status: Active; M0 unit tests and local Paper staging smoke test implemented.**

Layers: unit tests for pure logic/parsing/validation; module integration tests for contracts/events; Paper staging smoke tests; migration regression fixtures; performance tests for high-frequency workloads.

Required cases: invalid/missing config; missing required/optional dependencies; module enable failure and cleanup; failed reload rollback; database outage/recovery/shutdown; player disconnect; entity death/unload/removal; delayed skill cancellation; high action/target counts; shutdown with pending work.

Every task reports exact commands, passed/failed tests, tests not run, Java/Paper versions for staging and known limitations. Compilation alone is not “all tests pass”.

## M0 checks

- Unit tests: `./gradlew clean build --no-daemon --console=plain` (28 in `nexus-common`, 47 in `nexus-core`; 75 total). Coverage includes queue capacity rejection, drain of a full queue on shutdown, SQLite connection open failure, immediate initialization, close before initialization, shutdown racing initialization, and pending-future completion on worker termination.
- Build and shaded JAR: `./gradlew build --no-daemon --console=plain`.
- Staging smoke test: local disposable Paper 26.3-277 server bound to `127.0.0.1:25599`; verify startup, `nexus status`, clean stop, config file and SQLite database creation.
- Not covered in M0: real player command execution, cross-plugin classloading with a gameplay module, MySQL, and production deployment.
