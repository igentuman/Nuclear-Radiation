package igentuman.nr.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Smoke-test suite for Nuclear Radiation, packaged as a separate test-only mod that is loaded
 * exclusively by the {@code gameTestServer} run (see build.gradle).
 *
 * <p>Tests are plain {@code Consumer<GameTestHelper>} functions registered in the vanilla
 * {@code test_function} registry and bound to {@link FunctionGameTestInstance}s in
 * {@link RegisterGameTestsEvent}. Grouping:
 * <ul>
 *   <li>{@code nr_gametest:core/*}   — registries, data loading, items, medicine, stages (no world sources)</li>
 *   <li>{@code nr_gametest:world/*}  — live simulation: sources, dose, shielding, armor, irradiation</li>
 *   <li>{@code nr_gametest:kubejs/*} — KubeJS plugin, driven by fixture scripts in src/gametest/kubejs</li>
 * </ul>
 *
 * <p>Isolation: radiation reaches 64 blocks, far beyond the GameTest grid spacing, so every test that
 * creates a world source is registered as {@code isolated}. Each isolated test gets its own
 * {@link RadiationSandbox} environment, and vanilla runs one batch per environment sequentially, with
 * the sandbox purging all world sources before and after. Non-isolated tests share one batch.
 */
@Mod(NRGameTests.MODID)
public final class NRGameTests {

    public static final String MODID = "nr_gametest";
    public static final Identifier PLATFORM = id("platform");

    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MODID);
    private static final DeferredRegister<MapCodec<? extends TestEnvironmentDefinition<?>>> ENV_TYPES =
            DeferredRegister.create(Registries.TEST_ENVIRONMENT_DEFINITION_TYPE, MODID);

    static {
        ENV_TYPES.register("radiation_sandbox", () -> RadiationSandbox.CODEC);
    }

    private record TestDef(String name, int maxTicks, boolean isolated, Consumer<GameTestHelper> fn) {}

    private static final List<TestDef> TESTS = new ArrayList<>();

    public NRGameTests(IEventBus modBus) {
        CoreTests.register();
        WorldRadiationTests.register();
        ChunkScanTests.register();
        if (ModList.get().isLoaded("kubejs")) {
            KubeJSTests.register();
        }
        for (TestDef def : TESTS) {
            Consumer<GameTestHelper> fn = def.fn();
            FUNCTIONS.register(def.name(), () -> fn);
        }
        FUNCTIONS.register(modBus);
        ENV_TYPES.register(modBus);
        modBus.addListener(NRGameTests::registerTests);
    }

    /** Test sharing one batch with the other non-isolated tests. Must not create world radiation sources. */
    static void shared(String name, int maxTicks, Consumer<GameTestHelper> fn) {
        TESTS.add(new TestDef(name, maxTicks, false, fn));
    }

    /** Test running alone in its own batch inside a fresh {@link RadiationSandbox}. */
    static void isolated(String name, int maxTicks, Consumer<GameTestHelper> fn) {
        TESTS.add(new TestDef(name, maxTicks, true, fn));
    }

    private static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> shared =
                event.registerEnvironment(id("shared"), new RadiationSandbox("shared"));
        for (TestDef def : TESTS) {
            Holder<TestEnvironmentDefinition<?>> env = def.isolated()
                    ? event.registerEnvironment(id("sandbox/" + def.name()), new RadiationSandbox(def.name()))
                    : shared;
            ResourceKey<Consumer<GameTestHelper>> fnKey = ResourceKey.create(Registries.TEST_FUNCTION, id(def.name()));
            event.registerTest(id(def.name()), new FunctionGameTestInstance(fnKey,
                    new TestData<>(env, PLATFORM, def.maxTicks(), 0, true)));
        }
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MODID, path);
    }
}
