package igentuman.nr.gametest;

import igentuman.nr.api.DecayEdge;
import igentuman.nr.api.DecayGraph;
import igentuman.nr.api.RadiationProfile;
import igentuman.nr.api.binding.RadiationBindings;
import igentuman.nr.api.isotope.Isotope;
import igentuman.nr.api.isotope.IsotopeRegistry;
import igentuman.nr.api.shielding.ArmorProtectionRegistry;
import igentuman.nr.api.shielding.ShieldingTier;
import igentuman.nr.api.shielding.ShieldingUpgradeComponent;
import igentuman.nr.client.particle.MeltdownParticles;
import igentuman.nr.radiation.irradiation.BlockIrradiationCache;
import igentuman.nr.radiation.shielding.world.ShieldingBindings;
import igentuman.nr.radiation.shielding.world.ShieldingRegistry;
import igentuman.nr.radiation.simulation.entity.LungProcessor;
import igentuman.nr.radiation.storage.LungPollutionData;
import igentuman.nr.radiation.storage.NRAttachments;
import igentuman.nr.recipe.BlockIrradiationRecipe;
import igentuman.nr.recipe.MutationRecipe;
import igentuman.nr.registry.Isotopes;
import igentuman.nr.NuclearRadiation;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static igentuman.nr.gametest.NRGameTests.isolated;
import static igentuman.nr.gametest.NRGameTests.shared;
import static igentuman.nr.gametest.TestUtil.*;

/**
 * KubeJS integration. Expectations mirror the fixture scripts in
 * {@code src/gametest/kubejs/{startup,server}_scripts/nr_gametest.js}; keep the two in sync.
 * Only registered when KubeJS is loaded.
 */
final class KubeJSTests {

    private static final String PROBE = "nr_kjs_probe";
    private static final String CANCEL = "nr_kjs_cancel";
    private static final String MELTDOWN = "nr_kjs_meltdown";

    private KubeJSTests() {}

    static void register() {
        shared("kubejs/isotopes", 20, KubeJSTests::isotopes);
        shared("kubejs/bindings", 20, KubeJSTests::bindings);
        shared("kubejs/shielding", 20, KubeJSTests::shielding);
        shared("kubejs/armor", 20, KubeJSTests::armor);
        shared("kubejs/recipes_registered", 20, KubeJSTests::recipesRegistered);
        shared("kubejs/mutation_schema_recipe", 100, KubeJSTests::mutationSchema);
        shared("kubejs/mutation_nbt_match_and_output", 100, KubeJSTests::mutationNbt);
        shared("kubejs/mutation_custom_json_recipe", 100, KubeJSTests::mutationCustom);
        shared("kubejs/dose_phase_event", 100, KubeJSTests::dosePhase);
        shared("kubejs/dose_phase_cancel_is_one_shot", 100, KubeJSTests::dosePhaseCancel);
        shared("kubejs/server_utils_emit_meltdown", 100, KubeJSTests::meltdown);
        isolated("kubejs/block_irradiation_schema_recipe", 700, KubeJSTests::blockIrradiation);
        isolated("kubejs/startup_content_survives_reload", 400, KubeJSTests::survivesReload);
    }

    // ---------------------------------------------------------------- NRStartupEvents

    private static void isotopes(GameTestHelper h) {
        assertIsotopes(h);
        h.succeed();
    }

