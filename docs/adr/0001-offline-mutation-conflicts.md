# Resolve offline mutation conflicts explicitly

Status: accepted

When an event or task changed offline also changes on the server before reconnection, retain the local mutation and present the conflict for explicit resolution rather than silently choosing the server or local version. This prioritizes protecting offline work and making concurrent edits visible over automatic, potentially lossy resolution.
