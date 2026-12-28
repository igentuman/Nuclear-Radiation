package igentuman.nr.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import igentuman.nr.NuclearRadiation;
import igentuman.nr.api.RadiationProfile;
import igentuman.nr.api.binding.Bindings;
import igentuman.nr.api.binding.RadiationBindings;
import igentuman.nr.api.isotope.Isotope;
import igentuman.nr.api.isotope.IsotopeRegistry;
import igentuman.nr.api.shielding.ArmorProtectionRegistry;
import igentuman.nr.api.shielding.ShieldingUpgradeComponent;
import igentuman.nr.items.GeigerCounterItem;
import igentuman.nr.radiation.shielding.world.ShieldingRegistry;
import igentuman.nr.radiation.simulation.entity.LungProcessor;
import igentuman.nr.radiation.simulation.entity.MedicineEffectsApplier;
import igentuman.nr.radiation.simulation.entity.RadiationEffects;
import igentuman.nr.radiation.source.Corium;
import igentuman.nr.radiation.storage.EntityRadiationData;
import igentuman.nr.radiation.storage.LungPollutionData;
import igentuman.nr.radiation.storage.NRAttachments;
import igentuman.nr.recipe.BlockIrradiationRecipe;
import igentuman.nr.recipe.MutationRecipe;
import igentuman.nr.recipe.ShieldingUpgradeRecipe;
import igentuman.nr.registry.Isotopes;
import igentuman.nr.registry.NRArmorItems;
import igentuman.nr.registry.NRDamageTypes;
import igentuman.nr.registry.NREffects;
import igentuman.nr.registry.NRMedicineItems;
import igentuman.nr.registry.NRShieldingItems;
import igentuman.nr.util.Units;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static igentuman.nr.gametest.NRGameTests.shared;
import static igentuman.nr.gametest.TestUtil.*;

/** Registries, data loading, items, medicine and stage logic. None of these create world sources. */
final class CoreTests {

    private CoreTests() {}

    static void register() {
        shared("core/content_registered", 20, CoreTests::contentRegistered);
        shared("core/isotopes_loaded", 20, CoreTests::isotopesLoaded);
        shared("core/datapack_bindings", 20, CoreTests::datapackBindings);
        shared("core/corium_fluid_radioactive", 20, CoreTests::coriumFluidRadioactive);
        shared("core/shielding_tiers", 20, CoreTests::shieldingTiers);
        shared("core/armor_protection", 20, CoreTests::armorProtection);
        shared("core/builtin_recipes_loaded", 20, CoreTests::builtinRecipes);
        shared("core/shielding_upgrade_smithing", 20, CoreTests::shieldingUpgrade);
        shared("core/dose_stage_thresholds", 20, CoreTests::doseStages);
        shared("core/geiger_response_curve", 20, CoreTests::geigerCurve);
        shared("core/medicine_radaway", 20, CoreTests::radaway);
        shared("core/medicine_iodine_pill", 20, CoreTests::iodinePill);
        shared("core/medicine_prussian_blue", 20, CoreTests::prussianBlue);
        shared("core/medicine_injection_and_potions", 20, CoreTests::injectionAndPotions);
        shared("core/lungs_dust_pollution", 20, CoreTests::lungDust);
        shared("core/nr_commands", 20, CoreTests::commands);
        shared("core/stage_effects_and_damage", 100, CoreTests::stageEffects);
        shared("core/radiation_damage_no_knockback", 20, CoreTests::damageWithoutKnockback);
        shared("core/ignored_entities_skipped", 100, CoreTests::ignoredEntities);
        shared("core/mutation_datapack_recipe", 100, CoreTests::mutationRecipe);
    }

    // ---------------------------------------------------------------- registries & data

