package com.python121212.astrodock.glue;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-side copy of the glue areas for the current dimension, synced from
 * the server while the player holds Super Glue. This class is common code
 * (no client-only references) so the packet handler can safely run on both
 * sides; only the client reads it for outlines and removal hit-tests.
 */
public final class GlueAreaCache {
    private static volatile ResourceLocation dimension;
    private static volatile List<GlueData.Area> areas = List.of();

    private GlueAreaCache() {
    }

    public static void set(ResourceLocation dimension, List<GlueData.Area> newAreas) {
        GlueAreaCache.dimension = dimension;
        GlueAreaCache.areas = List.copyOf(newAreas);
    }

    public static List<GlueData.Area> get(ResourceLocation currentDimension) {
        if (currentDimension == null || !currentDimension.equals(dimension)) {
            return List.of();
        }
        return areas;
    }

    /** Optimistically drops areas containing {@code pos} after a removal request. */
    public static void removeContaining(BlockPos pos) {
        areas = areas.stream().filter(area -> !area.contains(pos)).toList();
    }
}
