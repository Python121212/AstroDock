package dev.astrodock;

/** Pure range and movement rules for the iron handle. */
public final class IronHandlePhysics {
    public static final double MIN_RANGE = 1.0;
    public static final double MAX_RANGE = 5.0;
    public static final double INITIAL_SLOP = 0.75;
    public static final double HOLD_SLOP = 4.0;
    public static final double CARRY_SLOP = 2.0;
    public static final int HEARTBEAT_TICKS = 5;
    public static final int TIMEOUT_TICKS = 20;
    public static final double STIFFNESS = 240.0;
    public static final double DAMPING = 30.0;
    public static final double ANGULAR_DAMPING = 4.5;
    public static final double MAX_FORCE = 120.0;

    private IronHandlePhysics() {
    }

    public static double maximum(final double reach) {
        return Double.isFinite(reach) ? Math.max(MIN_RANGE, Math.min(MAX_RANGE, reach)) : MAX_RANGE;
    }

    public static double clampRange(final double range, final double reach) {
        if (!Double.isFinite(range)) {
            return MIN_RANGE;
        }
        return Math.max(MIN_RANGE, Math.min(maximum(reach), range));
    }

    public static double scroll(final double range, final double delta, final double reach) {
        return Double.isFinite(delta) ? clampRange(range + delta, reach) : clampRange(range, reach);
    }

    public static boolean withinReach(final double distanceSquared, final double reach, final double slop) {
        final double range = Math.max(0.0, reach) + slop;
        return Double.isFinite(distanceSquared) && distanceSquared >= 0.0 && distanceSquared <= range * range;
    }

    public static boolean timedOut(final long now, final long lastSeen) {
        return now - lastSeen >= TIMEOUT_TICKS;
    }

    public static boolean movesBody(final boolean moving, final boolean flying) {
        return moving || flying;
    }

    public static boolean canCarry(final boolean grounded, final boolean inWater, final boolean flying,
                                   final boolean climbing, final boolean standingOnBody) {
        return (grounded || inWater || flying || climbing) && !standingOnBody;
    }

    public static double carryDistance(final double range) {
        return Math.max(2.0, range);
    }

    public static double playerOffset(final double range, final double lookY) {
        return range * 0.4 + Math.max(-lookY, 0.0);
    }

    public static double playerStep(final double difference) {
        return Math.max(-2.0, Math.min(2.0, difference));
    }
}
