package igentuman.nr.smoke;

import com.mojang.logging.LogUtils;
import igentuman.nr.api.DecayGraph.WorldRadSource;
import igentuman.nr.api.RadiationProfile;
import igentuman.nr.api.binding.Bindings;
import igentuman.nr.api.isotope.IsotopeRegistry;
import igentuman.nr.api.isotope.IsotopeStack;
import igentuman.nr.config.GeneralConfig;
import igentuman.nr.config.RadiationConfig;
import igentuman.nr.events.RadSourceEvents;
import igentuman.nr.radiation.source.BlockRadSource;
import igentuman.nr.radiation.source.FluidRadSource;
import igentuman.nr.radiation.source.WorldSourceRegistry;
import igentuman.nr.registry.Isotopes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Mod("nr_chunk_scan_smoke")
@GameTestHolder("nr_chunk_scan_smoke")
@PrefixGameTestTemplate(false)
public class ChunkScanSmokeTest {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ChunkPos FIXTURE_POS = new ChunkPos(12000, 12000);
    private static final int ROCK_SECTIONS = 16;
    private static final double BLOCK_ATOMS = 1e17;
    private static final double WATER_ATOMS = 2e17;
    private static final double FLOWING_WATER_ATOMS = 3e17;
    private static final Map<Block, Supplier<RadiationProfile>> TEST_BLOCK_BINDINGS = Map.of(
            Blocks.GOLD_BLOCK, () -> profile(BLOCK_ATOMS),
            Blocks.SPRUCE_SLAB, () -> profile(BLOCK_ATOMS),
            Blocks.BIRCH_SLAB, RadiationProfile::empty);
    private static final Map<Fluid, Supplier<RadiationProfile>> TEST_FLUID_BINDINGS = Map.of(
            Fluids.WATER, () -> profile(WATER_ATOMS),
            Fluids.FLOWING_WATER, () -> profile(FLOWING_WATER_ATOMS));

    @GameTest(template = "empty")
    public static void chunkScan(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        WorldSourceRegistry registry = WorldSourceRegistry.get(level);
        RadSourceEvents handler = new RadSourceEvents();
        boolean oldMaster = GeneralConfig.RADIATION_ENABLED.get();
        boolean oldBlock = RadiationConfig.BLOCK_RADIATION_ENABLED.get();
        boolean oldFluid = RadiationConfig.FLUID_RADIATION_ENABLED.get();
        double oldSourceMinimum = RadiationConfig.WORLD_SOURCE_MIN_BQ.get();
        var oldBlocks = Bindings.blocks();
        var oldFluids = Bindings.fluids();
        var oldLogs = Bindings.blockTags().get(BlockTags.LOGS);
        try {
            GeneralConfig.RADIATION_ENABLED.set(true);
            setScanOptions(true, true);
            RadiationConfig.WORLD_SOURCE_MIN_BQ.set(1.0);
            TEST_BLOCK_BINDINGS.forEach((block, binding) -> Bindings.putBlock(BuiltInRegistries.BLOCK.getKey(block), binding));
            TEST_FLUID_BINDINGS.forEach((fluid, binding) -> Bindings.putFluid(BuiltInRegistries.FLUID.getKey(fluid), binding));
            Bindings.putBlockTag(BlockTags.LOGS, () -> profile(BLOCK_ATOMS));
            Bindings.rebuild();

            verifySources(helper, level, registry, handler);
            measureRockScan(level, handler);
            verifyRockReads(helper, level, registry, handler);
            helper.succeed();
        } finally {
            removeFixtureSources(registry);
            GeneralConfig.RADIATION_ENABLED.set(oldMaster);
            setScanOptions(oldBlock, oldFluid);
            RadiationConfig.WORLD_SOURCE_MIN_BQ.set(oldSourceMinimum);
            for (Block block : TEST_BLOCK_BINDINGS.keySet()) {
                var id = BuiltInRegistries.BLOCK.getKey(block);
                if (oldBlocks.containsKey(id)) Bindings.putBlock(id, oldBlocks.get(id));
                else Bindings.removeBlock(id);
            }
            for (Fluid fluid : TEST_FLUID_BINDINGS.keySet()) {
                var id = BuiltInRegistries.FLUID.getKey(fluid);
                if (oldFluids.containsKey(id)) Bindings.putFluid(id, oldFluids.get(id));
                else Bindings.removeFluid(id);
            }
            if (oldLogs == null) Bindings.removeBlockTag(BlockTags.LOGS);
            else Bindings.putBlockTag(BlockTags.LOGS, oldLogs);
            Bindings.rebuild();
        }
    }

