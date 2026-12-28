package com.python121212.astrodock.space;

/**
 * Shared altitude zone definitions and continuous atmospheric/gravity curves.
 *
 * <p>All transitions happen seamlessly in the Overworld with no dimension
 * loading. Both server physics and client sky rendering query these pure
 * static methods so they always stay in sync and allocate nothing.</p>
 *
 * <p>Altitude bands (2x scale, full space at Y = 10,000):
 * <ul>
 *   <li>{@code Y < 640}: Surface / normal atmosphere</li>
 *   <li>{@code 640 <= Y < 1,600}: Troposphere to lower stratosphere</li>
 *   <li>{@code 1,600 <= Y < 4,000}: Stratosphere</li>
 *   <li>{@code 4,000 <= Y < 7,000}: Mesosphere to thermosphere</li>
 *   <li>{@code 7,000 <= Y < 10,000}: Exosphere</li>
 *   <li>{@code Y >= 10,000}: Outer space (zero gravity)</li>
 * </ul>
 * </p>
 */
public enum AtmosphereZone {
    SURFACE,
    TROPOSPHERE,
    STRATOSPHERE,
    MESOSPHERE,
    EXOSPHERE,
    SPACE;

    public static final double TROPOSPHERE_START = 640.0;
    public static final double STRATOSPHERE_START = 1600.0;
    public static final double MESOSPHERE_START = 4000.0;
    public static final double EXOSPHERE_START = 7000.0;
    public static final double SPACE_START = 10000.0;

    /** Standard Minecraft gravity in blocks/sec^2 (0.08 blocks/tick^2 * 20^2). */
    public static final double EARTH_GRAVITY_MS2 = 32.0;

    public static AtmosphereZone getZone(double y) {
        if (y >= SPACE_START) {
            return SPACE;
        }
        if (y >= EXOSPHERE_START) {
            return EXOSPHERE;
        }
        if (y >= MESOSPHERE_START) {
            return MESOSPHERE;
        }
        if (y >= STRATOSPHERE_START) {
            return STRATOSPHERE;
        }
        if (y >= TROPOSPHERE_START) {
            return TROPOSPHERE;
        }
        return SURFACE;
    }

    /**
     * Normalized progress inside {@code [start, end]} clamped to {@code [0, 1]}.
     */
    public static double smooth01(double value, double start, double end) {
        if (value <= start) {
            return 0.0;
        }
        if (value >= end) {
            return 1.0;
        }
        double t = (value - start) / (end - start);
        return t * t * (3.0 - 2.0 * t);
    }

    /**
     * Relative gravity factor: 1.0 below stratosphere, smoothly reaching 0.0 at Y = 10,000.
     */
    public static double getGravityFactor(double y) {
        if (y <= STRATOSPHERE_START) {
            return 1.0;
        }
        if (y >= SPACE_START) {
            return 0.0;
        }
        if (y < MESOSPHERE_START) {
            // Slight reduction across the stratosphere (1.0 -> 0.85)
            return 1.0 - 0.15 * smooth01(y, STRATOSPHERE_START, MESOSPHERE_START);
        }
        if (y < EXOSPHERE_START) {
            // Mesosphere/thermosphere (0.85 -> 0.30)
            return 0.85 - 0.55 * smooth01(y, MESOSPHERE_START, EXOSPHERE_START);
        }
        // Exosphere (0.30 -> 0.0)
        return 0.30 * (1.0 - smooth01(y, EXOSPHERE_START, SPACE_START));
    }

    /**
     * Relative atmosphere density: 1.0 below Y = 640, smoothly reaching 0.0 at Y = 10,000.
     */
    public static double getAtmosphereDensity(double y) {
        if (y <= TROPOSPHERE_START) {
            return 1.0;
        }
        if (y >= SPACE_START) {
            return 0.0;
        }
        if (y < STRATOSPHERE_START) {
            return 1.0 - 0.25 * smooth01(y, TROPOSPHERE_START, STRATOSPHERE_START);
        }
        if (y < MESOSPHERE_START) {
            return 0.75 - 0.40 * smooth01(y, STRATOSPHERE_START, MESOSPHERE_START);
        }
        if (y < EXOSPHERE_START) {
            return 0.35 - 0.28 * smooth01(y, MESOSPHERE_START, EXOSPHERE_START);
        }
        return 0.07 * (1.0 - smooth01(y, EXOSPHERE_START, SPACE_START));
    }

    /**
     * How dark the sky should appear: 0.0 at surface, 1.0 in outer space.
     */
    public static float getSkyDarkness(double y) {
        if (y <= TROPOSPHERE_START) {
            return 0.0F;
        }
        if (y >= SPACE_START) {
            return 1.0F;
        }
        return (float) smooth01(y, TROPOSPHERE_START, SPACE_START);
    }

    /**
     * Starfield alpha: hidden below mesosphere, fading in sharply through exosphere to space.
     */
    public static float getStarVisibility(double y) {
        if (y <= MESOSPHERE_START) {
            return 0.0F;
        }
        if (y >= EXOSPHERE_START) {
            return 0.75F + 0.25F * (float) smooth01(y, EXOSPHERE_START, SPACE_START);
        }
        return 0.75F * (float) smooth01(y, MESOSPHERE_START, EXOSPHERE_START);
    }

    /**
     * Visibility of the distant Earth sphere when looking down from upper atmosphere / space.
     */
    public static float getEarthSphereVisibility(double y) {
        if (y <= EXOSPHERE_START) {
            return 0.0F;
        }
        if (y >= SPACE_START) {
            return 1.0F;
        }
        return (float) smooth01(y, EXOSPHERE_START, SPACE_START);
    }
}
