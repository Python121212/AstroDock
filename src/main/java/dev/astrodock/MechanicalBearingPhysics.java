package dev.astrodock;

/** Pure rotation rules for the redstone mechanical bearing. */
public final class MechanicalBearingPhysics {
    /** 90 degrees per second: one full turn in four seconds. */
    public static final double SPIN_SPEED = Math.PI / 2.0;
    public static final double QUARTER_TURN = Math.PI / 2.0;
    public static final double SETTLE_EPSILON = Math.toRadians(0.5);
    public static final double STIFFNESS = 240.0;
    public static final double DAMPING = 30.0;
    public static final double MAX_FORCE = 120.0;

    private MechanicalBearingPhysics() {
    }

    /** Integrates the spin target forward while powered; time never runs backwards. */
    public static double advance(final double target, final double timeStep) {
        return target + SPIN_SPEED * Math.max(0.0, timeStep);
    }

    /** The nearest right angle to settle at when power is cut. */
    public static double settleTarget(final double angle) {
        return Math.rint(angle / QUARTER_TURN) * QUARTER_TURN;
    }

    public static boolean settled(final double angle, final double target) {
        return Math.abs(angle - target) <= SETTLE_EPSILON;
    }

    /**
     * Continues a spin angle from {@code previous} to a freshly measured {@code raw} value. The engine
     * may flip the quaternion sign (q and -q are the same rotation, which reads as a spurious half turn),
     * so the half-turn branches are considered and the closest one wins; normal wrap-around at ±π is
     * handled by the same closest-branch choice.
     */
    public static double unwrap(final double previous, final double raw) {
        double bestDelta = wrapPi(raw - previous);
        final double flipped = wrapPi(raw + Math.PI - previous);
        if (Math.abs(flipped) < Math.abs(bestDelta)) {
            bestDelta = flipped;
        }
        final double flippedBack = wrapPi(raw - Math.PI - previous);
        if (Math.abs(flippedBack) < Math.abs(bestDelta)) {
            bestDelta = flippedBack;
        }
        return previous + bestDelta;
    }

    private static double wrapPi(final double delta) {
        return delta - Math.rint(delta / (2.0 * Math.PI)) * (2.0 * Math.PI);
    }
}