    private static void contentRegistered(GameTestHelper h) {
        List<String> items = List.of("geiger_counter", "dosimeter", "creative_rad_source", "fallout_dust",
                "fallout_dust_block", "corium_block", "molten_corium_bucket", "hazmat_fiber",
                "hazmat_helmet", "hazmat_chestplate", "hazmat_leggings", "hazmat_boots",
                "rad_shielding_light", "rad_shielding_medium", "rad_shielding_heavy", "rad_shielding_dps",
                "iodine_pill", "prussian_blue", "rad_protection_potion", "rad_protection_potion_2",
                "anti_rad_injection", "radaway");
        for (String item : items) {
            check(h, BuiltInRegistries.ITEM.containsKey(NuclearRadiation.rl(item)), "item missing: %s", item);
        }
        for (String effect : List.of("radiation_protection", "radiation_purge", "iodine_protection", "cesium_purge")) {
            check(h, BuiltInRegistries.MOB_EFFECT.containsKey(NuclearRadiation.rl(effect)), "effect missing: %s", effect);
        }
        for (String type : List.of("mutation", "block_irradiation")) {
            check(h, BuiltInRegistries.RECIPE_TYPE.containsKey(NuclearRadiation.rl(type)), "recipe type missing: %s", type);
        }
        check(h, BuiltInRegistries.BLOCK_ENTITY_TYPE.containsKey(NuclearRadiation.rl("creative_rad_source")),
                "creative_rad_source block entity type missing");
        h.succeed();
    }

    private static void isotopesLoaded(GameTestHelper h) {
        for (String id : List.of(Isotopes.CO_60, Isotopes.CS_137, Isotopes.SR_90, Isotopes.I_131,
                Isotopes.U_238, Isotopes.PU_239, Isotopes.AM_241, Isotopes.H_3)) {
            check(h, IsotopeRegistry.get(id) != null, "built-in isotope missing: %s", id);
        }
        Isotope co60 = IsotopeRegistry.get(Isotopes.CO_60);
        double expected = 5.27 * Units.TICKS_PER_YEAR;
        check(h, Math.abs(co60.halfLifeTicks() - expected) / expected < 1.0e-3,
                "Co-60 half-life %d ticks, expected ~%.0f", co60.halfLifeTicks(), expected);
        check(h, co60.xRayStrength() > 0.0f, "Co-60 should emit x-ray/gamma");

        Isotope hot = IsotopeRegistry.get(HOT);
        check(h, hot != null, "datapack isotope %s (src/gametest datapack) not loaded", HOT);
        near(h, hot.xRayStrength(), 1.0, "hot xray");
        check(h, hot.halfLifeTicks() == 1262304000000L, "hot half-life %d", hot.halfLifeTicks());
        h.succeed();
    }

    private static void datapackBindings(GameTestHelper h) {
        RadiationProfile lodestoneItem = RadiationBindings.of(new ItemStack(Items.LODESTONE));
        near(h, atoms(lodestoneItem, HOT), 1.0e24, "lodestone item atoms");
        check(h, lodestoneItem.xRayActivityBq() > 1.0e12, "lodestone item x-ray activity %.3e Bq", lodestoneItem.xRayActivityBq());

        RadiationProfile lodestoneBlock = RadiationBindings.of(Blocks.LODESTONE.defaultBlockState());
        near(h, atoms(lodestoneBlock, HOT), 1.0e24, "lodestone block atoms");

        RadiationProfile dust = RadiationBindings.of(new ItemStack(NuclearRadiation.FALLOUT_DUST.get()));
        check(h, atoms(dust, Isotopes.CS_137) > 0, "fallout_dust should carry Cs-137 (built-in binding)");
        check(h, !RadiationBindings.of(NuclearRadiation.FALLOUT_DUST_BLOCK.get().defaultBlockState()).isEmpty(),
                "fallout_dust_block should be a radioactive block");
        check(h, !RadiationBindings.of(new ItemStack(Corium.CORIUM_BLOCK_ITEM.get())).isEmpty(),
                "corium_block item should be radioactive (#c:storage_blocks/corium)");
        check(h, RadiationBindings.of(new ItemStack(Items.DIRT)).isEmpty(), "dirt must not be radioactive");
        h.succeed();
    }

