# Configuration Migration Specification

**Status: Planned.**

Pipeline: discover source files → parse → validate → normalize to intermediate representation → map fields → validate Nexus schema → write output → produce report.

Safety: read-only source access by default; separate output directory; never overwrite originals; deterministic output; record source path/plugin version; dry-run mode; no silent approximation; validate output using runtime schema.

Classifications: Converted, Partially converted, Unsupported, Invalid. A GUI may be considered after a stable CLI and schema exist.
