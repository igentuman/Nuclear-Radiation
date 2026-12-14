package igentuman.nr.events;

import igentuman.nr.config.RadiationConfig;
import igentuman.nr.radiation.simulation.entity.EntityDoseProcessor;
import igentuman.nr.radiation.simulation.entity.EntityIgnoreFilter;
import igentuman.nr.radiation.simulation.inventory.InventoryRadCache;
import igentuman.nr.radiation.storage.EntityRadiationData;
import igentuman.nr.radiation.storage.NRAttachments;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import com.google.common.collect.Lists;
import java.util.List;

public class EntityExposureEvents {

    @SubscribeEvent
    public void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel server)) return;
        if (!RadiationConfig.masterEnabled()) return;
        long now = server.getGameTime();
        int interval = RadiationConfig.ENTITY_SIM_INTERVAL_TICKS.get();
        boolean stagger = RadiationConfig.STAGGER_ENTITIES.get() && interval > 1;

        if (!stagger && now % interval != 0) return;
        List<Entity> entities = Lists.newArrayList(server.getAllEntities());

        int bucket = Math.floorMod(now, interval);
        List<EntityDoseProcessor.PlayerEmitter> emitters = null;
        for (Entity entity : entities) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (stagger && Math.floorMod(living.getId(), interval) != bucket) continue;
            if (!living.isAlive() || living.level() != server || EntityIgnoreFilter.shouldSkip(living)) continue;
            if (emitters == null) {
                emitters = EntityDoseProcessor.collectPlayerEmitters(server, now);
            }
            EntityDoseProcessor.tick(server, living, now, interval, emitters);
        }
    }

    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof LivingEntity living) {
            InventoryRadCache.drop(living.getUUID());
        }
    }

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered()) return;
        EntityRadiationData data = event.getEntity().getData(NRAttachments.ENTITY_RADIATION.get());
        data.setSvTotalCareer(Math.max(0.0, data.svTotalCareer() / 2.0));
    }
}
