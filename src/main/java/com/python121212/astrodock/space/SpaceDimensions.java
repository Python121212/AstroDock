package com.python121212.astrodock.space;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Constants for the AstroDock space dimension ({@code astrodock:space}).
 *
 * <p>The dimension itself is defined by datapack JSON
 * ({@code data/astrodock/dimension_type/space.json} and
 * {@code data/astrodock/dimension/space.json}): an empty, starry void
 * with the End sky effects. Gravity inside it is zero (see
 * {@code EntityGravityMixin}), and the planets are placed by
 * {@link SpacePlanets} on first load.</p>
 */
public final class SpaceDimensions {
    /** Dimension key of the space dimension. */
    public static final ResourceKey<Level> SPACE_KEY = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("astrodock", "space"));

    /** Overworld Y at or above which a player / ship is sent to space. */
    public static final double LAUNCH_Y = 150.0;

    /** Y at which ships / players appear when they enter space. */
    public static final double SPACE_ENTRY_Y = 64.0;

    /** Space Y at or below which a player / ship is sent back to the overworld. */
    public static final double RETURN_Y = 16.0;

    /** Y at which ships / players appear when they return to the overworld. */
    public static final double OVERWORLD_RETURN_Y = 152.0;

    private SpaceDimensions() {
    }
}
