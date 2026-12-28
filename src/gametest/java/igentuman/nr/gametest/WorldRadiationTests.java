package igentuman.nr.gametest;

import com.mojang.authlib.GameProfile;
import igentuman.nr.NuclearRadiation;
import igentuman.nr.api.DecayGraph;
import igentuman.nr.config.RadiationConfig;
import igentuman.nr.radiation.source.BlockRadSource;
import igentuman.nr.radiation.source.ContainerRadSource;
import igentuman.nr.radiation.source.CreativeRadSource;
import igentuman.nr.radiation.source.ItemEntityRadSource;
import igentuman.nr.radiation.source.LeftOverRadSource;
import igentuman.nr.registry.NREffects;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static igentuman.nr.gametest.NRGameTests.isolated;
import static igentuman.nr.gametest.TestUtil.*;

/**
 * End-to-end simulation tests. Every test here creates world sources, so each one runs alone in a
 * {@link RadiationSandbox}. Layout convention on the 11x7x11 platform: floor y=0, source at (5,1,5),
 * probe mobs 3 blocks away on the z axis.
 */
final class WorldRadiationTests {

    private static final BlockPos CENTER = new BlockPos(5, 1, 5);
    private static final double XRAY_BQ = 1.0e14;

    private WorldRadiationTests() {}

    static void register() {
        isolated("world/background_dose_only", 120, WorldRadiationTests::backgroundOnly);
        isolated("world/creative_source_irradiates_mob", 200, WorldRadiationTests::creativeSourceDose);
        isolated("world/inverse_square_falloff", 200, WorldRadiationTests::inverseSquare);
        isolated("world/source_removal_stops_dose", 300, WorldRadiationTests::sourceRemoval);
        isolated("world/block_shielding_attenuates", 200, WorldRadiationTests::wallShielding);
        isolated("world/hazmat_armor_reduces_dose", 200, WorldRadiationTests::hazmatArmor);
        isolated("world/protection_effect_reduces_dose", 200, WorldRadiationTests::protectionEffect);
        isolated("world/item_entity_source_and_leftover", 300, WorldRadiationTests::itemEntitySource);
        isolated("world/container_source_on_place", 200, WorldRadiationTests::containerOnPlace);
        isolated("world/container_source_updates_on_insert", 300, WorldRadiationTests::containerUpdate);
        isolated("world/placed_block_becomes_source", 120, WorldRadiationTests::placedBlockSource);
        isolated("world/fallout_dust_contact_dose", 200, WorldRadiationTests::falloutContact);
        isolated("world/carried_items_irradiate_nearby", 200, WorldRadiationTests::carriedItems);
        isolated("world/gas_cloud_bounds", 20, WorldRadiationTests::gasCloud);
        isolated("world/block_irradiation_transforms", 700, WorldRadiationTests::blockIrradiation);
    }

    // ---------------------------------------------------------------- dose basics

    private static void backgroundOnly(GameTestHelper h) {
        Mob pig = dummy(h, EntityTypes.PIG, CENTER);
        h.runAfterDelay(100, () -> {
            // Career dose stays ~0: passive recovery (base_decay) outpaces 0.1 uSv/h background by design.
            double rate = rad(pig).svPerHourAmbient();
            check(h, rate > 0.0, "background radiation should give a non-zero dose rate");
            check(h, rate < 1.0e-3, "no sources present, but dose rate is %.3e Sv/h", rate);
            check(h, career(pig) < 1.0e-6, "no sources present, but career dose is %.3e Sv", career(pig));
            check(h, rad(pig).lastDoseStage() == 0, "background must not cause sickness");
            h.succeed();
        });
    }

    private static void creativeSourceDose(GameTestHelper h) {
        creativeSource(h, CENTER, 0, 0, XRAY_BQ, 0);
        check(h, sources(h).atBlock(h.absolutePos(CENTER)) != null, "creative source not registered");
        Mob pig = dummy(h, EntityTypes.PIG, CENTER.south(3));
        h.succeedWhen(() -> {
            var d = rad(pig);
            check(h, d.svTotalCareer() > 1.0e-4, "career dose %.3e Sv, expected > 1e-4", d.svTotalCareer());
            check(h, d.svPerHour() > 1.0, "dose rate %.3e Sv/h, expected > 1", d.svPerHour());
            check(h, d.svPerHourAmbient() > 1.0, "ambient (geiger) rate %.3e Sv/h", d.svPerHourAmbient());
            check(h, d.lastDoseStage() >= 1, "strong field should raise sickness stage");
        });
    }

