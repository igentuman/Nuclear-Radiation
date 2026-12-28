package igentuman.nr.gametest;

import igentuman.nr.api.DecayGraph.WorldRadSource;
import igentuman.nr.api.RadiationProfile;
import igentuman.nr.api.binding.Bindings;
import igentuman.nr.api.isotope.IsotopeRegistry;
import igentuman.nr.api.isotope.IsotopeStack;
import igentuman.nr.config.RadiationConfig;
import igentuman.nr.events.RadSourceEvents;
import igentuman.nr.radiation.source.BlockRadSource;
import igentuman.nr.radiation.source.FluidRadSource;
import igentuman.nr.radiation.source.WorldSourceRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static igentuman.nr.gametest.NRGameTests.isolated;
import static igentuman.nr.gametest.TestUtil.*;

/** Chunk-load source scan, run against a detached chunk so that its content is fully controlled. */
final class ChunkScanTests {

    private static final ChunkPos FIXTURE_POS = new ChunkPos(12000, 12000);
    private static final int ROCK_SECTIONS = 16;
    private static final double BLOCK_ATOMS = 1.0e24;
    private static final double WATER_ATOMS = 2.0e24;
    private static final double FLOWING_WATER_ATOMS = 3.0e24;
    private static final Map<Block, Supplier<RadiationProfile>> TEST_BLOCKS = Map.of(
            Blocks.GOLD_BLOCK, () -> profile(BLOCK_ATOMS),
            Blocks.SPRUCE_SLAB, () -> profile(BLOCK_ATOMS),
            Blocks.BIRCH_SLAB, RadiationProfile::empty);
    private static final Map<Fluid, Supplier<RadiationProfile>> TEST_FLUIDS = Map.of(
            Fluids.WATER, () -> profile(WATER_ATOMS),
            Fluids.FLOWING_WATER, () -> profile(FLOWING_WATER_ATOMS));

    private ChunkScanTests() {}

    static void register() {
        isolated("world/chunk_scan_finds_all_sources", 20, h -> withBindings(h, ChunkScanTests::findsSources));
        isolated("world/chunk_scan_skips_unbound_sections", 20, h -> withBindings(h, ChunkScanTests::skipsRock));
    }

    /** The bindings are global, so they must be restored even when an assertion fails. */
    private static void withBindings(GameTestHelper h, Consumer<GameTestHelper> test) {
        boolean oldBlock = RadiationConfig.BLOCK_RADIATION_ENABLED.get();
        boolean oldFluid = RadiationConfig.FLUID_RADIATION_ENABLED.get();
        var oldBlocks = Bindings.blocks();
        var oldFluids = Bindings.fluids();
        var oldLogs = Bindings.blockTags().get(BlockTags.LOGS);
        try {
            TEST_BLOCKS.forEach((block, binding) -> Bindings.putBlock(BuiltInRegistries.BLOCK.getKey(block), binding));
            TEST_FLUIDS.forEach((fluid, binding) -> Bindings.putFluid(BuiltInRegistries.FLUID.getKey(fluid), binding));
            Bindings.putBlockTag(BlockTags.LOGS, () -> profile(BLOCK_ATOMS));
            Bindings.rebuild();
            setScanOptions(true, true);
            test.accept(h);
        } finally {
            removeFixtureSources(sources(h));
            setScanOptions(oldBlock, oldFluid);
            for (Block block : TEST_BLOCKS.keySet()) {
                var id = BuiltInRegistries.BLOCK.getKey(block);
                if (oldBlocks.containsKey(id)) Bindings.putBlock(id, oldBlocks.get(id));
                else Bindings.removeBlock(id);
            }
            for (Fluid fluid : TEST_FLUIDS.keySet()) {
                var id = BuiltInRegistries.FLUID.getKey(fluid);
                if (oldFluids.containsKey(id)) Bindings.putFluid(id, oldFluids.get(id));
                else Bindings.removeFluid(id);
            }
            if (oldLogs == null) Bindings.removeBlockTag(BlockTags.LOGS);
            else Bindings.putBlockTag(BlockTags.LOGS, oldLogs);
            Bindings.rebuild();
        }
        h.succeed();
    }

    private static void fillFixture(GameTestHelper h, LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        sections[0].setBlockState(1, 0, 0, Blocks.OAK_LOG.defaultBlockState());
        sections[2].setBlockState(2, 0, 0, Blocks.WATER.defaultBlockState());
        sections[2].setBlockState(3, 0, 0, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 4));
        sections[2].setBlockState(4, 0, 0, waterlogged(Blocks.OAK_SLAB));
        sections[3].setBlockState(5, 0, 0, waterlogged(Blocks.SPRUCE_SLAB));
        sections[3].setBlockState(6, 0, 0, waterlogged(Blocks.BIRCH_SLAB));
        // Replaced block: the palette still lists gold, but no position holds it.
        sections[4].setBlockState(0, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState());
        sections[4].setBlockState(0, 0, 0, Blocks.STONE.defaultBlockState());

