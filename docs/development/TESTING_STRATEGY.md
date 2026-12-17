# Testing Strategy

**Status: Planned test policy.**

Layers: unit tests for pure logic/parsing/validation; module integration tests for contracts/events; Paper staging smoke tests; migration regression fixtures; performance tests for high-frequency workloads.

Required cases: invalid/missing config; missing required/optional dependencies; module enable failure and cleanup; failed reload rollback; database outage/recovery/shutdown; player disconnect; entity death/unload/removal; delayed skill cancellation; high action/target counts; shutdown with pending work.

Every task reports exact commands, passed/failed tests, tests not run, Java/Paper versions for staging and known limitations. Compilation alone is not “all tests pass”.
