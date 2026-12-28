package com.python121212.astrodock.space;

import com.python121212.astrodock.AstroDock;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Separate {@code astrodock:space} dimension with seamless, instant
 * (no-portal-effect) transitions to and from the Overworld.
 *
 * <p>Keeping space in its own {@code minecraft:the_void} dimension avoids
 * Overworld rain/snow in space and keeps entity/block lighting inside a
 * normal Y range so players and ships never turn pitch black.</p>
 */
public final class SpaceDimension {
    public static final ResourceKey<Level> SPACE = ResourceKey.create(
            Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "space"));

    /** Altitude in Overworld where players/entities transition up into space. */
    public static final double OVERWORLD_EXIT_Y = 384.0;
    /** Arrival Y inside {@code astrodock:space} when ascending from Overworld. */
    public static final double SPACE_ARRIVAL_Y = 64.0;

    /** Altitude in {@code astrodock:space} where falling entities re-enter Overworld. */
    public static final double SPACE_ENTRY_Y = 32.0;
    /** Arrival Y inside Overworld when falling back down from space. */
    public static final double OVERWORLD_ENTRY_Y = 352.0;

    /** Overworld altitude where sky darkening and gentle low gravity begin. */
    public static final double OVERWORLD_ATMO_START_Y = 220.0;

    private SpaceDimension() {
    }

    public static boolean isSpace(Level level) {
        return level.dimension().equals(SPACE);
    }

    public static boolean isOverworld(Level level) {
        return level.dimension().equals(Level.OVERWORLD);
    }

    /**
     * Smooth 0..1 progress of how close an Overworld entity is to exiting into space.
     */
    public static float getOverworldSpaceFactor(double y) {
        return (float) AtmosphereZone.smooth01(y, OVERWORLD_ATMO_START_Y, OVERWORLD_EXIT_Y);
    }

    /**
     * Transfers any entity (player, item, mob, projectile, falling block)
     * seamlessly across the Overworld/Space boundary while preserving X, Z,
     * rotation, and velocity.
     */
    public static void transferEntity(Entity entity, ServerLevel targetLevel, double targetY) {
        Vec3 pos = new Vec3(entity.getX(), targetY, entity.getZ());
        Vec3 motion = entity.getDeltaMovement();
        float yRot = entity.getYRot();
        float xRot = entity.getXRot();
        DimensionTransition transition = new DimensionTransition(
                targetLevel,
                pos,
                motion,
                yRot,
                xRot,
                DimensionTransition.DO_NOTHING);
        entity.fallDistance = 0.0F;
        entity.changeDimension(transition);
    }
}
