# Resolve offline mutation conflicts explicitly

Status: accepted

When an event or task changed offline also changes on the server before reconnection, retain the local mutation and present the conflict for explicit resolution rather than silently choosing the server or local version. This prioritizes protecting offline work and making concurrent edits visible over automatic, potentially lossy resolution.

Online writes and queued replay must be serialized per entity type. SSE and pull updates, including redacted event projections, must not replace dirty local rows; a pending mutation is marked clean only after the server acknowledges it. Real version conflicts remain pending until the user explicitly chooses which version to keep.