    private static void assertIsotopes(GameTestHelper h) {
        Isotope iso = IsotopeRegistry.get("nr_gametest:kjs_iso");
        check(h, iso != null, "KubeJS isotope nr_gametest:kjs_iso missing (startup script not loaded?)");
        near(h, iso.betaStrength(), 0.5, "kjs_iso beta");
        near(h, iso.xRayStrength(), 0.25, "kjs_iso xray");
        near(h, iso.halfLifeTicks(), 5.25 * 24 * 72000, "kjs_iso halfLifeDays(5.25) in ticks");
        near(h, iso.quality().qAlpha, 15.0, "kjs_iso quality alpha (3rd arg)");
        near(h, iso.quality().qBeta, 2.0, "kjs_iso quality beta (2nd arg)");
        expectEdges(h, "nr_gametest:kjs_iso", List.of(new DecayEdge(Isotopes.CO_60, 1.0)));

        Isotope branchy = IsotopeRegistry.get("nr_gametest:kjs_branchy");
        check(h, branchy != null, "KubeJS isotope nr_gametest:kjs_branchy missing");
        near(h, branchy.halfLifeTicks(), 1200 * 365.25 * 24 * 72000, "kjs_branchy halfLifeYears(1200)");
        expectEdges(h, "nr_gametest:kjs_branchy",
                List.of(new DecayEdge(Isotopes.PU_239, 0.7), new DecayEdge(Isotopes.AM_241, 0.3)));

        check(h, IsotopeRegistry.get("nr_gametest:kjs_doomed") == null,
                "datapack isotope removed by KubeJS is still registered");
        check(h, IsotopeRegistry.get(Isotopes.CO_60) != null, "built-in Co-60 lost");
        check(h, IsotopeRegistry.get(HOT) != null, "unrelated datapack isotope lost");
    }

    private static void expectEdges(GameTestHelper h, String from, List<DecayEdge> expected) {
        List<DecayEdge> actual = DecayGraph.outputs(from);
        check(h, actual != null && actual.size() == expected.size(), "%s decay edges %s, expected %s", from, actual, expected);
        for (DecayEdge e : expected) {
            boolean found = actual.stream().anyMatch(a -> a.targetIsotopeId().equals(e.targetIsotopeId())
                    && Math.abs(a.probability() - e.probability()) < 1.0e-9);
            check(h, found, "%s missing decay edge %s", from, e);
        }
    }

    private static void bindings(GameTestHelper h) {
        assertBindings(h);
        h.succeed();
    }

    private static void assertBindings(GameTestHelper h) {
        near(h, atoms(item(Items.GLOWSTONE_DUST), Isotopes.CO_60), 1.0e18, "glowstone_dust Co-60 atoms");

        RadiationProfile shard = item(Items.PRISMARINE_SHARD);
        near(h, atoms(shard, Isotopes.CO_60), 3.0e18, "prismarine_shard Co-60 (KubeJS override)");
        check(h, atoms(shard, Isotopes.H_3) == 0.0, "prismarine_shard still has datapack H-3: KubeJS must win");

        near(h, atoms(item(Items.REDSTONE), Isotopes.CO_60), 2.0e18, "redstone repeated .isotope() should sum");
        near(h, atoms(RadiationBindings.of(Blocks.HONEYCOMB_BLOCK.defaultBlockState()), Isotopes.CS_137), 5.0e20,
                "honeycomb_block (block binding) Cs-137");
        near(h, atoms(item(Items.WOOL.pick(DyeColor.WHITE)), Isotopes.SR_90), 1.0e18, "white_wool via item tag #minecraft:wool");
        check(h, item(Items.AMETHYST_SHARD).isEmpty(), "amethyst_shard binding should be removed by KubeJS");
        check(h, item(Items.DIAMOND).isEmpty(), "binding without isotopes must be skipped");
        near(h, atoms(item(Items.LODESTONE), HOT), 1.0e24, "unrelated datapack binding lost");
    }

    private static RadiationProfile item(net.minecraft.world.item.Item item) {
        return RadiationBindings.of(new ItemStack(item));
    }

    private static void shielding(GameTestHelper h) {
        assertShielding(h);
        h.succeed();
    }

