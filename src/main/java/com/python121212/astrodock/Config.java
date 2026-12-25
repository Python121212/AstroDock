package com.python121212.astrodock;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * AstroDock's common config.
 *
 * <p>Only the options that actually drive the mod are kept here: the
 * TaCZ toggle and the thrust multiplier. Earlier template options from
 * the MDK example (dirt logging, magic number, item list) were removed —
 * they only printed test lines at startup.</p>
 */
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue TACZ_ENABLED = BUILDER
            .comment("Whether TaCZ bullets can push and break physicalized blocks (only active when TaCZ is installed)")
            .define("taczIntegrationEnabled", true);

    public static final ModConfigSpec.DoubleValue THRUSTER_STRENGTH = BUILDER
            .comment("Multiplier for thruster/nozzle thrust (1.0 = thruster 6 m/s^2, nozzle 24 m/s^2 at full redstone signal)")
            .defineInRange("thrusterStrength", 1.0, 0.0, 10.0);

    public static final ModConfigSpec.BooleanValue SPACE_ENABLED = BUILDER
            .comment("Whether the layered atmosphere/space environment applies (height zones, sky darkening, gravity ramp, vacuum at Y=10000+)")
            .define("spaceEnabled", true);

    public static final ModConfigSpec.DoubleValue SUB_LEVEL_COUNTER_GRAVITY = BUILDER
            .comment("Upward acceleration (m/s^2) applied to sub-levels at full space height to cancel gravity; ramped from Y=4000")
            .defineInRange("subLevelCounterGravity", 9.81, 0.0, 50.0);

    static final ModConfigSpec SPEC = BUILDER.build();
}
