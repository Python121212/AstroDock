package dev.astrodock;

import java.util.ArrayList;
import java.util.List;

/** Finds dry, enclosed air in a voxel structure, including open-topped hulls with a floor. */
final class PhysicsAssemblerCavity {
    static final int WEST = 1;
    static final int EAST = 1 << 1;
    static final int DOWN = 1 << 2;
    static final int UP = 1 << 3;
    static final int NORTH = 1 << 4;
    static final int SOUTH = 1 << 5;
    static final int ALL_FACES = WEST | EAST | DOWN | UP | NORTH | SOUTH;

    private static final int[] DX = {-1, 1, 0, 0, 0, 0};
    private static final int[] DY = {0, 0, -1, 1, 0, 0};
    private static final int[] DZ = {0, 0, 0, 0, -1, 1};
    private static final int[] FACES = {WEST, EAST, DOWN, UP, NORTH, SOUTH};
    private static final int[] OPPOSITE = {1, 0, 3, 2, 5, 4};
    private static final int[] HORIZONTAL = {0, 1, 4, 5};
    private static final int[] HORIZONTAL_AND_UP = {0, 1, 3, 4, 5};

    private PhysicsAssemblerCavity() {
    }

    /** Occupied cells are never counted as air; face masks describe which sides block water. */
    record Cell(boolean occupied, int faces) {}

    /** Tracks full voxel faces from axis-aligned collision boxes, without changing their shape. */
    static final class FaceCoverage {
        private static final double EPSILON = 1.0e-7;
        private final List<List<Rectangle>> faces = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>());

        void addBox(final double minX, final double minY, final double minZ,
                    final double maxX, final double maxY, final double maxZ) {
            if (maxX - minX <= EPSILON || maxY - minY <= EPSILON || maxZ - minZ <= EPSILON) {
                return;
            }
            if (minX <= EPSILON) this.add(0, minY, maxY, minZ, maxZ);
            if (maxX >= 1.0 - EPSILON) this.add(1, minY, maxY, minZ, maxZ);
            if (minY <= EPSILON) this.add(2, minX, maxX, minZ, maxZ);
            if (maxY >= 1.0 - EPSILON) this.add(3, minX, maxX, minZ, maxZ);
            if (minZ <= EPSILON) this.add(4, minX, maxX, minY, maxY);
            if (maxZ >= 1.0 - EPSILON) this.add(5, minX, maxX, minY, maxY);
        }

        int faces() {
            int faces = 0;
            for (int direction = 0; direction < 6; direction++) {
                if (coversFace(this.faces.get(direction))) {
                    faces |= FACES[direction];
                }
            }
            return faces;
        }

        private void add(final int direction, final double minA, final double maxA, final double minB, final double maxB) {
            final double a0 = Math.max(0.0, minA);
            final double a1 = Math.min(1.0, maxA);
            final double b0 = Math.max(0.0, minB);
            final double b1 = Math.min(1.0, maxB);
            if (a1 - a0 > EPSILON && b1 - b0 > EPSILON) {
                this.faces.get(direction).add(new Rectangle(a0, a1, b0, b1));
            }
        }

        private static boolean coversFace(final List<Rectangle> rectangles) {
            if (rectangles.isEmpty()) {
                return false;
            }
            final List<Double> edges = new ArrayList<>();
            edges.add(0.0);
            edges.add(1.0);
            for (final Rectangle rectangle : rectangles) {
                edges.add(rectangle.minA());
                edges.add(rectangle.maxA());
            }
            edges.sort(Double::compare);
            for (int i = 1; i < edges.size(); i++) {
                final double start = edges.get(i - 1);
                final double end = edges.get(i);
                if (end - start <= EPSILON) continue;
                final double mid = (start + end) * 0.5;
                final List<Rectangle> active = new ArrayList<>();
                for (final Rectangle rectangle : rectangles) {
                    if (rectangle.minA() <= mid && rectangle.maxA() >= mid) active.add(rectangle);
                }
                active.sort((a, b) -> Double.compare(a.minB(), b.minB()));
                double covered = 0.0;
                for (final Rectangle rectangle : active) {
                    if (rectangle.minB() > covered + EPSILON) return false;
                    covered = Math.max(covered, rectangle.maxB());
                    if (covered >= 1.0 - EPSILON) break;
                }
                if (covered < 1.0 - EPSILON) return false;
            }
            return true;
        }

