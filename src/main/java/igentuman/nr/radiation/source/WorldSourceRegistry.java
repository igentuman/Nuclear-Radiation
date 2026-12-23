package igentuman.nr.radiation.source;

import igentuman.nr.NuclearRadiation;
import igentuman.nr.api.AbstractWorldRadSource;
import igentuman.nr.api.DecayGraph;
import igentuman.nr.api.RadiationProfile;
import igentuman.nr.api.binding.RadiationBindings;
import igentuman.nr.config.RadiationConfig;
import igentuman.nr.radiation.simulation.GasClouds;
import igentuman.nr.registry.Isotopes;
import igentuman.nr.radiation.storage.ChunkRadiationData;
import igentuman.nr.radiation.storage.LevelRadiationData;
import igentuman.nr.radiation.storage.NRAttachments;
import igentuman.nr.radiation.simulation.RadiationSimulator;
import igentuman.nr.integration.sable.SableIntegration;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class WorldSourceRegistry {

    private static final Map<ServerLevel, WorldSourceRegistry> BY_LEVEL = new ConcurrentHashMap<>();

    public static WorldSourceRegistry get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, WorldSourceRegistry::new);
    }

    public static void unload(ServerLevel level) {
        BY_LEVEL.remove(level);
    }

    private final ServerLevel level;
    private final Map<UUID, DecayGraph.WorldRadSource> byId = new HashMap<>();
    private final Map<Long, DecayGraph.WorldRadSource> byBlock = new HashMap<>();
    private final Map<UUID, ItemEntityRadSource> byItemEntity = new HashMap<>();
    private final Map<UUID, DecayGraph.WorldRadSource> plotSources = new LinkedHashMap<>();
    private final Map<UUID, DecayGraph.WorldRadSource> gasEmitters = new HashMap<>();
    private final GasCloudIndex gasClouds = new GasCloudIndex();
    private long gasCloudTick = Long.MIN_VALUE;
    private final Set<ChunkPos> contaminatedChunks = new HashSet<>();
    private final ArrayDeque<UUID> falloutCleanup = new ArrayDeque<>();

    private WorldSourceRegistry(ServerLevel level) {
        this.level = level;
    }

    public synchronized void register(DecayGraph.WorldRadSource s) {
        if (s == null) return;
        if (Math.abs(s.activityBq()) < RadiationConfig.WORLD_SOURCE_MIN_BQ.get()) return;
        long pkey = packPos(s.getPosition());
        if (s instanceof LeftOverRadSource incoming && byBlock.get(pkey) instanceof LeftOverRadSource old) {
            if (!incoming.isItemResidue() && !old.isItemResidue()) {
                old.refresh(s.getProfile());
                updateGasEmitter(old);
                return;
            }
            remove(old.getId());
        }
        if (byId.containsKey(s.getId())) remove(s.getId());
        byId.put(s.getId(), s);
        if (s instanceof ItemEntityRadSource ie) {
            byItemEntity.put(ie.entityUuid(), ie);
        } else {
            byBlock.put(pkey, s);
        }
        updateGasEmitter(s);
        Vec3 globalPos = s.emissionCenter();
        if (SableIntegration.isInPlotGrid(level, globalPos)) {
            plotSources.put(s.getId(), s);
            globalPos = SableIntegration.projectPosition(level, globalPos);
        }
        RadiationSimulator.get().addSource(level, s, globalPos);
    }

    public synchronized void remove(UUID id) {
        DecayGraph.WorldRadSource s = byId.remove(id);
        if (s == null) return;
        plotSources.remove(id);
        removeGasEmitter(id);
        if (s instanceof ItemEntityRadSource ie) {
            byItemEntity.remove(ie.entityUuid());
        } else {
            byBlock.remove(packPos(s.getPosition()), s);
        }
        RadiationSimulator.get().removeSource(level, id);
    }

    public synchronized void tickSableSync(ServerLevel server) {
        if (plotSources.isEmpty()) return;
        for (DecayGraph.WorldRadSource s : plotSources.values()) {
            Vec3 newGlobal = SableIntegration.projectPosition(server, s.emissionCenter());
            RadiationSimulator.get().updateSourcePosition(server, s.getId(), newGlobal);
        }
    }

    public synchronized DecayGraph.WorldRadSource atBlock(BlockPos pos) {
        return byBlock.get(packPos(pos));
    }

    public synchronized ItemEntityRadSource forItemEntity(UUID entityUuid) {
        return byItemEntity.get(entityUuid);
    }

    public synchronized Collection<DecayGraph.WorldRadSource> all() {
        return new ArrayList<>(byId.values());
    }

    public synchronized int size() { return byId.size(); }

    /** Removes uranium-only leftovers saved before item residues had a lifetime. */
    public synchronized int cleanupUraniumLeftovers() {
        List<UUID> uranium = new ArrayList<>();
        for (DecayGraph.WorldRadSource source : byId.values()) {
            if (source instanceof LeftOverRadSource
                    && !source.getProfile().isEmpty()
                    && source.getProfile().isotopes().keySet().stream()
                        .allMatch(id -> id.equals(Isotopes.U_238) || id.equals(Isotopes.U_235))) {
                uranium.add(source.getId());
            }
        }
        for (UUID id : uranium) remove(id);
        if (!uranium.isEmpty()) saveToLevel();
        return uranium.size();
    }

    /** Queues fallout dust in loaded chunks for bounded removal on subsequent level ticks. */
    public synchronized int queueFalloutDustCleanup() {
        falloutCleanup.clear();
        for (DecayGraph.WorldRadSource source : byId.values()) {
            if (source instanceof BlockRadSource
                    && level.getBlockState(source.getPosition()).is(NuclearRadiation.FALLOUT_DUST_BLOCK.get())) {
                falloutCleanup.add(source.getId());
            }
        }
        return falloutCleanup.size();
    }

    public void tickFalloutDustCleanup() {
        for (int n = 0; n < 64; n++) {
            UUID id;
            DecayGraph.WorldRadSource source;
            synchronized (this) {
                id = falloutCleanup.poll();
                if (id == null) return;
                source = byId.get(id);
            }
            if (!(source instanceof BlockRadSource)) continue;
            BlockPos pos = source.getPosition();
            if (!level.getBlockState(pos).is(NuclearRadiation.FALLOUT_DUST_BLOCK.get())) continue;
            if (level.removeBlock(pos, false)) remove(id);
        }
    }

    public synchronized List<DecayGraph.WorldRadSource> queryRadius(Vec3 center, double radius) {
        if (byId.isEmpty()) return List.of();
        List<DecayGraph.WorldRadSource> out = new ArrayList<>();
        double r2 = radius * radius;
        for (DecayGraph.WorldRadSource s : byId.values()) {
            Vec3 gp = SableIntegration.projectPosition(level, s.emissionCenter());
            double dx = gp.x - center.x;
            double dy = gp.y - center.y;
            double dz = gp.z - center.z;
            if (dx * dx + dy * dy + dz * dz <= r2) out.add(s);
        }
        return out;
    }

    public synchronized boolean inGasCloud(Vec3 pos) {
        if (gasEmitters.isEmpty()) return false;
        long now = level.getGameTime();
        if (gasCloudTick != now) {
            gasClouds.clear();
            for (DecayGraph.WorldRadSource source : gasEmitters.values()) {
                if (!source.isActive()) continue;
                double radius = GasClouds.radius(source);
                if (radius <= 0.0) continue;
                Vec3 center = SableIntegration.projectPosition(level, source.emissionCenter());
                gasClouds.add(center.x, center.y, center.z, radius);
            }
            gasCloudTick = now;
        }
        return gasClouds.contains(pos.x, pos.y, pos.z);
    }

    private static final int MAX_GAS_EMITTERS = 12;

    public synchronized void emitGasParticles() {
        if (gasEmitters.isEmpty()) return;
        int emitted = 0;
        for (DecayGraph.WorldRadSource s : gasEmitters.values()) {
            if (emitted >= MAX_GAS_EMITTERS) break;
            if (!GasClouds.isGasEmitting(s)) continue;
            double r = GasClouds.radius(s);
            if (r <= 0) continue;
            Vec3 c = SableIntegration.projectPosition(level, s.emissionCenter());
            int count = Math.min(4, 1 + (int) (r / 12.0));
            double spreadXZ = Math.min(r * 0.4, 8.0);
            double spreadY = Math.min(Math.max(1.0, r * 0.25), 4.0);
            level.sendParticles(NuclearRadiation.GAS_CLOUD_PARTICLE.get(),
                    c.x, c.y, c.z, count, spreadXZ, spreadY, spreadXZ, 0.01);
            emitted++;
        }
    }

    public void tickDecay(long now, ServerLevel server) {
        List<UUID> dead = new ArrayList<>();
        double floor = Math.max(
                RadiationConfig.ACTIVITY_FLOOR_BQ.get(),
                RadiationConfig.WORLD_SOURCE_MIN_BQ.get());
        int interval = RadiationConfig.WORLD_SIM_INTERVAL_TICKS.get();
        for (DecayGraph.WorldRadSource s : all()) {
            if (now >= s.expiryGameTime()) {
                dead.add(s.getId());
                continue;
            }
            if (now % (interval * 100L) == 0 && canDepositFalloutDust(s)
                    && server.getRandom().nextFloat() > 0.90) {
                decayFalloutDust(s);
            }
            if (s instanceof AbstractWorldRadSource a) a.advanceDecay(now);
            if (!s.isActive() || Math.abs(s.activityBq()) < floor) {
                dead.add(s.getId());
            } else {
                updateGasEmitter(s);
            }
        }
        if (dead.isEmpty()) return;
        for (UUID id : dead) remove(id);
    }

    private synchronized void updateGasEmitter(DecayGraph.WorldRadSource source) {
        if (GasClouds.isGasEmitting(source)) {
            gasEmitters.put(source.getId(), source);
            gasCloudTick = Long.MIN_VALUE;
        } else {
            removeGasEmitter(source.getId());
        }
    }

    private void removeGasEmitter(UUID id) {
        if (gasEmitters.remove(id) == null) return;
        gasCloudTick = Long.MIN_VALUE;
        if (gasEmitters.isEmpty()) gasClouds.clear();
    }

    private boolean canDepositFalloutDust(DecayGraph.WorldRadSource source) {
        if (!source.contaminatesArea() || !source.isActive()
                || source.activityBq() < RadiationConfig.FALLOUT_DUST_SOURCE_MIN_BQ.get()) return false;
        return !isFalloutDustSource(source);
    }

    private boolean isFalloutDustSource(DecayGraph.WorldRadSource source) {
        if (source instanceof BlockRadSource) {
            return level.getBlockState(source.getPosition()).is(NuclearRadiation.FALLOUT_DUST_BLOCK.get());
        }
        if (source instanceof ItemEntityRadSource itemSource && itemSource.entity() != null) {
            return itemSource.entity().getItem().is(NuclearRadiation.FALLOUT_DUST_BLOCK_ITEM.get())
                    || itemSource.entity().getItem().is(NuclearRadiation.FALLOUT_DUST.get());
        }
        return false;
    }

    private void decayFalloutDust(DecayGraph.WorldRadSource s) {
        BlockPos globalPos = SableIntegration.projectBlockPos(level, s.getPosition());
        ChunkPos cp = new ChunkPos(globalPos);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
        if (chunk == null) return;
        ChunkRadiationData data = chunk.getData(NRAttachments.CHUNK_RADIATION.get());
        double dustActivity = RadiationBindings.of(NuclearRadiation.FALLOUT_DUST_BLOCK.get().defaultBlockState())
                .totalActivityBq();
        double airActivity = data.air().totalActivityBq();
        if (dustActivity <= 0.0 || airActivity < Math.max(dustActivity,
                RadiationConfig.FALLOUT_DUST_AIR_MIN_BQ.get())) return;
        BlockPos target = findFalloutDustPos(globalPos);
        if (target == null) return;
        if (!level.setBlockAndUpdate(target, NuclearRadiation.FALLOUT_DUST_BLOCK.get().defaultBlockState())) return;
        data.air().reduceAtoms(airActivity / (airActivity - dustActivity));
        data.markExpiryDirty();
        chunk.setUnsaved(true);
    }

    private BlockPos findFalloutDustPos(BlockPos origin) {
        RandomSource rand = level.random;
        for (int attempt = 0; attempt < 8; attempt++) {
            int dx = rand.nextInt(41) - 20;
            int dz = rand.nextInt(41) - 20;
            if (dx * dx + dz * dz > 100) continue;
            int x = origin.getX() + dx;
            int z = origin.getZ() + dz;
            if (!level.isLoaded(new BlockPos(x, origin.getY(), z))) continue;
            for (int y = origin.getY() + 20; y >= origin.getY() - 20; y--) {
                BlockPos target = new BlockPos(x, y, z);
                BlockPos below = target.below();
                if (level.getBlockState(target).isAir()
                        && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    return target;
                }
            }
        }
        return null;
    }

    public void tickChunkDecay(long now) {
        if (contaminatedChunks.isEmpty()) return;
        double floor = RadiationConfig.ACTIVITY_FLOOR_BQ.get();
        boolean raining = level.isRaining();
        // Chunk access can fire load events that mark more chunks contaminated.
        // Process those on the next decay tick instead of invalidating this iteration.
        for (ChunkPos cp : new ArrayList<>(contaminatedChunks)) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
            if (chunk == null) continue;
            ChunkRadiationData data = chunk.getData(NRAttachments.CHUNK_RADIATION.get());
            if (data.isEmpty()) {
                contaminatedChunks.remove(cp);
                continue;
            }
            if (raining && (!data.air().isEmpty() || !data.soil().isEmpty())) {
                int x = cp.getMinBlockX() + 8;
                int z = cp.getMinBlockZ() + 8;
                BlockPos surface = new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, 8, 8), z);
                if (level.canSeeSky(surface)) {
                    data.air().reduceAtoms(1.1111);
                    data.soil().reduceAtoms(1.001);
                }
            }
            data.air().advanceDecay(now, floor);
            data.water().advanceDecay(now, floor);
            data.soil().advanceDecay(now, floor);
            data.setLastDecayTick(now);
            data.markExpiryDirty();
            if (data.isEmpty()) contaminatedChunks.remove(cp);
            chunk.setUnsaved(true);
        }
    }

    public void markChunkContaminated(ChunkPos cp) {
        contaminatedChunks.add(cp);
    }

    public void unmarkChunkContaminated(ChunkPos cp) {
        contaminatedChunks.remove(cp);
    }

    public void setChunkRadiation(ChunkPos cp, RadiationProfile air, RadiationProfile water, RadiationProfile soil) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
        if (chunk == null) return;
        ChunkRadiationData data = chunk.getData(NRAttachments.CHUNK_RADIATION.get());
        data.setAir(air);
        data.setWater(water);
        data.setSoil(soil);
        data.setLastDecayTick(level.getGameTime());
        if (!data.isEmpty()) contaminatedChunks.add(cp);
        chunk.setUnsaved(true);
    }

    public void setChunkRadiation(BlockPos pos, RadiationProfile air, RadiationProfile water, RadiationProfile soil) {
        setChunkRadiation(new ChunkPos(pos), air, water, soil);
    }

    public void spreadContamination(long now, long intervalTicks) {
        double base = RadiationConfig.CONTAMINATION_SPREAD_FACTOR.get()*0.0000000001d;
        if (base <= 0.0) return;
        for (DecayGraph.WorldRadSource s : all()) {
            if (!s.contaminatesArea() || !s.isActive()) continue;
            if (isFalloutDustSource(s)) continue;
            ChunkPos cp = SableIntegration.projectChunkPos(level, s.getPosition());
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
            if (chunk == null) continue;
            ChunkRadiationData data = chunk.getData(NRAttachments.CHUNK_RADIATION.get());
            double scale = base * intervalTicks;
            double soilShare;
            double airShare;
            double waterShare;
            if (s instanceof FluidRadSource) {
                soilShare = 0.3; waterShare = 0.6; airShare = 0.1;
            } else if (s instanceof ItemEntityRadSource) {
                soilShare = 0.4; waterShare = 0.0; airShare = 0.6;
            } else {
                soilShare = 0.7; waterShare = 0.0; airShare = 0.3;
            }
            if (soilShare > 0)  data.soil().mergeAtoms(s.getProfile(), scale * soilShare, now);
            if (waterShare > 0) data.water().mergeAtoms(s.getProfile(), scale * waterShare, now);
            if (airShare > 0)   data.air().mergeAtoms(s.getProfile(), scale * airShare, now);
            data.setLastDecayTick(now);
            data.markExpiryDirty();
            contaminatedChunks.add(cp);
            chunk.setUnsaved(true);
        }
    }

    public synchronized void saveToLevel() {
        LevelRadiationData data = level.getData(NRAttachments.LEVEL_SOURCES.get());
        data.clear();
        for (DecayGraph.WorldRadSource s : byId.values()) {
            if (s instanceof BlockRadSource || s instanceof FluidRadSource
                    || s instanceof CreativeRadSource || s instanceof ItemEntityRadSource) {
                continue;
            }
            // Sub-level plot-grid positions are meaningless on reload once the sub-level has
            // moved — leftovers there are re-scanned from blocks when the sub-level chunk loads.
            if (SableIntegration.isInSubLevel(level, s.getPosition())) continue;
            String type;
            if (s instanceof LeftOverRadSource leftover) {
                type = leftover.isItemResidue() ? "item_leftover" : "leftover";
            } else {
                continue;
            }
            data.add(new LevelRadiationData.SourceEntry(
                    type, s.getId(), s.getDimension(), s.getPosition(),
                    s.getProfile(), s.spawnedTick(), s.contaminatesArea()));
        }
        level.setData(NRAttachments.LEVEL_SOURCES.get(), data);
    }

    public synchronized void loadFromLevel() {
        LevelRadiationData data = level.getData(NRAttachments.LEVEL_SOURCES.get());
        for (LevelRadiationData.SourceEntry e : data.sources()) {
            if (byId.containsKey(e.id())) continue;
            DecayGraph.WorldRadSource src = switch (e.type()) {
                case "leftover" -> new LeftOverRadSource(e.id(), e.dimension(), e.pos(),
                        e.profile(), e.spawnedTick(), e.contaminatesArea());
                case "item_leftover" -> new LeftOverRadSource(e.id(), e.dimension(), e.pos(),
                        e.profile(), e.spawnedTick(), e.contaminatesArea(), true);
                default -> null;
            };
            if (src != null && level.getGameTime() < src.expiryGameTime()) register(src);
        }
    }

    private static long packPos(BlockPos p) {
        return ((long) p.getX() & 0x3FFFFFFL)
                | (((long) p.getZ() & 0x3FFFFFFL) << 26)
                | (((long) p.getY() & 0xFFFL) << 52);
    }
}