    private static void inverseSquare(GameTestHelper h) {
        creativeSource(h, CENTER, 0, 0, XRAY_BQ, 0);
        Mob near = dummy(h, EntityTypes.PIG, CENTER.south(2));
        Mob far = dummy(h, EntityTypes.PIG, CENTER.north(5));
        h.runAfterDelay(150, () -> {
            double n = career(near), f = career(far);
            check(h, f > 1.0e-6, "far pig got no dose (%.3e)", f);
            check(h, n > 2.5 * f, "near (2m) %.3e Sv should be >> far (5m) %.3e Sv", n, f);
            h.succeed();
        });
    }

    private static void sourceRemoval(GameTestHelper h) {
        creativeSource(h, CENTER, 0, 0, XRAY_BQ, 0);
        Mob pig = dummy(h, EntityTypes.PIG, CENTER.south(3));
        double[] marks = new double[3];
        h.startSequence()
                .thenExecuteAfter(80, () -> {
                    marks[0] = career(pig);
                    h.setBlock(CENTER, Blocks.AIR);
                })
                .thenExecuteAfter(20, () -> {
                    check(h, sources(h).atBlock(h.absolutePos(CENTER)) == null, "source still registered after removal");
                    marks[1] = career(pig);
                })
                .thenExecuteAfter(80, () -> {
                    marks[2] = career(pig);
                    double before = marks[0];          // dose gained in 80 ticks with source
                    double after = marks[2] - marks[1]; // dose gained in 80 ticks after removal
                    check(h, before > 1.0e-5, "no dose while source was present (%.3e)", before);
                    check(h, after < before * 0.05, "dose kept rising after source removal: %.3e vs %.3e", after, before);
                })
                .thenSucceed();
    }

    // ---------------------------------------------------------------- protection