    private static void coriumFluidRadioactive(GameTestHelper h) {
        for (String id : List.of("c:corium", "nuclear_radiation:molten_corium")) {
            TagKey<Fluid> tag = TagKey.create(Registries.FLUID, Identifier.parse(id));
            check(h, Bindings.fluidTags().containsKey(tag), "no radiation binding for fluid tag #%s", id);
            check(h, Corium.MOLTEN_CORIUM.get().defaultFluidState().is(tag), "molten corium is not in #%s", id);
            check(h, Corium.FLOWING_MOLTEN_CORIUM.get().defaultFluidState().is(tag),
                    "flowing molten corium is not in #%s", id);
        }
        // Both tags match the fluid, but only one binding may apply.
        double cesium = RadiationBindings.of(Corium.MOLTEN_CORIUM.get().defaultFluidState()).get(Isotopes.CS_137).atoms();
        check(h, Math.abs(cesium / 4.4e19 - 1) < 1.0e-6, "molten corium has %.3e Cs-137 atoms, expected 4.4e19", cesium);
        h.succeed();
    }

    private static void shieldingTiers(GameTestHelper h) {
        expectCoeffs(h, Blocks.IRON_BLOCK, 0.60, 0.45);        // #shielding/heavy
        // gold_block is listed in BOTH #shielding/heavy and #shielding/extra_heavy; which tier wins is
        // undefined, so only require it to be at least heavy.
        ShieldingRegistry.Coeffs gold = ShieldingRegistry.get(Blocks.GOLD_BLOCK.defaultBlockState());
        check(h, gold != null && gold.xray() >= 0.60, "gold_block should be at least heavy shielding, got %s", gold);
        expectCoeffs(h, Blocks.STONE, 0.30, 0.25);             // #shielding/mid
        check(h, ShieldingRegistry.get(Blocks.DIRT.defaultBlockState()) != null, "dirt should be light shielding");
        check(h, ShieldingRegistry.get(Blocks.AIR.defaultBlockState()) == null, "air must not shield");
        check(h, ShieldingRegistry.get(Blocks.CONCRETE.pick(DyeColor.WHITE).defaultBlockState()) == null,
                "white_concrete (test floor) must not shield");
        h.succeed();
    }

    private static void expectCoeffs(GameTestHelper h, Block block, double xray, double neutron) {
        ShieldingRegistry.Coeffs c = ShieldingRegistry.get(block.defaultBlockState());
        check(h, c != null, "%s has no shielding", BuiltInRegistries.BLOCK.getKey(block));
        near(h, c.xray(), xray, BuiltInRegistries.BLOCK.getKey(block) + " xray");
        near(h, c.neutron(), neutron, BuiltInRegistries.BLOCK.getKey(block) + " neutron");
    }

    private static void armorProtection(GameTestHelper h) {
        ArmorProtectionRegistry.Protection helmet = ArmorProtectionRegistry.get(new ItemStack(NRArmorItems.HAZMAT_HELMET.get()));
        near(h, helmet.xray(), 0.9, "hazmat helmet xray");
        near(h, helmet.alpha(), 1.0, "hazmat helmet alpha");
        near(h, helmet.neutron(), 0.9, "hazmat helmet neutron");
        check(h, ArmorProtectionRegistry.get(new ItemStack(Items.IRON_HELMET)).xray() > 0, "iron helmet should have protection");
        check(h, ArmorProtectionRegistry.get(new ItemStack(Items.DIAMOND_HELMET)).xray() == 0, "diamond helmet has no binding");

        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        equipHazmat(player);
        ArmorProtectionRegistry.Protection sum = ArmorProtectionRegistry.summed(player);
        near(h, sum.xray(), 1.0 - Math.pow(0.1, 4), "full hazmat summed xray");

        ItemStack upgraded = new ItemStack(Items.IRON_HELMET);
        double base = ArmorProtectionRegistry.get(upgraded).xray();
        upgraded.set(ShieldingUpgradeComponent.TYPE, 0.07);
        near(h, ArmorProtectionRegistry.get(upgraded).xray(), Math.min(1.0, base + 0.07), "upgraded iron helmet xray");
        h.succeed();
    }

