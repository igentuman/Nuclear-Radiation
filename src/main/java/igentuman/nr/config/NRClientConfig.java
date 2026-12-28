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
                .comment("Apply the ionization glow to highly radioactive dropped items.")
                .define("enabled", true);
        GLOW_THRESHOLD_BQ = BUILDER
                .comment("Minimum total activity (Bq) of a dropped stack for its glow. Default 1e7 (10 MBq) includes a single fallout dust item.")
                .defineInRange("threshold_bq", 1.0e7, 0.0, 1.0e30);
        GLOW_INTENSITY = BUILDER
                .comment("Brightness of the ionization glow. Zero disables the effect.")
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
