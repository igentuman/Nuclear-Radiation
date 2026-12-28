package igentuman.nr.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public class NRClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue GLOW_ENABLED;
    public static final ModConfigSpec.DoubleValue GLOW_THRESHOLD_BQ;
    public static final ModConfigSpec.DoubleValue GLOW_INTENSITY;
    public static final ModConfigSpec.IntValue DOSIMETER_OFFSET_X;
    public static final ModConfigSpec.IntValue DOSIMETER_OFFSET_Y;
    public static final ModConfigSpec.IntValue GEIGER_OFFSET_X;
    public static final ModConfigSpec.IntValue GEIGER_OFFSET_Y;

    static {
        BUILDER.push("item_glow");
        GLOW_ENABLED = BUILDER
                .comment("Enable the ionization glow post-effect on highly radioactive dropped items.")
                .define("enabled", true);
        GLOW_THRESHOLD_BQ = BUILDER
                .comment("Minimum total activity (Bq) of a dropped item for it to glow. Default 5.5e9 (5.5 GBq), mirrors world_source_min_bq.")
                .defineInRange("threshold_bq", 5.5e9, 0.0, 1.0e30);
        GLOW_INTENSITY = BUILDER
                .comment("Glow strength multiplier (0..1). Higher = brighter aura.")
                .defineInRange("intensity", 0.5, 0.0, 1.0);
        BUILDER.pop();

        BUILDER.push("hud");
        DOSIMETER_OFFSET_X = BUILDER
                .comment("Move the dosimeter bar and text in GUI pixels. Positive moves right, negative moves left.")
                .defineInRange("dosimeter_offset_x", 0, -8192, 8192);
        DOSIMETER_OFFSET_Y = BUILDER
                .comment("Move the dosimeter bar and text in GUI pixels. Positive moves down, negative moves up.")
                .defineInRange("dosimeter_offset_y", 0, -8192, 8192);
        GEIGER_OFFSET_X = BUILDER
                .comment("Move the Geiger counter text in GUI pixels. Positive moves right, negative moves left.")
                .defineInRange("geiger_offset_x", 0, -8192, 8192);
        GEIGER_OFFSET_Y = BUILDER
                .comment("Move the Geiger counter text in GUI pixels. Positive moves down, negative moves up.")
                .defineInRange("geiger_offset_y", 0, -8192, 8192);
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();
}