    static void equipHazmat(LivingEntity entity) {
        entity.setItemSlot(EquipmentSlot.HEAD, new ItemStack(NRArmorItems.HAZMAT_HELMET.get()));
        entity.setItemSlot(EquipmentSlot.CHEST, new ItemStack(NRArmorItems.HAZMAT_CHESTPLATE.get()));
        entity.setItemSlot(EquipmentSlot.LEGS, new ItemStack(NRArmorItems.HAZMAT_LEGGINGS.get()));
        entity.setItemSlot(EquipmentSlot.FEET, new ItemStack(NRArmorItems.HAZMAT_BOOTS.get()));
    }

    private static void builtinRecipes(GameTestHelper h) {
        for (String id : List.of("mutate_cow_mooshroom", "mutate_villager_zombie", "mutate_sheep_red",
                "mutate_zombie_skeleton", "mutate_skeleton_wither_skeleton")) {
            recipeValue(h, NuclearRadiation.MODID + ":" + id, MutationRecipe.class);
        }
        for (String id : List.of("irradiate_grass_block", "irradiate_leaves")) {
            recipeValue(h, NuclearRadiation.MODID + ":" + id, BlockIrradiationRecipe.class);
        }
        MutationRecipe cow = recipeValue(h, "nuclear_radiation:mutate_cow_mooshroom", MutationRecipe.class);
        near(h, cow.totalDoseSv(), 0.1, "cow total_dose_sv");
        near(h, cow.chance(), 0.3, "cow chance");
        recipeValue(h, "nr_gametest:test_mutate_armadillo", MutationRecipe.class);
        recipeValue(h, "nr_gametest:test_irradiate_sponge", BlockIrradiationRecipe.class);
        recipeValue(h, "nuclear_radiation:shielding_upgrade", ShieldingUpgradeRecipe.class);
        h.succeed();
    }

    private static void shieldingUpgrade(GameTestHelper h) {
        ShieldingUpgradeRecipe recipe = recipeValue(h, "nuclear_radiation:shielding_upgrade", ShieldingUpgradeRecipe.class);
        SmithingRecipeInput input = new SmithingRecipeInput(ItemStack.EMPTY,
                new ItemStack(Items.IRON_CHESTPLATE), new ItemStack(NRShieldingItems.RAD_SHIELDING_HEAVY.get()));
        check(h, recipe.matches(input, h.getLevel()), "iron chestplate + rad_shielding_heavy should match (#c:armors)");
        ItemStack out = recipe.assemble(input);
        Double value = out.get(ShieldingUpgradeComponent.TYPE);
        check(h, value != null && Math.abs(value - 0.07) < 1.0e-9, "upgrade value %s, expected 0.07", value);
        double base = ArmorProtectionRegistry.get(new ItemStack(Items.IRON_CHESTPLATE)).xray();
        near(h, ArmorProtectionRegistry.get(out).xray(), Math.min(1.0, base + 0.07), "upgraded chestplate xray");

        SmithingRecipeInput wrong = new SmithingRecipeInput(ItemStack.EMPTY,
                new ItemStack(Items.STICK), new ItemStack(NRShieldingItems.RAD_SHIELDING_HEAVY.get()));
        check(h, !recipe.matches(wrong, h.getLevel()), "stick must not accept a shielding upgrade");
        h.succeed();
    }

    // ---------------------------------------------------------------- stage / geiger logic

