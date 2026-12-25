package com.python121212.astrodock.space;

/**
 * Height zones for the layered atmosphere / space environment.
 *
 * <p>Boundaries (doubled version of the original 320-5,000 plan, so
 * complete space starts at Y=10,000):</p>
 * <ul>
 *   <li>Y &lt; 640: surface sky - not a named transition zone</li>
 *   <li>640-1,600: troposphere up to the edge of the stratosphere</li>
 *   <li>1,600-4,000: stratosphere</li>
 *   <li>4,000-7,000: mesosphere / thermosphere boundary</li>
 *   <li>7,000-10,000: exosphere, just before leaving the atmosphere</li>
 *   <li>Y &gt;= 10,000: complete space (zero gravity, vacuum)</li>
 * </ul>
 *
 * <p>Gravity weakens gradually between Y=4,000 and Y=10,000 and is
 * fully cancelled at 10,000. The sky darkens gradually from Y=640
 * upward and is black by Y=10,000.</p>
 */
public final class SpaceZones {
    public static final int ZONE_TROPOSPHERE = 0;
    public static final int ZONE_STRATOSPHERE = 1;
    public static final int ZONE_MIDDLE = 2;
    public static final int ZONE_EXOSPHERE = 3;
    public static final int ZONE_SPACE = 4;

    public static final double TROPO_START = 640.0;
    public static final double STRATO_START = 1600.0;
    public static final double MIDDLE_START = 4000.0;
    public static final double EXO_START = 7000.0;
    public static final double SPACE_HEIGHT = 10000.0;

    private static final String[] MESSAGE_KEYS = {
            "astrodock.message.space.troposphere",
            "astrodock.message.space.stratosphere",
            "astrodock.message.space.middle",
            "astrodock.message.space.exosphere",
            "astrodock.message.space.space"
    };

    private SpaceZones() {
    }

    public static int zoneAt(double y) {
        if (y < STRATO_START) {
            return ZONE_TROPOSPHERE;
        }
        if (y < MIDDLE_START) {
            return ZONE_STRATOSPHERE;
        }
        if (y < EXO_START) {
            return ZONE_MIDDLE;
        }
        if (y < SPACE_HEIGHT) {
            return ZONE_EXOSPHERE;
        }
        return ZONE_SPACE;
    }

    public static String messageKey(int zone) {
        return MESSAGE_KEYS[Math.max(0, Math.min(MESSAGE_KEYS.length - 1, zone))];
    }

    /**
     * Fraction of gravity cancelled at this height: 0 up to Y=4,000,
     * smoothly ramping to 1 (zero gravity) at Y=10,000.
     */
    public static double gravityFactor(double y) {
        if (y <= MIDDLE_START) {
            return 0.0;
        }
        if (y >= SPACE_HEIGHT) {
            return 1.0;
        }
        double t = (y - MIDDLE_START) / (SPACE_HEIGHT - MIDDLE_START);
        return smoothstep(t);
    }

    /**
     * How far the sky has darkened toward black: 0 at Y=640, then
     * through deep blue in the stratosphere up to 1 (black) at
     * Y=10,000.
     */
    public static double skyFactor(double y) {
        if (y <= TROPO_START) {
            return 0.0;
        }
        if (y >= SPACE_HEIGHT) {
            return 1.0;
        }
        if (y < STRATO_START) {
            return lerp((y - TROPO_START) / (STRATO_START - TROPO_START), 0.0, 0.25);
        }
        if (y < MIDDLE_START) {
            return lerp((y - STRATO_START) / (MIDDLE_START - STRATO_START), 0.25, 0.60);
        }
        if (y < EXO_START) {
            return lerp((y - MIDDLE_START) / (EXO_START - MIDDLE_START), 0.60, 0.85);
        }
        return lerp((y - EXO_START) / (SPACE_HEIGHT - EXO_START), 0.85, 1.0);
    }

    /** Stars fade in through the middle zone and are clear above Y=7,000. */
    public static double starFactor(double y) {
        if (y <= MIDDLE_START) {
            return 0.0;
        }
        if (y < EXO_START) {
            return lerp((y - MIDDLE_START) / (EXO_START - MIDDLE_START), 0.0, 0.7);
        }
        if (y < SPACE_HEIGHT) {
            return lerp((y - EXO_START) / (SPACE_HEIGHT - EXO_START), 0.7, 1.0);
        }
        return 1.0;
    }

    /**
     * Opacity of the rendered Earth sphere. The sphere is the
     * far-away view of the planet: while ascending it fades in
     * between Y=1,600 and Y=4,000 (covering the real terrain below,
     * which takes over again when descending), so leaving and
     * returning to Earth both look continuous.
     */
    public static double earthAlpha(double y) {
        if (y <= STRATO_START) {
            return 0.0;
        }
        if (y >= MIDDLE_START) {
            return 1.0;
        }
        return smoothstep((y - STRATO_START) / (MIDDLE_START - STRATO_START));
    }

    private static double lerp(double t, double from, double to) {
        double clamped = Math.max(0.0, Math.min(1.0, t));
        return from + (to - from) * clamped;
    }

    private static double smoothstep(double t) {
        double clamped = Math.max(0.0, Math.min(1.0, t));
        return clamped * clamped * (3.0 - 2.0 * clamped);
    }
}
