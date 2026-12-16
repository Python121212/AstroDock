package dev.astrodock;

/** Pure lever rules shared by the client interaction and its tests. */
public final class PhysicsAssemblerLever {
    public static final double UP_THRESHOLD = 0.7;
    public static final double DOWN_THRESHOLD = 0.3;
    public static final double PITCH_SENSITIVITY = 0.075;

    private PhysicsAssemblerLever() {
    }

    public static double move(final double current, final double delta) {
        return Math.max(0.0, Math.min(1.0, current + delta));
    }

    public static double fromPitch(final double pitchDelta) {
        // A negative pitch delta is mouse movement upwards.
        return -pitchDelta * PITCH_SENSITIVITY;
    }

    /** Returns null if the lever did not cross the opposite state. */
    public static Boolean decision(final double position, final boolean initiallyActive) {
        if (!initiallyActive && position >= UP_THRESHOLD) {
            return true;
        }
        if (initiallyActive && position <= DOWN_THRESHOLD) {
            return false;
        }
        return null;
    }
}
