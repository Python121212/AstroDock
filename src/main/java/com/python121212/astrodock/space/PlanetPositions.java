package com.python121212.astrodock.space;

import net.minecraft.world.phys.Vec3;

/**
 * Fixed world positions of the rendered planets. Both planets are
 * drawn as large textured spheres at these coordinates (scaled to a
 * fixed render distance around the camera, preserving their real
 * angular size), so:
 *
 * <ul>
 *   <li>Earth sits below the normal overworld terrain. From high
 *       altitude it fills the view below; the farther away you get,
 *       the smaller and rounder it looks. Descending fades the
 *       sphere out and the real terrain takes over, so you can land
 *       back on Earth and take off again.</li>
 *   <li>The Moon is a fixed sphere out in space to the east/north.
 *       Flying toward it makes it grow until it fills the view, the
 *       same way Earth does, and players can land on its surface.</li>
 * </ul>
 *
 * <p>These are plain world coordinates shared by the server (Moon
 * surface) and the client renderer. More planets can be added here
 * later using the same pattern.</p>
 */
public final class PlanetPositions {
    /** Earth centre below the world bottom; surface top is at Y=-100. */
    public static final Vec3 EARTH_CENTER = new Vec3(0.0, -5900.0, 0.0);
    public static final double EARTH_RADIUS = 5800.0;

    /** Moon centre out in space (east and up from the spawn area). */
    public static final Vec3 MOON_CENTER = new Vec3(26000.0, 19000.0, -10000.0);
    public static final double MOON_RADIUS = 3000.0;

    private PlanetPositions() {
    }
}
