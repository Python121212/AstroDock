package dev.astrodock;

import java.util.ArrayList;
import java.util.List;

/** Square iron test bodies. Coordinates are relative to the center of the floor. */
final class IronFloatTestShape {
    static final int WIDTH = 5;
    static final int DEPTH = 5;
    static final int HEIGHT = 3;
    static final int LARGE_WIDTH = 35;
    static final int LARGE_DEPTH = 35;
    static final int LARGE_HEIGHT = 10;
    static final int LARGE_INITIAL_DEPTH = 8;
    static final int LARGE_MIN_WATER_DEPTH = 10;
    private static final double IRON_MASS = 4.0;
    private static final List<Cell> HOLLOW_BLOCKS = createBlocks(Mode.HOLLOW);
    private static final List<Cell> SOLID_BLOCKS = createBlocks(Mode.SOLID);
    private static final List<Cell> LARGE_BLOCKS = createBlocks(Mode.LARGE_HOLLOW);

    private IronFloatTestShape() {
    }

    enum Mode {
        HOLLOW(WIDTH, DEPTH, HEIGHT, false, 1, 1),
        SOLID(WIDTH, DEPTH, HEIGHT, true, 1, 1),
        LARGE_HOLLOW(LARGE_WIDTH, LARGE_DEPTH, LARGE_HEIGHT, false, LARGE_INITIAL_DEPTH, LARGE_MIN_WATER_DEPTH);

        private final int width;
        private final int depth;
        private final int height;
        private final boolean solid;
        private final int initialDepth;
        private final int minimumWaterDepth;

        Mode(final int width, final int depth, final int height, final boolean solid,
             final int initialDepth, final int minimumWaterDepth) {
            this.width = width;
            this.depth = depth;
            this.height = height;
            this.solid = solid;
            this.initialDepth = initialDepth;
            this.minimumWaterDepth = minimumWaterDepth;
        }

        int width() { return this.width; }
        int depth() { return this.depth; }
        int height() { return this.height; }
        boolean solid() { return this.solid; }
        int initialDepth() { return this.initialDepth; }
        int minimumWaterDepth() { return this.minimumWaterDepth; }
        boolean large() { return this == LARGE_HOLLOW; }
    }

    record Cell(int x, int y, int z) {
        Cell rotate(final boolean clockwise) {
            return clockwise ? new Cell(-this.z, this.y, this.x) : this;
        }
    }

    static Mode selection(final boolean small, final boolean solid) {
        return solid ? Mode.SOLID : small ? Mode.HOLLOW : Mode.LARGE_HOLLOW;
    }

    static int waterModeId(final Mode mode) {
        if (mode == Mode.HOLLOW) return 0;
        if (mode == Mode.LARGE_HOLLOW) return 1;
        return -1;
    }

    static Mode waterMode(final int id) {
        return switch (id) {
            case 0 -> Mode.HOLLOW;
            case 1 -> Mode.LARGE_HOLLOW;
            case -1 -> null;
            default -> throw new IllegalArgumentException("Invalid iron hull water mode: " + id);
        };
    }

    static boolean isInterior(final Mode mode, final int x, final int y, final int z) {
        return !mode.solid() && y >= 1 && y < mode.height()
                && Math.abs(x) < mode.width() / 2 && Math.abs(z) < mode.depth() / 2;
    }

    static boolean cameraInterior(final Mode mode, final double x, final double y, final double z) {
        return isInterior(mode, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    static boolean isShell(final Mode mode, final int x, final int y, final int z) {
        return y >= 0 && y < mode.height() && Math.abs(x) <= mode.width() / 2 && Math.abs(z) <= mode.depth() / 2
                && (y == 0 || Math.abs(x) == mode.width() / 2 || Math.abs(z) == mode.depth() / 2);
    }

    static boolean isOcclusionCell(final Mode mode, final int x, final int y, final int z) {
        return !mode.solid() && (isInterior(mode, x, y, z) || isShell(mode, x, y, z));
    }

    static Cell inlet(final Mode mode, final int x, final int y, final int z) {
        if (mode.solid() || y < 0 || y > mode.height() || Math.abs(x) > mode.width() / 2
                || Math.abs(z) > mode.depth() / 2) {
            return null;
        }
        final int innerX = Math.max(-mode.width() / 2 + 1, Math.min(mode.width() / 2 - 1, x));
        final int innerZ = Math.max(-mode.depth() / 2 + 1, Math.min(mode.depth() / 2 - 1, z));
        final int innerY = Math.max(1, Math.min(mode.height() - 1, y));
        return new Cell(innerX, innerY, innerZ);
    }

    static boolean connectedWater(final boolean openingWet, final boolean interiorWater) {
        return openingWet || interiorWater;
    }

    static boolean flooded(final boolean rimWet, final boolean openingWet, final boolean interiorWater) {
        return rimWet || connectedWater(openingWet, interiorWater);
    }

    static List<Cell> footprint() {
        return footprint(Mode.HOLLOW);
    }

    static List<Cell> footprint(final Mode mode) {
        final List<Cell> cells = new ArrayList<>();
        for (int y = 0; y < mode.height(); y++) {
            for (int z = -mode.depth() / 2; z <= mode.depth() / 2; z++) {
                for (int x = -mode.width() / 2; x <= mode.width() / 2; x++) {
                    cells.add(new Cell(x, y, z));
                }
            }
        }
        return List.copyOf(cells);
    }

    static List<Cell> blocks(final Mode mode) {
        return switch (mode) {
            case HOLLOW -> HOLLOW_BLOCKS;
            case SOLID -> SOLID_BLOCKS;
            case LARGE_HOLLOW -> LARGE_BLOCKS;
        };
    }

    private static List<Cell> createBlocks(final Mode mode) {
        final List<Cell> cells = new ArrayList<>();
        for (int y = 0; y < mode.height(); y++) {
            for (int z = -mode.depth() / 2; z <= mode.depth() / 2; z++) {
                for (int x = -mode.width() / 2; x <= mode.width() / 2; x++) {
                    if (mode.solid() || isShell(mode, x, y, z)) {
                        cells.add(new Cell(x, y, z));
                    }
                }
            }
        }
        return List.copyOf(cells);
    }

    static int blockCount(final Mode mode) {
        if (mode.solid()) {
            return mode.width() * mode.depth() * mode.height();
        }
        return mode.width() * mode.depth() + 2 * (mode.height() - 1) * (mode.width() + mode.depth() - 2);
    }

    static int airVolume(final Mode mode) {
        return mode.solid() ? 0 : (mode.width() - 2) * (mode.depth() - 2) * (mode.height() - 1);
    }

    static double equilibriumDraft(final Mode mode) {
        return blockCount(mode) * IRON_MASS
                / (mode.width() * mode.depth() * PhysicsAssemblerBuoyancyPhysics.WATER_DENSITY);
    }
}
