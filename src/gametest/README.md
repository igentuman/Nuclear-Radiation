# Nuclear Radiation - GameTest smoke suite

These tests run inside a real headless game server. They check that the mod's features work end to end: data loading, the radiation simulation, protection, medicine, recipes and the KubeJS plugin.

```bash
./gradlew runGameTestServer                                    # everything
./gradlew runGameTestServer -Pgametests='nr_gametest:kubejs/*' # one group
./gradlew runGameTestServer -Pgametests='nr_gametest:world/hazmat_armor_reduces_dose'
```

- The exit code is the number of failed required tests. A JUnit XML report is written to `build/reports/gametest/nr-gametest.xml`.
- A summary of failed tests (`- nr_gametest:...: <message>`) is printed at the end of the log.
- The run uses its own game directory, `run-gametest/`, which is git-ignored. The world is recreated on every run. Before each run, `prepareGameTestKubeJS` syncs the KubeJS fixtures from `src/gametest/kubejs/` into `run-gametest/kubejs/`.

## Layout

| Path | What |
|---|---|
| `java/.../NRGameTests.java` | Test-only mod `nr_gametest` that registers the test functions and instances. |
| `java/.../RadiationSandbox.java` | Test environment that wipes all radiation world sources before and after its batch. |
| `java/.../CoreTests.java` | `core/*`: registries, datapack loading, shielding tiers, armor, the smithing upgrade, stage thresholds, medicine, lungs, `/nr`, stage effects, mutation. |
| `java/.../WorldRadiationTests.java` | `world/*`: live simulation. Covers background dose, the creative source, inverse-square falloff, source removal, wall shielding, hazmat, the protection effect, item entities and leftover residue, containers, placed blocks, fallout contact, items carried by players and mobs, gas cloud bounds and block irradiation. |
| `java/.../ChunkScanTests.java` | `world/chunk_scan_*`: the chunk-load source scan on a detached chunk, including the palette pre-check that skips sections without bound blocks or fluids. |
| `java/.../KubeJSTests.java` | `kubejs/*`: every `NRStartupEvents` handler, recipe schemas, `event.custom`, `event.remove`, `dosePhase` (including cancel), `NRServerUtils.emitMeltdown`, and replay after `/reload`. |
| `kubejs/{startup,server}_scripts/nr_gametest.js` | KubeJS fixture scripts. **Keep them in sync with `KubeJSTests`.** |
| `resources/data/nr_gametest/...` | Test datapack: the `nr_gametest:hot` isotope, lodestone bindings, deterministic recipes, and entries that the KubeJS fixtures override or remove. |
| `tools/gen_platform_structure.py` | Regenerates `structure/platform.nbt`, an 11x7x11 white-concrete floor. |

## Isolation model

Radiation reaches 64 blocks, which is more than the GameTest grid spacing. For that reason, any test that creates a world source is registered with `isolated(...)`. Each isolated test gets its own `RadiationSandbox` environment. Vanilla runs one batch per environment, one after another, and the sandbox purges all sources around each batch. `shared(...)` tests run together in one batch, so they must not create world sources.

## Adding a test

1. Add a method to the right suite and register it with `shared(name, maxTicks, fn)` or `isolated(...)`.
2. Use `TestUtil` helpers: `dummy` (a mob with no AI), `creativeSource`, `rad`/`career`, `check`/`near`, and `recipeValue`.
3. For KubeJS behaviour, add the script side to `src/gametest/kubejs/` and the assertion to `KubeJSTests`.

Probe mobs avoid entity types that have built-in mutation recipes: cow, villager, sheep, zombie and skeleton.