        private record Rectangle(double minA, double maxA, double minB, double maxB) {}
    }

    /** A contiguous vertical run of dry air. Rim is exclusive and only relevant to open hulls. */
    record Cavity(int x, int z, int minY, int maxY, boolean sealed, int rimY) {}

    static List<Cavity> find(final int width, final int height, final int depth, final Cell[] cells) {
        if (width <= 0 || height <= 0 || depth <= 0 || cells.length != (long) width * height * depth) {
            throw new IllegalArgumentException("Invalid cavity grid");
        }
        final int size = cells.length;
        final boolean[] exterior = new boolean[size];
        final boolean[] bottomExterior = new boolean[size];
        final boolean[] horizontalExterior = new boolean[size];
        final int[] queue = new int[size];
        floodExterior(width, height, depth, cells, exterior, queue, ALL_FACES, -1);
        floodExterior(width, height, depth, cells, bottomExterior, queue, DOWN, -1);
        for (int y = 0; y < height; y++) {
            floodExterior(width, height, depth, cells, horizontalExterior, queue, WEST | EAST | NORTH | SOUTH, y);
        }

        final List<Cavity> result = new ArrayList<>();
        final boolean[] floors = new boolean[height];
        final int[] rims = new int[height];
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                floors[0] = false;
                for (int y = 1; y < height; y++) {
                    final int upper = index(width, depth, x, y, z);
                    final int lower = index(width, depth, x, y - 1, z);
                    if (!canMove(cells, upper, lower, 2)) {
                        floors[y] = true;
                    } else if (horizontalExterior[lower]) {
                        floors[y] = false;
                    } else if (cells[lower].occupied && (cells[lower].faces & (UP | DOWN)) != 0) {
                        floors[y] = true;
                    } else {
                        floors[y] = floors[y - 1];
                    }
                }
                rims[height - 1] = height;
                for (int y = height - 2; y >= 0; y--) {
                    final int lower = index(width, depth, x, y, z);
                    final int upper = index(width, depth, x, y + 1, z);
                    if (cells[upper].occupied || horizontalExterior[upper] || !canMove(cells, lower, upper, 3)) {
                        rims[y] = y + 1;
                    } else {
                        rims[y] = rims[y + 1];
                    }
                }
                int runStart = -1;
                int runRim = -1;
                boolean runSealed = false;
                for (int y = 0; y <= height; y++) {
                    final int index = y < height ? index(width, depth, x, y, z) : -1;
                    final boolean air = index >= 0 && !cells[index].occupied;
                    final boolean sealed = air && !exterior[index];
                    final boolean open = air && exterior[index] && !bottomExterior[index] && !horizontalExterior[index] && floors[y];
                    final int rim = open ? rims[y] : -1;
                    if (sealed || open) {
                        if (runStart < 0) {
                            runStart = y;
                            runRim = rim;
                            runSealed = sealed;
                        } else if (runSealed != sealed || runRim != rim) {
                            result.add(new Cavity(x, z, runStart, y - 1, runSealed, runRim));
                            runStart = y;
                            runRim = rim;
                            runSealed = sealed;
                        }
                    } else if (runStart >= 0) {
                        result.add(new Cavity(x, z, runStart, y - 1, runSealed, runRim));
                        runStart = -1;
                    }
                }
            }
        }
        return result;
    }

    private static void floodExterior(final int width, final int height, final int depth, final Cell[] cells,
                                      final boolean[] visited, final int[] queue, final int seedFaces, final int layer) {
        int head = 0;
        int tail = 0;
        final int minY = layer >= 0 ? layer : 0;
        final int maxY = layer >= 0 ? layer : height - 1;
        for (int y = minY; y <= maxY; y++) {
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    final int index = index(width, depth, x, y, z);
                    if (visited[index]) {
                        continue;
                    }
                    for (int direction = 0; direction < 6; direction++) {
                        if ((seedFaces & FACES[direction]) == 0) {
                            continue;
                        }
                        final int nx = x + DX[direction];
                        final int ny = y + DY[direction];
                        final int nz = z + DZ[direction];
                        if ((nx < 0 || nx >= width || ny < 0 || ny >= height || nz < 0 || nz >= depth)
                                && (cells[index].faces & FACES[direction]) == 0) {
                            visited[index] = true;
                            queue[tail++] = index;
                            break;
                        }
                    }
                }
            }
        }
        final int[] directions = layer >= 0 ? HORIZONTAL : seedFaces == DOWN ? HORIZONTAL_AND_UP : new int[]{0, 1, 2, 3, 4, 5};
        while (head < tail) {
            final int index = queue[head++];
            final int x = index % width;
            final int z = (index / width) % depth;
            final int y = index / (width * depth);
            for (final int direction : directions) {
                final int nx = x + DX[direction];
                final int ny = y + DY[direction];
                final int nz = z + DZ[direction];
                if (nx < 0 || nx >= width || ny < 0 || ny >= height || nz < 0 || nz >= depth) {
                    continue;
                }
                final int neighbor = index(width, depth, nx, ny, nz);
                if (!visited[neighbor] && canMove(cells, index, neighbor, direction)) {
                    visited[neighbor] = true;
                    queue[tail++] = neighbor;
                }
            }
        }
    }

    private static boolean canMove(final Cell[] cells, final int from, final int to, final int direction) {
        return (cells[from].faces & FACES[direction]) == 0
                && (cells[to].faces & FACES[OPPOSITE[direction]]) == 0;
    }

    private static int index(final int width, final int depth, final int x, final int y, final int z) {
        return (y * depth + z) * width + x;
    }
}