    private static void doseStages(GameTestHelper h) {
        // Defaults: career 0.5/2/5/8 Sv; rate thresholds 0.001/0.5/10/100 applied to (Sv/h / 1000).
        double[] careers = {0.0, 0.6, 2.5, 6.0, 9.0};
        for (int i = 0; i < careers.length; i++) {
            int stage = RadiationEffects.computeStage(0.0, careers[i]);
            check(h, stage == i, "career %.1f Sv -> stage %d, expected %d", careers[i], stage, i);
        }
        double[] rates = {0.5, 2.0, 600.0, 20_000.0, 200_000.0};
        int[] expected = {0, 1, 2, 3, 4};
        for (int i = 0; i < rates.length; i++) {
            int stage = RadiationEffects.computeStage(rates[i], 0.0);
            check(h, stage == expected[i], "rate %.1f Sv/h -> stage %d, expected %d", rates[i], stage, expected[i]);
        }
        check(h, RadiationEffects.computeStage(600.0, 9.0) == 4, "stage = max(acute, chronic)");
        h.succeed();
    }

    private static void geigerCurve(GameTestHelper h) {
        near(h, GeigerCounterItem.responseT(1.0e-7), 0.0, "below 1 uSv/h is silent");
        near(h, GeigerCounterItem.responseT(1.0e-4), 0.5, "100 uSv/h is half scale");
        near(h, GeigerCounterItem.responseT(1.0), 1.0, "1 Sv/h is clamped to full scale");
        near(h, GeigerCounterItem.svhToCpm(1.0e-6), 175.0, "1 uSv/h -> cpm");
        h.succeed();
    }

    // ---------------------------------------------------------------- medicine

    private static void radaway(GameTestHelper h) {
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        EntityRadiationData data = rad(p);
        data.setSvTotalCareer(3.0);
        ItemStack stack = new ItemStack(NRMedicineItems.RADAWAY.get());
        stack.finishUsingItem(h.getLevel(), p);
        near(h, data.svTotalCareer(), 2.0, "career after radaway");
        check(h, p.hasEffect(NREffects.PROTECTION), "radaway should apply radiation_protection");
        check(h, p.getEffect(NREffects.PURGE) != null && p.getEffect(NREffects.PURGE).getAmplifier() == 1,
                "radaway should apply radiation_purge II");
        check(h, stack.isEmpty(), "radaway should be consumed in survival");

        data.setSvTotalCareer(0.4);
        new ItemStack(NRMedicineItems.RADAWAY.get()).finishUsingItem(h.getLevel(), p);
        near(h, data.svTotalCareer(), 0.0, "radaway clamps career at 0");
        h.succeed();
    }

    private static void iodinePill(GameTestHelper h) {
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        EntityRadiationData data = rad(p);
        data.setSvTotalCareer(1.0);
        data.addInternal(Isotopes.I_131, 1.0e12);
        data.addInternal(Isotopes.CS_137, 1.0e12);
        new ItemStack(NRMedicineItems.IODINE_PILL.get()).finishUsingItem(h.getLevel(), p);
        near(h, data.svTotalCareer(), 0.5, "career after iodine pill");
        check(h, p.hasEffect(NREffects.IODINE_PROTECTION), "iodine pill should apply iodine_protection");

        MedicineEffectsApplier.apply(p, data, 5);
        near(h, data.protectionFactor(), 0.25, "protection factor (radiation_protection I)");
        near(h, data.decayMultiplier(), 1.5, "decay multiplier (radiation_purge I)");
        near(h, data.internalContamination().get(Isotopes.I_131), 1.0e12 * 0.9, "I-131 drained by 10%/interval");
        near(h, data.internalContamination().get(Isotopes.CS_137), 1.0e12, "Cs-137 untouched by iodine");
        h.succeed();
    }