    private static void assertShielding(GameTestHelper h) {
        coeffs(h, Blocks.OBSIDIAN, 0.35, 0.80);                 // raw, overrides built-in #shielding/mid
        coeffs(h, Blocks.CRYING_OBSIDIAN, 0.60, 0.45);          // tier('HEAVY'): case-insensitive
        ShieldingRegistry.Coeffs light = ShieldingBindings.tierPreset(ShieldingTier.LIGHT);
        near(h, light.xray(), 0.11, "light preset xray (tierPreset)");
        near(h, light.neutron(), 0.31, "light preset neutron (tierPreset)");
        coeffs(h, Blocks.WOOL.pick(DyeColor.WHITE), 0.11, 0.31);               // blockTag(#minecraft:wool).tier('light')
        coeffs(h, Blocks.DIRT, 0.11, 0.31);                     // built-in light tag follows the retuned preset
        check(h, ShieldingRegistry.get(Blocks.TINTED_GLASS.defaultBlockState()) == null,
                "tinted_glass shielding should be removed by KubeJS");
        check(h, ShieldingRegistry.get(Blocks.END_STONE.defaultBlockState()) == null,
                "unknown tier must be skipped");
    }

    private static void coeffs(GameTestHelper h, Block block, double xray, double neutron) {
        ShieldingRegistry.Coeffs c = ShieldingRegistry.get(block.defaultBlockState());
        check(h, c != null, "%s has no shielding", block);
        near(h, c.xray(), xray, block + " xray");
        near(h, c.neutron(), neutron, block + " neutron");
    }

