# Compile-time dependency jars (not committed)

The mod is compiled against these third-party jars. Their licenses do not allow
redistribution (Waystones is All Rights Reserved, Sable uses PolyForm Shield, ...),
so they are not part of this repository. Download them yourself and put them in this
folder with exactly these names:

| File name | Mod | Version | Where to get it |
| --- | --- | --- | --- |
| `waystones.jar` | Waystones (NeoForge) | 21.1.40 | CurseForge / Modrinth, search "Waystones" (NeoForge 1.21.1) |
| `balm.jar` | Balm | 21.0.58 | CurseForge / Modrinth, search "Balm" (NeoForge 1.21.1) |
| `sable.jar` | Sable | 2.0.5 | prerequisite of Create Aeronautics |
| `ponder.jar` | Ponder (Catnip) | 1.0.82+mc1.21.1 | inside `create-1.21.1-*.jar` under `META-INF/jarjar/` |
| `sable-companion.jar` | Sable Companion | 1.6.0 | inside `sable-neoforge-*.jar` under `META-INF/jarjar/` |

Notes:

- `ponder.jar` and `sable-companion.jar` are "jar-in-jar" libraries. Open the parent jar
  with 7-Zip (or rename it to `.zip`), go to `META-INF/jarjar/`, copy the nested jar out
  and rename it as listed above.
- Then run `gradlew build` (or `gradle build` with Gradle 8.11+) in the project root.
- The jars are `compileOnly` dependencies: they are not bundled into the built mod.