    private static void prussianBlue(GameTestHelper h) {
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        EntityRadiationData data = rad(p);
        data.setSvTotalCareer(2.0);
        data.addInternal(Isotopes.CS_137, 1.0e12);
        new ItemStack(NRMedicineItems.PRUSSIAN_BLUE.get()).finishUsingItem(h.getLevel(), p);
        near(h, data.svTotalCareer(), 1.0, "career after prussian blue");
        check(h, p.hasEffect(NREffects.CESIUM_PURGE), "prussian blue should apply cesium_purge");
        MedicineEffectsApplier.apply(p, data, 5);
        near(h, data.internalContamination().get(Isotopes.CS_137), 1.0e12 * 0.8, "Cs-137 drained by 20%/interval (amp 1)");
        h.succeed();
    }

    private static void injectionAndPotions(GameTestHelper h) {
        Player injected = h.makeMockPlayer(GameType.SURVIVAL);
        new ItemStack(NRMedicineItems.ANTI_RAD_INJECTION.get()).finishUsingItem(h.getLevel(), injected);
        EntityRadiationData d1 = rad(injected);
        MedicineEffectsApplier.apply(injected, d1, 5);
        near(h, d1.decayMultiplier(), 1.0 + 0.5 * 22, "anti-rad injection purge multiplier");
        near(h, d1.protectionFactor(), 0.0, "injection gives no protection");

        Player potion = h.makeMockPlayer(GameType.SURVIVAL);
        new ItemStack(NRMedicineItems.RAD_PROTECTION_POTION_2.get()).finishUsingItem(h.getLevel(), potion);
        EntityRadiationData d2 = rad(potion);
        MedicineEffectsApplier.apply(potion, d2, 5);
        near(h, d2.protectionFactor(), 0.40, "rad_protection_potion_2 protection factor");

        // Effects gone -> factors reset.
        potion.removeAllEffects();
        MedicineEffectsApplier.apply(potion, d2, 5);
        near(h, d2.protectionFactor(), 0.0, "protection resets when effect ends");
        near(h, d2.decayMultiplier(), 1.0, "decay multiplier resets when effect ends");
        h.succeed();
    }

    // ---------------------------------------------------------------- lungs

    private static void lungDust(GameTestHelper h) {
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        p.getInventory().add(new ItemStack(NuclearRadiation.FALLOUT_DUST.get(), 4));
        LungPollutionData lung = p.getData(NRAttachments.LUNG_POLLUTION.get());
        long now = h.getLevel().getGameTime();
        for (int i = 0; i < 10; i++) LungProcessor.tick(h.getLevel(), p, false, 1.0, now + i * 5L, 5);
        check(h, lung.pollution() > 0.03, "carrying fallout dust should pollute lungs, got %.4f", lung.pollution());

        lung.setPollution(0.5);
        LungProcessor.tick(h.getLevel(), p, false, 1.0, now, 5);
        check(h, p.hasEffect(MobEffects.WEAKNESS), "mid lung stage should apply weakness");

        Player clean = h.makeMockPlayer(GameType.SURVIVAL);
        LungPollutionData cleanLung = clean.getData(NRAttachments.LUNG_POLLUTION.get());
        cleanLung.setPollution(0.1);
        for (int i = 0; i < 10; i++) LungProcessor.tick(h.getLevel(), clean, false, 1.0, now + i * 5L, 5);
        check(h, cleanLung.pollution() < 0.1, "lungs should recover without contaminants, got %.4f", cleanLung.pollution());
        h.succeed();
    }

    // ---------------------------------------------------------------- commands

    private static void commands(GameTestHelper h) {
        CommandDispatcher<CommandSourceStack> dispatcher = h.getLevel().getServer().getCommands().getDispatcher();
        CommandNode<CommandSourceStack> nr = dispatcher.getRoot().getChild("nr");
        check(h, nr != null, "/nr command not registered");
        for (String sub : List.of("cleanup_fallout_dust", "cleanup_uranium_leftovers", "clear")) {
            check(h, nr.getChild(sub) != null, "/nr %s missing", sub);
        }
        CommandSourceStack source = h.getLevel().getServer().createCommandSourceStack()
                .withLevel(h.getLevel()).withSuppressedOutput();
        try {
            int queued = dispatcher.execute("nr cleanup_fallout_dust", source);
            check(h, queued >= 0, "cleanup_fallout_dust returned %d", queued);
            int removed = dispatcher.execute("nr cleanup_uranium_leftovers", source);
            check(h, removed >= 0, "cleanup_uranium_leftovers returned %d", removed);
        } catch (CommandSyntaxException e) {
            throw h.assertionException(Component.literal("/nr failed: " + e.getMessage()));
        }
        h.succeed();
    }

