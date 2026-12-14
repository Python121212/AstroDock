package dev.astrodock;

/** Grid alignment for returning a physical assembler and its target to ordinary blocks. */
public final class PhysicsAssemblerGrid {
    private static final double TOLERANCE = 0.08;

    private PhysicsAssemblerGrid() {
    }

    /** Returns 0/1/2/3 clockwise quarter turns, or -1 when the body is not grid-aligned. */
    public static int quarterTurns(final double northX, final double northY, final double northZ,
                                   final double upX, final double upY, final double upZ) {
        if (!Double.isFinite(northX) || !Double.isFinite(northY) || !Double.isFinite(northZ)
                || !Double.isFinite(upX) || !Double.isFinite(upY) || !Double.isFinite(upZ)
                || Math.abs(upX) > TOLERANCE || Math.abs(upZ) > TOLERANCE || Math.abs(upY - 1.0) > TOLERANCE
                || Math.abs(northY) > TOLERANCE) {
            return -1;
        }
        if (Math.abs(northX) <= TOLERANCE && Math.abs(northZ + 1.0) <= TOLERANCE) {
            return 0;
        }
        if (Math.abs(northX - 1.0) <= TOLERANCE && Math.abs(northZ) <= TOLERANCE) {
            return 1;
        }
        if (Math.abs(northX) <= TOLERANCE && Math.abs(northZ - 1.0) <= TOLERANCE) {
            return 2;
        }
        if (Math.abs(northX + 1.0) <= TOLERANCE && Math.abs(northZ) <= TOLERANCE) {
            return 3;
        }
        return -1;
    }

    /** Sable's AssemblyTransform uses counter-clockwise increments. */
    public static int assemblyAngle(final int quarterTurns) {
        return (4 - quarterTurns) % 4;
    }
}
