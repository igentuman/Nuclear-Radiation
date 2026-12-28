package igentuman.nr.gametest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;

/**
 * Test environment that wipes every Nuclear Radiation world source before and after its batch.
 * The {@code name} only makes each instance a distinct registry entry, so that vanilla puts each
 * isolated test into its own batch (batches are grouped by environment and run sequentially).
 */
public record RadiationSandbox(String name) implements TestEnvironmentDefinition<Unit> {

    public static final MapCodec<RadiationSandbox> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(RadiationSandbox::name)
    ).apply(i, RadiationSandbox::new));

    @Override
    public Unit setup(ServerLevel level) {
        TestUtil.purgeRadiation(level);
        return Unit.INSTANCE;
    }

    @Override
    public void teardown(ServerLevel level, Unit saveData) {
        TestUtil.purgeRadiation(level);
    }

    @Override
    public MapCodec<RadiationSandbox> codec() {
        return CODEC;
    }
}