    private static void armor(GameTestHelper h) {
        assertArmor(h);
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CHAINMAIL_HELMET));
        boolean gasProtection = ArmorProtectionRegistry.summed(p).protectsFromGas();
        check(h, gasProtection, "chainmail helmet (gas=true) worn on head");
        p.getInventory().add(new ItemStack(NuclearRadiation.FALLOUT_DUST.get(), 4));
        LungPollutionData lung = p.getData(NRAttachments.LUNG_POLLUTION.get());
        for (int i = 0; i < 10; i++) LungProcessor.tick(h.getLevel(), p, gasProtection, 1.0, i * 5L, 5);
        near(h, lung.pollution(), 0.0, "gas-protected player inhaled fallout dust");

        ItemStack upgraded = new ItemStack(Items.TURTLE_HELMET);
        upgraded.set(ShieldingUpgradeComponent.TYPE, 0.1);
        near(h, ArmorProtectionRegistry.get(upgraded).xray(), 0.7, "turtle helmet + 0.1 upgrade xray");
        h.succeed();
    }

    private static void assertArmor(GameTestHelper h) {
        ArmorProtectionRegistry.Protection turtle = ArmorProtectionRegistry.get(new ItemStack(Items.TURTLE_HELMET));
        near(h, turtle.xray(), 0.6, "turtle xray");
        near(h, turtle.alpha(), 1.0, "turtle alpha");
        near(h, turtle.beta(), 0.9, "turtle beta");
        near(h, turtle.neutron(), 0.2, "turtle neutron");
        check(h, !turtle.protectsFromGas(), "turtle helmet should not have gas protection");
        ArmorProtectionRegistry.Protection chain = ArmorProtectionRegistry.get(new ItemStack(Items.CHAINMAIL_HELMET));
        check(h, chain.protectsFromGas(), "chainmail helmet should have gas protection");
        near(h, chain.alpha(), 0.9, "chainmail alpha");
        check(h, ArmorProtectionRegistry.get(new ItemStack(Items.LEATHER_HELMET)).equals(ArmorProtectionRegistry.Protection.NONE),
                "leather_helmet protection should be removed by KubeJS");
    }

    // ---------------------------------------------------------------- recipes (ServerEvents.recipes)

    private static void recipesRegistered(GameTestHelper h) {
        MutationRecipe chicken = recipeValue(h, "nr_gametest:kjs_chicken_to_rabbit", MutationRecipe.class);
        near(h, chicken.totalDoseSv(), 0.5, "chicken total_dose_sv");
        check(h, chicken.maxSvPerHour() == Double.MAX_VALUE, "omitted max_sv_per_hour should default to unlimited");
        near(h, chicken.chance(), 1.0, "omitted chance should default to 1.0");
        check(h, chicken.result().type() == EntityTypes.RABBIT, "chicken result %s", chicken.result().type());

        MutationRecipe goat = recipeValue(h, "nr_gametest:kjs_goat_invulnerable", MutationRecipe.class);
        check(h, goat.input().nbt().isPresent(), "goat recipe input NBT not parsed");

        recipeValue(h, "nr_gametest:kjs_custom_mule", MutationRecipe.class);
        BlockIrradiationRecipe melon = recipeValue(h, "nr_gametest:kjs_irradiate_melon", BlockIrradiationRecipe.class);
        check(h, melon.outputs().size() == 2, "melon outputs %s", melon.outputs());
        check(h, melon.outputs().get(0).weight() == 3 && melon.outputs().get(1).weight() == 1, "melon output weights");

        check(h, recipe(h, "nr_gametest:kjs_remove_me").isEmpty(), "event.remove({id}) did not remove datapack recipe");
        h.succeed();
    }

    private static void mutationSchema(GameTestHelper h) {
        Mob chicken = dummy(h, EntityTypes.CHICKEN, new BlockPos(5, 1, 5));
        rad(chicken).setSvTotalCareer(1.0);
        h.succeedWhen(() -> {
            check(h, !chicken.isAlive(), "chicken with 1 Sv should have mutated");
            check(h, !h.getEntities(EntityTypes.RABBIT).isEmpty(), "rabbit (KubeJS mutation result) missing");
        });
    }

    private static void mutationNbt(GameTestHelper h) {
        Mob tagged = dummy(h, EntityTypes.GOAT, new BlockPos(3, 1, 5));
        Mob plain = dummy(h, EntityTypes.GOAT, new BlockPos(7, 1, 5));
        tagged.setInvulnerable(true);   // matches input nbt {Invulnerable:1b}
        rad(tagged).setSvTotalCareer(1.0);
        rad(plain).setSvTotalCareer(1.0);
        h.succeedWhen(() -> {
            check(h, !tagged.isAlive(), "goat matching input NBT should mutate");
            var llamas = h.getEntities(EntityTypes.LLAMA);
            check(h, llamas.size() == 1, "expected exactly one llama, got %d", llamas.size());
            check(h, llamas.getFirst().isInvulnerable(), "result NBT {Invulnerable:1b} not applied to llama");
            check(h, plain.isAlive(), "goat not matching input NBT must not mutate");
        });
    }

    private static void mutationCustom(GameTestHelper h) {
        Mob mule = dummy(h, EntityTypes.MULE, new BlockPos(5, 1, 5));
        rad(mule).setSvTotalCareer(1.0);
        h.succeedWhen(() -> {
            check(h, !mule.isAlive(), "mule should mutate via event.custom recipe");
            check(h, !h.getEntities(EntityTypes.DONKEY).isEmpty(), "donkey (event.custom result) missing");
        });
    }

    // ---------------------------------------------------------------- NRServerEvents / NRServerUtils

    private static Mob probe(GameTestHelper h, BlockPos pos, String... tags) {
        Mob pig = dummy(h, EntityTypes.PIG, pos);
        pig.addTag(PROBE);
        for (String t : tags) pig.addTag(t);
        rad(pig).setSvTotalCareer(0.6);   // stage 1 by career dose; rises on the first dose tick
        return pig;
    }

    private static void dosePhase(GameTestHelper h) {
        Mob pig = probe(h, new BlockPos(5, 1, 5));
        h.succeedWhen(() -> {
            check(h, pig.entityTags().contains("nr_kjs_phase_1"), "dosePhase(phase=1) not observed by script");
            check(h, !pig.entityTags().contains("nr_kjs_phase_2"), "unexpected phase 2");
            // Script encodes round(totalDoseSv * 100) as a tag (KubeJS persistentData is a separate store).
            check(h, pig.entityTags().contains("nr_kjs_total_60"), "event.totalDoseSv not ~0.6; tags %s", pig.entityTags());
            check(h, pig.entityTags().contains("nr_kjs_rate_ok"), "event.svPerHour missing/negative; tags %s", pig.entityTags());
            check(h, !pig.entityTags().contains("nr_kjs_fired_twice"), "dosePhase fired more than once without a stage rise");
        });
    }

    private static void dosePhaseCancel(GameTestHelper h) {
        Mob cancelled = probe(h, new BlockPos(3, 1, 5), CANCEL);
        Mob control = probe(h, new BlockPos(7, 1, 5));
        AtomicBoolean cancelledSeen = new AtomicBoolean();
        AtomicBoolean controlSeen = new AtomicBoolean();
        h.succeedWhen(() -> {
            if (!cancelledSeen.get() && cancelled.entityTags().contains("nr_kjs_phase_1")) {
                check(h, !cancelled.hasEffect(MobEffects.WEAKNESS),
                        "event.cancel() should suppress harm effects on the rising tick");
                cancelledSeen.set(true);
            }
            if (!controlSeen.get() && control.entityTags().contains("nr_kjs_phase_1")) {
                check(h, control.hasEffect(MobEffects.WEAKNESS), "uncancelled entity should get weakness on rise");
                controlSeen.set(true);
            }
            check(h, cancelledSeen.get() && controlSeen.get(), "waiting for dosePhase on both pigs");
            check(h, cancelled.hasEffect(MobEffects.WEAKNESS), "cancel must only affect the rising tick; effects should resume");
        });
    }

    private static void meltdown(GameTestHelper h) {
        Mob pig = probe(h, new BlockPos(5, 1, 5), MELTDOWN);
        long target = pig.blockPosition().asLong();
        h.succeedWhen(() -> {
            check(h, pig.entityTags().contains("nr_kjs_phase_1"), "waiting for dosePhase");
            check(h, meltdownEntries(h).stream().anyMatch(e -> e.pos() == target),
                    "NRServerUtils.emitMeltdown did not register a plume at the pig");
        });
    }

    @SuppressWarnings("unchecked")
    private static List<MeltdownParticles.Entry> meltdownEntries(GameTestHelper h) {
        try {
            Field f = MeltdownParticles.class.getDeclaredField("entries");
            f.setAccessible(true);
            return (List<MeltdownParticles.Entry>) f.get(MeltdownParticles.getOrCreate(h.getLevel()));
        } catch (ReflectiveOperationException e) {
            throw h.assertionException(Component.literal("cannot inspect MeltdownParticles: " + e));
        }
    }

    // ---------------------------------------------------------------- isolated

    private static void blockIrradiation(GameTestHelper h) {
        BlockPos src = new BlockPos(5, 2, 5);
        BlockIrradiationCache.ensureBuilt(h.getLevel().recipeAccess());
        check(h, !BlockIrradiationCache.forBlock(Blocks.MELON).isEmpty(),
                "irradiation cache has no recipe for melon (input parsed as '%s')",
                recipeValue(h, "nr_gametest:kjs_irradiate_melon", BlockIrradiationRecipe.class).input());
        creativeSource(h, src, 0, 0, 1.0e14, 0);
        WorldRadiationTests.surround(h, src, Blocks.MELON);
        h.succeedWhen(() -> {
            int pumpkins = WorldRadiationTests.countAround(h, src, Blocks.PUMPKIN)
                    + WorldRadiationTests.countAround(h, src, Blocks.CARVED_PUMPKIN);
            check(h, pumpkins > 0, "no melon transformed by KubeJS block_irradiation recipe");
        });
    }

    private static void survivesReload(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        AtomicReference<CompletableFuture<Void>> reload = new AtomicReference<>();
        h.startSequence()
                .thenExecute(() -> reload.set(server.reloadResources(server.getPackRepository().getSelectedIds())))
                .thenWaitUntil(() -> check(h, reload.get().isDone(), "waiting for /reload"))
                .thenExecuteAfter(5, () -> {
                    check(h, !reload.get().isCompletedExceptionally(), "reload failed");
                    assertIsotopes(h);
                    assertBindings(h);
                    assertShielding(h);
                    assertArmor(h);
                    check(h, recipe(h, "nr_gametest:kjs_chicken_to_rabbit").isPresent(), "KubeJS recipe lost after reload");
                    check(h, recipe(h, "nr_gametest:kjs_remove_me").isEmpty(), "removed recipe came back after reload");
                })
                .thenSucceed();
    }
}
