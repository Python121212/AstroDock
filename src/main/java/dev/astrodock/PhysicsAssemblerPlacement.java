package dev.astrodock;

import java.util.function.Predicate;

/** Chooses the suction direction without depending on Minecraft's runtime in unit tests. */
public final class PhysicsAssemblerPlacement {
    private static final double MAX_VERTICAL_LOOK = 0.65;
    private static final double MIN_ALIGNMENT = 0.2;
    private static final double NEAR_HORIZONTAL = 0.15;
    private static final double EPSILON = 1.0E-9;

    private PhysicsAssemblerPlacement() {
    }

    public static Face facing(final Face clicked, final double lookX, final double lookY, final double lookZ,
                              final Predicate<Face> target) {
        final Face towardClicked = clicked.opposite();
        if (!Double.isFinite(lookX) || !Double.isFinite(lookY) || !Double.isFinite(lookZ)) {
            return towardClicked;
        }
        if (clicked.y == 0 && target.test(towardClicked)) {
            // A side face is already an explicit target (and keeps wall placement unchanged).
            return towardClicked;
        }
        final double length = Math.sqrt(lookX * lookX + lookY * lookY + lookZ * lookZ);
        if (length < EPSILON) {
            return towardClicked;
        }
        final double x = lookX / length;
        final double y = lookY / length;
        final double z = lookZ / length;
        if (clicked.y != 0 && y * towardClicked.y > MAX_VERTICAL_LOOK) {
            // Looking down at a floor/up at a ceiling means that clicked block is the target.
            return towardClicked;
        }

        final double horizontalLength = Math.hypot(x, z);
        Face best = null;
        double bestAlignment = MIN_ALIGNMENT;
        for (final Face face : Face.values()) {
            if (face == towardClicked || face.y != 0 && clicked.y != 0) {
                continue;
            }
            if (face.y == 0 && (horizontalLength < EPSILON || Math.abs(y) > MAX_VERTICAL_LOOK)) {
                continue;
            }
            if (!target.test(face)) {
                continue;
            }
            final double alignment = face.y == 0
                    ? (face.x * x + face.z * z) / horizontalLength
                    : face.y * y;
            if (alignment > bestAlignment + EPSILON) {
                best = face;
                bestAlignment = alignment;
            }
        }

        if (clicked.y != 0 && target.test(clicked)) {
            final double alignment = clicked.y * y;
            // The opposite vertical neighbor may be the target when the player is looking at it,
            // or nearly horizontally at it rather than at the floor/ceiling they clicked.
            if (alignment >= -NEAR_HORIZONTAL && (best == null || alignment > bestAlignment + EPSILON)) {
                best = clicked;
            }
        }
        return best == null ? towardClicked : best;
    }

    public enum Face {
        DOWN(0, -1, 0),
        UP(0, 1, 0),
        NORTH(0, 0, -1),
        EAST(1, 0, 0),
        SOUTH(0, 0, 1),
        WEST(-1, 0, 0);

        final int x;
        final int y;
        final int z;

        Face(final int x, final int y, final int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Face opposite() {
            return switch (this) {
                case DOWN -> UP;
                case UP -> DOWN;
                case NORTH -> SOUTH;
                case EAST -> WEST;
                case SOUTH -> NORTH;
                case WEST -> EAST;
            };
        }
    }
}
