package dev.astrodock;

/** Separates a short punch from a held attack; survival mining itself still uses vanilla hardness. */
public final class PhysicsAssemblerHold {
    public static final int HOLD_TICKS = 5;

    private int ticks;
    private boolean started;

    /** Returns true exactly once, when an attack has been held long enough to start mining. */
    public boolean tick() {
        if (this.started) {
            return false;
        }
        this.ticks++;
        if (this.ticks < HOLD_TICKS) {
            return false;
        }
        this.started = true;
        return true;
    }

    public boolean started() {
        return this.started;
    }

    public boolean isShortClick() {
        return !this.started;
    }
}