    private static void verifySources(GameTestHelper helper, ServerLevel level, WorldSourceRegistry registry, RadSourceEvents handler) {
        LevelChunk chunk = new LevelChunk(level, FIXTURE_POS);
        LevelChunkSection[] sections = chunk.getSections();
        sections[0].setBlockState(1, 0, 0, Blocks.OAK_LOG.defaultBlockState());
        sections[2].setBlockState(2, 0, 0, Blocks.WATER.defaultBlockState());
        sections[2].setBlockState(3, 0, 0, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 4));
        sections[2].setBlockState(4, 0, 0, waterlogged(Blocks.OAK_SLAB));
        sections[3].setBlockState(5, 0, 0, waterlogged(Blocks.SPRUCE_SLAB));
        sections[3].setBlockState(6, 0, 0, waterlogged(Blocks.BIRCH_SLAB));
        sections[4].setBlockState(0, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState());
        sections[4].setBlockState(0, 0, 0, Blocks.STONE.defaultBlockState());

        var noteStates = Blocks.NOTE_BLOCK.getStateDefinition().getPossibleStates();
        for (int i = 0; i < 257; i++) {
            sections[6].setBlockState(i & 15, i >> 8, (i >> 4) & 15, noteStates.get(i));
        }
        sections[6].setBlockState(7, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState());
        helper.assertTrue(sections[6].maybeHas(state -> false), "Fixture should use the global palette");

        var event = new ChunkEvent.Load(chunk, true);
        handler.onChunkLoad(event);
        assertSource(helper, registry, level, 0, 1, BlockRadSource.class, BLOCK_ATOMS);
        assertFluidSources(helper, registry, level);
        assertSource(helper, registry, level, 3, 5, BlockRadSource.class, BLOCK_ATOMS);
        assertSource(helper, registry, level, 6, 7, BlockRadSource.class, BLOCK_ATOMS);
        Set<WorldRadSource> sources = Set.copyOf(fixtureSources(registry));
        helper.assertValueEqual(sources.size(), 7, "Source count with both options enabled");
        handler.onChunkLoad(event);
        helper.assertValueEqual(Set.copyOf(fixtureSources(registry)), sources, "Sources after a repeated load");
        removeFixtureSources(registry);

        setScanOptions(false, true);
        handler.onChunkLoad(event);
        assertFluidSources(helper, registry, level);
        assertSource(helper, registry, level, 3, 5, FluidRadSource.class, WATER_ATOMS);
        helper.assertValueEqual(fixtureSources(registry).size(), 5, "Source count with fluid radiation only");
        removeFixtureSources(registry);

        setScanOptions(true, false);
        handler.onChunkLoad(event);
        assertSource(helper, registry, level, 0, 1, BlockRadSource.class, BLOCK_ATOMS);
        assertSource(helper, registry, level, 3, 5, BlockRadSource.class, BLOCK_ATOMS);
        assertSource(helper, registry, level, 6, 7, BlockRadSource.class, BLOCK_ATOMS);
        helper.assertValueEqual(fixtureSources(registry).size(), 3, "Source count with block radiation only");
        removeFixtureSources(registry);

