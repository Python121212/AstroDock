package dev.astrodock;

/**
 * Converts gun impacts into Sable impulses. Kept free of TACZ types so the pure math stays testable
 * on a classpath that does not include the gun mod.
 */
public final class GunImpactPhysics {
    /**
     * One bullet hit pushes like a fraction of a punch; Sable's default punch multiplier is 2.1, so
     * a short burst of fire lands about one punch worth of impulse while a single round stays light.
     */
    public static final double STRENGTH = 1.0;

    private GunImpactPhysics() {
    }

    /** Heavier structures resist more, with the same mass band (1x to 8x) the punch uses. */
    public static double strength(final double mass) {
        return STRENGTH * Math.min(8.0, Math.max(1.0, mass));
    }
}
