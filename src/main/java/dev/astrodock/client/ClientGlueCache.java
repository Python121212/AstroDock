package dev.astrodock.client;

import dev.astrodock.glue.GlueRegion;

import java.util.ArrayList;
import java.util.List;

/** Glued boxes as the server last described them; only used to draw the green outlines. */
public final class ClientGlueCache {
    private static List<GlueRegion> regions = List.of();

    private ClientGlueCache() {
    }

    public static void apply(final List<GlueRegion> incoming) {
        regions = new ArrayList<>(incoming);
    }

    public static List<GlueRegion> regions() {
        return regions;
    }

    public static void clear() {
        regions = List.of();
    }
}
