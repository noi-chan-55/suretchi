# kotlinx.serialization and Room ship their own consumer rules.
# Keep wire-protocol classes' names stable for easier debugging of crash reports.
-keepnames class io.github.surechigai.protocol.** { *; }
