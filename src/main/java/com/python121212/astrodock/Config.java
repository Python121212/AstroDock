package com.python121212.astrodock;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

// An example config class. This is not required, but it's a good idea to have one to keep your config organized.
// Demonstrates how to use Neo's config APIs
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue LOG_DIRT_BLOCK = BUILDER
            .comment("Whether to log the dirt block on common setup")
            .define("logDirtBlock", true);

    public static final ModConfigSpec.BooleanValue TACZ_ENABLED = BUILDER
            .comment("Whether TaCZ bullets can push and break physicalized blocks (only active when TaCZ is installed)")
            .define("taczIntegrationEnabled", true);

    public static final ModConfigSpec.DoubleValue THRUSTER_STRENGTH = BUILDER
            .comment("Multiplier for thruster/nozzle thrust (1.0 = thruster 6 m/s^2, nozzle 24 m/s^2 at full redstone signal)")
            .defineInRange("thrusterStrength", 1.0, 0.0, 10.0);

    public static final ModConfigSpec.IntValue MAGIC_NUMBER = BUILDER
            .comment("A magic number")
            .defineInRange("magicNumber", 42, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.ConfigValue<String> MAGIC_NUMBER_INTRODUCTION = BUILDER
            .comment("What you want the introduction message to be for the magic number")
            .define("magicNumberIntroduction", "The magic number is... ");

    // a list of strings that are treated as resource locations for items
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ITEM_STRINGS = BUILDER
            .comment("A list of items to log on common setup.")
            .defineListAllowEmpty("items", List.of("minecraft:iron_ingot"), () -> "", Config::validateItemName);

    public static final ModConfigSpec.BooleanValue SPACE_ENABLED = BUILDER
            .comment("Whether the altitude-based space environment is active (same world, no dimension loading)")
            .define("spaceEnabled", true);

    public static final ModConfigSpec.IntValue TROPOSPHERE_HEIGHT = BUILDER
            .comment("Block Y at/above which the sky starts to darken (just above the clouds).")
            .defineInRange("troposphereHeight", 320, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.IntValue STRATOSPHERE_HEIGHT = BUILDER
            .comment("Block Y of the stratosphere boundary: the sky deepens to a rich blue.")
            .defineInRange("stratosphereHeight", 800, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.IntValue MESOSPHERE_HEIGHT = BUILDER
            .comment("Block Y of the mesosphere boundary: the sky blackens and the first stars appear.")
            .defineInRange("mesosphereHeight", 2000, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.IntValue THERMOSPHERE_HEIGHT = BUILDER
            .comment("Block Y of the thermosphere boundary: near-space with a clear starfield.")
            .defineInRange("thermosphereHeight", 3500, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.IntValue SPACE_HEIGHT = BUILDER
            .comment("Block Y at/above which it is full space: zero gravity for players, counter-gravity impulses for physicalized sub-levels/ships, and a pitch black sky.")
            .defineInRange("spaceHeight", 5000, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.IntValue VACUUM_HEIGHT = BUILDER
            .comment("Block Y at/above which it is a vacuum (no breathable air; players lose air). Usually equal to spaceHeight.")
            .defineInRange("vacuumHeight", 5000, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.DoubleValue SUB_LEVEL_COUNTER_GRAVITY = BUILDER
            .comment("Gravity (m/s^2) cancelled for sub-levels in space. Tune if ships slowly sink or rise in space.")
            .defineInRange("subLevelCounterGravity", 9.81, 0.0, 30.0);

    public static final ModConfigSpec.IntValue EARTH_X = BUILDER
            .comment("Fixed world X of the visual Earth (client-side only).")
            .defineInRange("earthX", 0, -30000000, 30000000);

    public static final ModConfigSpec.IntValue EARTH_Y = BUILDER
            .comment("Fixed world Y of the visual Earth centre (client-side only). Kept well below spaceHeight so players never reach it.")
            .defineInRange("earthY", -4000, -64000000, 64000000);

    public static final ModConfigSpec.IntValue EARTH_Z = BUILDER
            .comment("Fixed world Z of the visual Earth (client-side only).")
            .defineInRange("earthZ", 0, -30000000, 30000000);

    public static final ModConfigSpec.IntValue EARTH_RADIUS = BUILDER
            .comment("Radius of the visual Earth in blocks. Larger = more massive in the sky; it shrinks with distance as you climb.")
            .defineInRange("earthRadius", 12000, 16, 1000000);

    static final ModConfigSpec SPEC = BUILDER.build();

    private static boolean validateItemName(final Object obj) {
        return obj instanceof String itemName && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(itemName));
    }
}
