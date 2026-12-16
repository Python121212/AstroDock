package dev.astrodock;

/** Matches Sable's synchronous split notification to the sub-level it allocates immediately afterwards. */
final class PhysicsAssemblerSplitTracker {
    private static final double POSITION_TOLERANCE_SQUARED = 1.0E-6;

    private double x;
    private double y;
    private double z;
    private boolean pending;

    void expect(final double x, final double y, final double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.pending = Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }

    boolean matches(final double x, final double y, final double z) {
        if (!this.pending || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return false;
        }
        final double dx = x - this.x;
        final double dy = y - this.y;
        final double dz = z - this.z;
        if (dx * dx + dy * dy + dz * dz > POSITION_TOLERANCE_SQUARED) {
            return false;
        }
        this.clear();
        return true;
    }

    void clear() {
        this.pending = false;
    }
}