        // More than 256 distinct states switch the section to the global palette.
        var noteStates = Blocks.NOTE_BLOCK.getStateDefinition().getPossibleStates();
        for (int i = 0; i < 257; i++) {
            sections[6].setBlockState(i & 15, i >> 8, (i >> 4) & 15, noteStates.get(i));
        }
        sections[6].setBlockState(7, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState());
        check(h, sections[6].maybeHas(state -> false), "fixture should use the global palette");
    }

    private static void findsSources(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        WorldSourceRegistry registry = sources(h);
        RadSourceEvents handler = new RadSourceEvents();
        LevelChunk chunk = new LevelChunk(level, FIXTURE_POS);
        fillFixture(h, chunk);

        var event = new ChunkEvent.Load(chunk, true);
        handler.onChunkLoad(event);
        assertSource(h, 0, 1, BlockRadSource.class, BLOCK_ATOMS);
        assertFluidSources(h);
        assertSource(h, 3, 5, BlockRadSource.class, BLOCK_ATOMS);
        assertSource(h, 6, 7, BlockRadSource.class, BLOCK_ATOMS);
        Set<WorldRadSource> found = Set.copyOf(fixtureSources(registry));
        h.assertValueEqual(found.size(), 7, "source count with both options enabled");
        handler.onChunkLoad(event);
        h.assertValueEqual(Set.copyOf(fixtureSources(registry)), found, "sources after a repeated load");
        removeFixtureSources(registry);

        setScanOptions(false, true);
        handler.onChunkLoad(event);
        assertFluidSources(h);
        assertSource(h, 3, 5, FluidRadSource.class, WATER_ATOMS);
        h.assertValueEqual(fixtureSources(registry).size(), 5, "source count with fluid radiation only");
        removeFixtureSources(registry);

        setScanOptions(true, false);
        handler.onChunkLoad(event);
        h.assertValueEqual(fixtureSources(registry).size(), 3, "source count with block radiation only");
        removeFixtureSources(registry);

        setScanOptions(false, false);
        handler.onChunkLoad(event);
        h.assertValueEqual(fixtureSources(registry).size(), 0, "source count with both options disabled");
    }

    private static void skipsRock(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        LevelChunk chunk = new LevelChunk(level, FIXTURE_POS);
        List<CountingSection> sections = new ArrayList<>();
        for (int i = 0; i < ROCK_SECTIONS; i++) {
            CountingSection section = new CountingSection(level.palettedContainerFactory());
            for (int x = 0; x < 16; x++) {
                BlockState state = (x < 8 ? Blocks.STONE : Blocks.GRANITE).defaultBlockState();
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) section.setBlockState(x, y, z, state, false);
                }
            }
            chunk.getSections()[i] = section;
            sections.add(section);
        }
        RadSourceEvents handler = new RadSourceEvents();
        handler.onChunkLoad(new ChunkEvent.Load(chunk, false));
        h.assertValueEqual(sections.stream().mapToInt(s -> s.reads).sum(), 0, "position reads in unbound rock");

        // Proves that the counter observes the scan: a section with a candidate is read in full.
        sections.getFirst().setBlockState(0, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState(), false);
        handler.onChunkLoad(new ChunkEvent.Load(chunk, false));
        h.assertValueEqual(sections.stream().mapToInt(s -> s.reads).sum(), 4096, "position reads with one bound section");
    }

    private static void assertFluidSources(GameTestHelper h) {
        assertSource(h, 2, 2, FluidRadSource.class, WATER_ATOMS);
        assertSource(h, 2, 3, FluidRadSource.class, FLOWING_WATER_ATOMS);
        assertSource(h, 2, 4, FluidRadSource.class, WATER_ATOMS);
        assertSource(h, 3, 6, FluidRadSource.class, WATER_ATOMS);
    }

    private static void assertSource(GameTestHelper h, int section, int localX,
                                     Class<? extends WorldRadSource> type, double atoms) {
        BlockPos pos = FIXTURE_POS.getBlockAt(localX, h.getLevel().getMinY() + section * 16, 0);
        WorldRadSource source = sources(h).atBlock(pos);
        check(h, type.isInstance(source), "expected %s at %s, got %s", type.getSimpleName(), pos, source);
        near(h, atoms(source.getProfile(), HOT), atoms, "atoms at " + pos);
    }

    private static BlockState waterlogged(Block slab) {
        return slab.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true);
    }

    private static RadiationProfile profile(double atoms) {
        RadiationProfile profile = RadiationProfile.empty();
        profile.put(new IsotopeStack(IsotopeRegistry.get(HOT), atoms, 0));
        return profile;
    }

    private static void setScanOptions(boolean blockEnabled, boolean fluidEnabled) {
        RadiationConfig.BLOCK_RADIATION_ENABLED.set(blockEnabled);
        RadiationConfig.FLUID_RADIATION_ENABLED.set(fluidEnabled);
    }

    private static List<WorldRadSource> fixtureSources(WorldSourceRegistry registry) {
        return registry.all().stream()
                .filter(source -> ChunkPos.containing(source.getPosition()).equals(FIXTURE_POS)).toList();
    }

    private static void removeFixtureSources(WorldSourceRegistry registry) {
        fixtureSources(registry).forEach(source -> registry.remove(source.getId()));
    }

    private static final class CountingSection extends LevelChunkSection {
        private int reads;

        private CountingSection(PalettedContainerFactory factory) {
            super(factory);
        }

        @Override
        public BlockState getBlockState(int x, int y, int z) {
            reads++;
            return super.getBlockState(x, y, z);
        }
    }
}