    private static void wallShielding(GameTestHelper h) {
        creativeSource(h, CENTER, 0, 0, XRAY_BQ, 0);
        Mob open = dummy(h, EntityTypes.PIG, CENTER.south(3));
        Mob shielded = dummy(h, EntityTypes.PIG, CENTER.north(3));
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 3; y++) {
                h.setBlock(new BlockPos(x, y, 3), Blocks.GOLD_BLOCK);   // extra_heavy, 2 layers
                h.setBlock(new BlockPos(x, y, 4), Blocks.GOLD_BLOCK);
            }
        }
        h.runAfterDelay(150, () -> {
            double o = career(open), s = career(shielded);
            check(h, o > 1.0e-5, "unshielded pig got no dose (%.3e)", o);
            check(h, s < 0.5 * o, "2 gold blocks should attenuate: shielded %.3e vs open %.3e", s, o);
            h.succeed();
        });
    }

    private static void hazmatArmor(GameTestHelper h) {
        creativeSource(h, CENTER, 0, 0, XRAY_BQ, 0);
        Mob bare = dummy(h, EntityTypes.ZOMBIFIED_PIGLIN, CENTER.south(3));
        Mob suited = dummy(h, EntityTypes.ZOMBIFIED_PIGLIN, CENTER.north(3));
        CoreTests.equipHazmat(suited);
        h.runAfterDelay(150, () -> {
            double b = career(bare), s = career(suited);
            check(h, b > 1.0e-5, "bare mob got no dose (%.3e)", b);
            check(h, s < 0.05 * b, "full hazmat should block >95%%: suited %.3e vs bare %.3e", s, b);
            h.succeed();
        });
    }

    private static void protectionEffect(GameTestHelper h) {
        creativeSource(h, CENTER, 0, 0, XRAY_BQ, 0);
        Mob bare = dummy(h, EntityTypes.PIG, CENTER.south(3));
        Mob dosed = dummy(h, EntityTypes.PIG, CENTER.north(3));
        dosed.addEffect(new MobEffectInstance(NREffects.PROTECTION, 2000, 4));   // 0.25 + 0.15*4 = 85%
        h.runAfterDelay(150, () -> {
            double b = career(bare), p = career(dosed);
            check(h, b > 1.0e-5, "bare pig got no dose (%.3e)", b);
            check(h, p < 0.3 * b, "radiation_protection V should cut dose ~85%%: %.3e vs %.3e", p, b);
            h.succeed();
        });
    }

    // ---------------------------------------------------------------- source types

    private static void itemEntitySource(GameTestHelper h) {
        ItemEntity item = h.spawnItem(Items.LODESTONE, CENTER);
        item.setNeverPickUp();
        item.setUnlimitedLifetime();
        Mob pig = dummy(h, EntityTypes.PIG, CENTER.south(3));
        AtomicReference<BlockPos> itemPos = new AtomicReference<>();
        h.startSequence()
                .thenExecuteAfter(2, () -> check(h, sources(h).forItemEntity(item.getUUID()) instanceof ItemEntityRadSource,
                        "dropped radioactive item was not registered as a source"))
                .thenWaitUntil(() -> check(h, career(pig) > 1.0e-5, "pig near dropped item got %.3e Sv", career(pig)))
                .thenExecute(() -> {
                    itemPos.set(item.blockPosition());
                    item.discard();
                })
                .thenExecuteAfter(2, () -> {
                    check(h, sources(h).forItemEntity(item.getUUID()) == null, "item source not removed with the entity");
                    DecayGraph.WorldRadSource left = sources(h).atBlock(itemPos.get());
                    check(h, left instanceof LeftOverRadSource, "destroyed item should leave residue, got %s", left);
                })
                .thenSucceed();
    }

    private static void containerOnPlace(GameTestHelper h) {
        h.setBlock(CENTER, Blocks.CHEST);
        ChestBlockEntity chest = h.getBlockEntity(CENTER, ChestBlockEntity.class);
        chest.setItem(0, new ItemStack(Items.LODESTONE, 16));
        firePlaceEvent(h, CENTER);
        Mob pig = dummy(h, EntityTypes.PIG, CENTER.south(3));
        h.succeedWhen(() -> {
            check(h, sources(h).atBlock(h.absolutePos(CENTER)) instanceof ContainerRadSource,
                    "chest with radioactive items not registered as container source");
            check(h, career(pig) > 1.0e-6, "pig next to radioactive chest got %.3e Sv", career(pig));
        });
    }

    private static void containerUpdate(GameTestHelper h) {
        h.setBlock(CENTER, Blocks.CHEST);
        ChestBlockEntity chest = h.getBlockEntity(CENTER, ChestBlockEntity.class);
        firePlaceEvent(h, CENTER);
        h.startSequence()
                .thenExecuteAfter(60, () -> {   // initial (empty) scan has happened
                    check(h, sources(h).atBlock(h.absolutePos(CENTER)) == null, "empty chest must not be a source");
                    chest.setItem(0, new ItemStack(Items.LODESTONE, 16));
                    chest.setChanged();
                })
                .thenWaitUntil(() -> check(h, sources(h).atBlock(h.absolutePos(CENTER)) instanceof ContainerRadSource,
                        "inserting radioactive items into a tracked chest did not create a source "
                                + "(relies on BlockEntitySetChangedMixin)"))
                .thenSucceed();
    }

    private static void placedBlockSource(GameTestHelper h) {
        h.setBlock(CENTER, Blocks.LODESTONE);   // radioactive via test datapack binding
        h.succeedWhen(() -> check(h, sources(h).atBlock(h.absolutePos(CENTER)) instanceof BlockRadSource,
                "placed radioactive block was not registered as a source (relies on LevelChunkBlockChangeMixin)"));
    }

    private static void falloutContact(GameTestHelper h) {
        BlockPos dustPos = new BlockPos(3, 1, 5);
        h.setBlock(dustPos, NuclearRadiation.FALLOUT_DUST_BLOCK.get());
        Mob onDust = h.spawnWithNoFreeWill(EntityTypes.PIG, new Vec3(3.5, 1.125, 5.5));
        Mob control = dummy(h, EntityTypes.PIG, new BlockPos(8, 1, 5));
        h.runAfterDelay(150, () -> {
            double d = career(onDust), c = career(control);
            check(h, d > 3.0 * c, "pig standing in fallout dust %.3e Sv should exceed control %.3e Sv", d, c);
            h.succeed();
        });
    }

    /** Players irradiate their surroundings with carried items; other entities only irradiate themselves. */
    private static void carriedItems(GameTestHelper h) {
        Mob holder = dummy(h, EntityTypes.ZOMBIFIED_PIGLIN, new BlockPos(1, 1, 1));
        holder.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.LODESTONE));
        Mob nextToHolder = dummy(h, EntityTypes.PIG, new BlockPos(3, 1, 1));
        double[] beforePlayer = new double[1];
        AtomicReference<ServerPlayer> player = new AtomicReference<>();
        h.startSequence()
                .thenExecuteAfter(80, () -> {
                    check(h, career(holder) > 1.0e-5, "mob holding a radioactive item got %.3e Sv", career(holder));
                    beforePlayer[0] = career(nextToHolder);
                    check(h, beforePlayer[0] < 1.0e-6, "mob-held item irradiated a neighbour: %.3e Sv", beforePlayer[0]);
                    // FakePlayer drops outgoing packets, which a vanilla mock connection cannot negotiate for mod payloads.
                    ServerPlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "nr-carrier"));
                    player.set(p);
                    p.getInventory().setItem(0, new ItemStack(Items.LODESTONE));
                    Vec3 pos = h.absoluteVec(new Vec3(5.5, 1, 1.5));
                    p.snapTo(pos.x, pos.y, pos.z);
                    h.getLevel().addNewPlayer(p);
                })
                .thenExecuteAfter(80, () -> {
                    double dose = career(nextToHolder);
                    h.getLevel().removePlayerImmediately(player.get(), Entity.RemovalReason.DISCARDED);
                    check(h, dose > 1.0e-6, "player-carried item did not irradiate a neighbour (%.3e Sv)", dose);
                })
                .thenSucceed();
    }

    private static void gasCloud(GameTestHelper h) {
        BlockPos pos = h.absolutePos(CENTER);
        Vec3 center = Vec3.atCenterOf(pos);
        double radius = RadiationConfig.GAS_MAX_RADIUS.get();   // 1e14 Bq is far above the radius cap
        CreativeRadSource source = new CreativeRadSource(UUID.randomUUID(), h.getLevel().dimension(), pos,
                0, 0, XRAY_BQ, 0, h.getLevel().getGameTime());
        check(h, !sources(h).inGasCloud(center), "gas cloud present before the source");
        sources(h).register(source);
        for (Vec3 dir : new Vec3[]{new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, -1)}) {
            check(h, sources(h).inGasCloud(center.add(dir.scale(radius - 0.5))), "inside the cloud towards %s", dir);
            check(h, !sources(h).inGasCloud(center.add(dir.scale(radius + 0.5))), "outside the cloud towards %s", dir);
        }

        // A second cloud switches the index from its single-cloud shortcut to the column lookup.
        BlockPos far = pos.offset(200, 0, -200);
        sources(h).register(new CreativeRadSource(UUID.randomUUID(), h.getLevel().dimension(), far,
                0, 0, XRAY_BQ, 0, h.getLevel().getGameTime()));
        check(h, sources(h).inGasCloud(center.add(-(radius - 0.5), 0, 0)), "first cloud lost after adding a second");
        check(h, sources(h).inGasCloud(Vec3.atCenterOf(far).add(0, 0, radius - 0.5)), "second cloud not found");
        check(h, !sources(h).inGasCloud(center.add(100, 0, -100)), "gap between the clouds");

        sources(h).remove(source.getId());
        check(h, !sources(h).inGasCloud(center), "cloud remained after its source was removed in the same tick");
        h.succeed();
    }

    // ---------------------------------------------------------------- block irradiation

    private static void blockIrradiation(GameTestHelper h) {
        BlockPos src = new BlockPos(5, 2, 5);
        creativeSource(h, src, 0, 0, XRAY_BQ, 0);
        surround(h, src, Blocks.SPONGE);
        h.succeedWhen(() -> check(h, countAround(h, src, Blocks.WET_SPONGE) > 0,
                "no sponge around a %.0e Bq source turned into wet_sponge (test recipe chance 1.0)", XRAY_BQ));
    }

    static void surround(GameTestHelper h, BlockPos center, Block block) {
        for (int dx = -1; dx <= 1; dx++)
            for (int dy = -1; dy <= 1; dy++)
                for (int dz = -1; dz <= 1; dz++)
                    if (dx != 0 || dy != 0 || dz != 0) h.setBlock(center.offset(dx, dy, dz), block);
    }

    static int countAround(GameTestHelper h, BlockPos center, Block block) {
        int n = 0;
        for (int dx = -1; dx <= 1; dx++)
            for (int dy = -1; dy <= 1; dy++)
                for (int dz = -1; dz <= 1; dz++)
                    if (h.getBlockState(center.offset(dx, dy, dz)).is(block)) n++;
        return n;
    }

    /** Simulates the NeoForge placement event a player would fire (setBlock alone does not). */
    private static void firePlaceEvent(GameTestHelper h, BlockPos rel) {
        BlockPos abs = h.absolutePos(rel);
        NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(
                BlockSnapshot.create(h.getLevel().dimension(), h.getLevel(), abs),
                h.getLevel().getBlockState(abs.below()), null));
    }
}