    // ---------------------------------------------------------------- live entity pipeline (no sources)

    private static void stageEffects(GameTestHelper h) {
        Mob severe = dummy(h, EntityTypes.PIG, new BlockPos(2, 1, 2));
        Mob lethal = dummy(h, EntityTypes.PIG, new BlockPos(8, 1, 8));
        rad(severe).setSvTotalCareer(6.0);
        rad(lethal).setSvTotalCareer(9.0);
        float severeStartHealth = severe.getHealth();
        h.succeedWhen(() -> {
            check(h, severe.hasEffect(MobEffects.WEAKNESS), "stage 3: weakness missing");
            check(h, severe.hasEffect(MobEffects.NAUSEA), "stage 3: nausea missing");
            check(h, severe.hasEffect(MobEffects.SLOWNESS), "stage 3: slowness missing");
            check(h, severe.hasEffect(MobEffects.BLINDNESS), "stage 3: blindness missing");
            check(h, severe.getHealth() < severeStartHealth, "stage 3: radiation damage expected");
            check(h, rad(severe).lastDoseStage() == 3, "stage 3 entity reports stage %d", rad(severe).lastDoseStage());
            check(h, !lethal.isAlive(), "stage 4 (20 dmg) should kill a pig");
        });
    }

    private static void damageWithoutKnockback(GameTestHelper h) {
        int x = 3;
        for (ResourceKey<DamageType> type : List.of(NRDamageTypes.RADIATION, NRDamageTypes.LUNG_CANCER)) {
            Mob pig = dummy(h, EntityTypes.PIG, new BlockPos(x, 1, 5));
            x += 4;
            pig.setDeltaMovement(Vec3.ZERO);
            check(h, pig.hurtServer(h.getLevel(), NRDamageTypes.source(h.getLevel(), type), 1.0F),
                    "%s did not hurt the pig", type.identifier());
            check(h, pig.getDeltaMovement().equals(Vec3.ZERO), "%s knocked the pig back: %s",
                    type.identifier(), pig.getDeltaMovement());
        }
        h.succeed();
    }

    private static void ignoredEntities(GameTestHelper h) {
        ArmorStand stand = h.spawn(EntityTypes.ARMOR_STAND, new Vec3(3.5, 1, 5.5));
        Mob pig = dummy(h, EntityTypes.PIG, new BlockPos(7, 1, 5));
        h.runAfterDelay(60, () -> {
            check(h, rad(pig).svPerHourAmbient() > 0.0, "pig should register background dose rate");
            check(h, rad(stand).svPerHourAmbient() == 0.0 && career(stand) == 0.0,
                    "armor_stand is in the ignore list but was simulated (%.3e Sv/h)", rad(stand).svPerHourAmbient());
            h.succeed();
        });
    }

    private static void mutationRecipe(GameTestHelper h) {
        Mob dosed = dummy(h, EntityTypes.ARMADILLO, new BlockPos(3, 1, 5));
        Mob clean = dummy(h, EntityTypes.ARMADILLO, new BlockPos(7, 1, 5));
        rad(dosed).setSvTotalCareer(1.0);   // recipe needs 0.5 Sv
        h.succeedWhen(() -> {
            check(h, !dosed.isAlive(), "dosed armadillo should have mutated");
            check(h, !h.getEntities(EntityTypes.TURTLE).isEmpty(), "mutation result (turtle) missing");
            check(h, clean.isAlive(), "undosed armadillo must not mutate");
        });
    }
}