        setScanOptions(false, false);
        handler.onChunkLoad(event);
        helper.assertValueEqual(fixtureSources(registry).size(), 0, "Source count with both options disabled");
        setScanOptions(true, true);
    }

    private static void assertFluidSources(GameTestHelper helper, WorldSourceRegistry registry, ServerLevel level) {
        assertSource(helper, registry, level, 2, 2, FluidRadSource.class, WATER_ATOMS);
        assertSource(helper, registry, level, 2, 3, FluidRadSource.class, FLOWING_WATER_ATOMS);
        assertSource(helper, registry, level, 2, 4, FluidRadSource.class, WATER_ATOMS);
        assertSource(helper, registry, level, 3, 6, FluidRadSource.class, WATER_ATOMS);
    }

    private static void assertSource(GameTestHelper helper, WorldSourceRegistry registry, ServerLevel level, int section,
                                     int localX, Class<? extends WorldRadSource> type, double atoms) {
        BlockPos pos = FIXTURE_POS.getBlockAt(localX, level.getMinBuildHeight() + section * 16, 0);
        WorldRadSource source = registry.atBlock(pos);
        helper.assertTrue(type.isInstance(source), "Expected " + type.getSimpleName() + " at " + pos + ", got " + source);
        helper.assertValueEqual(source.getProfile().isotopes().keySet(), Set.of(Isotopes.CO_60), "Isotopes at " + pos);
        helper.assertValueEqual(source.getProfile().get(Isotopes.CO_60).atoms(), atoms, "Atoms at " + pos);
    }

    private static void measureRockScan(ServerLevel level, RadSourceEvents handler) {
        LevelChunk chunk = new LevelChunk(level, FIXTURE_POS);
        for (int i = 0; i < ROCK_SECTIONS; i++) fillRock(chunk.getSections()[i], i);
        ChunkEvent.Load event = new ChunkEvent.Load(chunk, false);
        for (int i = 0; i < 128; i++) handler.onChunkLoad(event);

        int loadsPerBatch = 32;
        long[] batchNanos = new long[21];
        for (int i = 0; i < batchNanos.length; i++) {
            long start = System.nanoTime();
            for (int load = 0; load < loadsPerBatch; load++) handler.onChunkLoad(event);
            batchNanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(batchNanos);
        double nanosPerMicrosecondPerBatch = 1000.0 * loadsPerBatch;
        LOGGER.info("Chunk scan smoke timing ({} warmed loads, {} batches of {}): median {} us/load, p90 {} us/load",
                128, batchNanos.length, loadsPerBatch, batchNanos[10] / nanosPerMicrosecondPerBatch,
                batchNanos[18] / nanosPerMicrosecondPerBatch);
    }

    private static void verifyRockReads(GameTestHelper helper, ServerLevel level, WorldSourceRegistry registry, RadSourceEvents handler) {
        LevelChunk chunk = new LevelChunk(level, FIXTURE_POS);
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        List<CountingSection> sections = new ArrayList<>();
        for (int i = 0; i < ROCK_SECTIONS; i++) {
            CountingSection section = new CountingSection(biomes);
            fillRock(section, i);
            chunk.getSections()[i] = section;
            sections.add(section);
        }
        handler.onChunkLoad(new ChunkEvent.Load(chunk, false));
        int reads = sections.stream().mapToInt(section -> section.reads).sum();
        int expectedReads = Boolean.getBoolean("nr.chunkScanBaseline") ? ROCK_SECTIONS * LevelChunkSection.SECTION_SIZE : 0;
        LOGGER.info("Chunk scan smoke work: {} position reads across {} unbound rock sections", reads, ROCK_SECTIONS);
        helper.assertValueEqual(fixtureSources(registry).size(), 0, "Sources registered in unbound rock");
        helper.assertValueEqual(reads, expectedReads, "Position reads in unbound rock");
    }

    private static void fillRock(LevelChunkSection section, int sectionIndex) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState granite = Blocks.GRANITE.defaultBlockState();
        for (int x = 0; x < 16; x++) {
            BlockState state = sectionIndex % 2 == 0 || x < 8 ? stone : granite;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) section.setBlockState(x, y, z, state, false);
            }
        }
    }

    private static BlockState waterlogged(Block slab) {
        return slab.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true);
    }

    private static RadiationProfile profile(double atoms) {
        RadiationProfile profile = RadiationProfile.empty();
        profile.put(new IsotopeStack(IsotopeRegistry.get(Isotopes.CO_60), atoms, 0));
        return profile;
    }

    private static void setScanOptions(boolean blockEnabled, boolean fluidEnabled) {
        RadiationConfig.BLOCK_RADIATION_ENABLED.set(blockEnabled);
        RadiationConfig.FLUID_RADIATION_ENABLED.set(fluidEnabled);
    }

    private static List<WorldRadSource> fixtureSources(WorldSourceRegistry registry) {
        return registry.all().stream().filter(source -> new ChunkPos(source.getPosition()).equals(FIXTURE_POS)).toList();
    }

    private static void removeFixtureSources(WorldSourceRegistry registry) {
        fixtureSources(registry).forEach(source -> registry.remove(source.getId()));
    }

    private static final class CountingSection extends LevelChunkSection {
        private int reads;

        private CountingSection(Registry<Biome> biomes) {
            super(biomes);
        }

        @Override
        public BlockState getBlockState(int x, int y, int z) {
            reads++;
            return super.getBlockState(x, y, z);
        }
    }
}
