package dev.astrodock;

import java.util.ArrayList;
import java.util.List;

/** A compact square iron test body. Coordinates are relative to the center of the floor. */
final class IronFloatTestShape {
    static final int WIDTH = 5;
    static final int DEPTH = 5;
    static final int HEIGHT = 3;

    private IronFloatTestShape() {
    }

    enum Mode { HOLLOW, SOLID }

    record Cell(int x, int y, int z) {
        Cell rotate(final boolean longAxisZ) {
            return longAxisZ ? new Cell(-this.z, this.y, this.x) : this;
        }
    }

    static List<Cell> footprint() {
        final List<Cell> cells = new ArrayList<>();
        for (int y = 0; y < HEIGHT; y++) {
            for (int z = -DEPTH / 2; z <= DEPTH / 2; z++) {
                for (int x = -WIDTH / 2; x <= WIDTH / 2; x++) {
                    cells.add(new Cell(x, y, z));
                }
            }
        }
        return List.copyOf(cells);
    }

    static List<Cell> blocks(final Mode mode) {
        final List<Cell> cells = new ArrayList<>();
        for (final Cell cell : footprint()) {
            if (mode == Mode.SOLID || cell.y == 0 || Math.abs(cell.x) == WIDTH / 2 || Math.abs(cell.z) == DEPTH / 2) {
                cells.add(cell);
            }
        }
        return List.copyOf(cells);
    }
}
