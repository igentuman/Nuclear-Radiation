package igentuman.nr.gametest;

import igentuman.nr.NuclearRadiation;
import igentuman.nr.api.RadiationProfile;
import igentuman.nr.api.isotope.IsotopeStack;
import igentuman.nr.block.CreativeRadSourceBlockEntity;
import igentuman.nr.radiation.simulation.containers.ContainerRadiationTicker;
import igentuman.nr.radiation.source.WorldSourceRegistry;
import igentuman.nr.radiation.storage.EntityRadiationData;
import igentuman.nr.radiation.storage.NRAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.Optional;

final class TestUtil {

    /** Default probe isotope shipped by the test datapack: pure x-ray, static, 1e24 atoms ~ 1.1e13 Bq. */
    static final String HOT = "nr_gametest:hot";

    private TestUtil() {}

    /** Removes every registered world source in the level and forgets tracked containers. */
    static void purgeRadiation(ServerLevel level) {
        WorldSourceRegistry reg = WorldSourceRegistry.get(level);
        for (var source : reg.all()) {
            reg.remove(source.getId());
        }
        ContainerRadiationTicker.unloadLevel(level);
    }

    static void check(GameTestHelper h, boolean condition, String fmt, Object... args) {
        if (!condition) {
            throw h.assertionException(Component.literal(String.format(Locale.ROOT, fmt, args)));
        }
    }

    static void near(GameTestHelper h, double actual, double expected, String what) {
        double tol = Math.max(1.0e-6, Math.abs(expected) * 1.0e-3);
        check(h, Math.abs(actual - expected) <= tol, "%s: expected %s, got %s", what, expected, actual);
    }

    static EntityRadiationData rad(LivingEntity entity) {
        return entity.getData(NRAttachments.ENTITY_RADIATION.get());
    }

    static double career(LivingEntity entity) {
        return rad(entity).svTotalCareer();
    }

    /** A stationary (no AI) mob standing on the floor block at the given relative column. */
    static <T extends Mob> T dummy(GameTestHelper h, EntityType<T> type, BlockPos relFeet) {
        T mob = h.spawnWithNoFreeWill(type, new Vec3(relFeet.getX() + 0.5, relFeet.getY(), relFeet.getZ() + 0.5));
        mob.setPersistenceRequired();
        return mob;
    }

    /** Places a creative radiation source and configures its per-channel activity (Bq). */
    static CreativeRadSourceBlockEntity creativeSource(GameTestHelper h, BlockPos rel,
                                                       double alpha, double beta, double xray, double neutron) {
        h.setBlock(rel, NuclearRadiation.CREATIVE_RAD_SOURCE_BLOCK.get());
        CreativeRadSourceBlockEntity be = h.getBlockEntity(rel, CreativeRadSourceBlockEntity.class);
        be.applyConfig(alpha, beta, xray, neutron);
        return be;
    }

    static WorldSourceRegistry sources(GameTestHelper h) {
        return WorldSourceRegistry.get(h.getLevel());
    }

    static double atoms(RadiationProfile profile, String isotopeId) {
        IsotopeStack stack = profile.get(isotopeId);
        return stack == null ? 0.0 : stack.atoms();
    }

    static Optional<RecipeHolder<?>> recipe(GameTestHelper h, String id) {
        for (RecipeHolder<?> holder : h.getLevel().recipeAccess().getRecipes()) {
            if (holder.id().identifier().toString().equals(id)) return Optional.of(holder);
        }
        return Optional.empty();
    }

    @SuppressWarnings("unchecked")
    static <R extends Recipe<?>> R recipeValue(GameTestHelper h, String id, Class<R> type) {
        RecipeHolder<?> holder = recipe(h, id).orElseThrow(
                () -> h.assertionException(Component.literal("recipe not loaded: " + id)));
        check(h, type.isInstance(holder.value()), "recipe %s is %s, expected %s",
                id, holder.value().getClass().getSimpleName(), type.getSimpleName());
        return (R) holder.value();
    }
}
