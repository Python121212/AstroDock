package dev.astrodock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Pure, coordinate-independent glue geometry and gathering rules. */
public final class SuperGlueRegions {
    static final int MAX_DISTANCE = 24;
    static final int MAX_VOLUME = 3150;
    static final int MAX_ASSEMBLY_BLOCKS = 4096;

    private static final int[][] NEIGHBORS = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1},
            {1, 1, 0}, {-1, -1, 0}, {1, -1, 0}, {-1, 1, 0},
            {1, 0, 1}, {-1, 0, -1}, {1, 0, -1}, {-1, 0, 1},
            {0, 1, 1}, {0, -1, -1}, {0, -1, 1}, {0, 1, -1}
    };

    private final List<Group> groups = new ArrayList<>();

    public static Status status(final Point first, final Point second) {
        if (Box.between(first, second).volume() > MAX_VOLUME) {
            return Status.TOO_LARGE;
        }
        if (first.distanceSquared(second) >= (long) MAX_DISTANCE * MAX_DISTANCE) {
            return Status.TOO_FAR;
        }
        return Status.VALID;
    }

    /** Adds a box, merging every overlapping area without changing its outline to a single enclosing cuboid. */
    boolean add(final Box box) {
        if (box == null || box.volume() > MAX_VOLUME) {
            return false;
        }
        final List<Group> overlapping = new ArrayList<>();
        for (final Group group : this.groups) {
            if (group.boxes.stream().anyMatch(existing -> existing.overlaps(box))) {
                overlapping.add(group);
            }
        }
        if (overlapping.size() == 1 && overlapping.getFirst().boxes.stream().anyMatch(existing -> existing.covers(box))) {
            return false;
        }
        final LinkedHashSet<Box> boxes = new LinkedHashSet<>();
        for (final Group group : overlapping) {
            boxes.addAll(group.boxes);
        }
        boxes.removeIf(box::covers);
        boxes.add(box);
        this.groups.removeAll(overlapping);
        this.groups.add(new Group(List.copyOf(boxes)));
        return true;
    }

    boolean contains(final Point point) {
        return this.groupAt(point) != null;
    }

    Group groupAt(final Point point) {
        for (final Group group : this.groups) {
            if (group.contains(point)) {
                return group;
            }
        }
        return null;
    }

    boolean removeAt(final Point point) {
        final Group group = this.groupAt(point);
        return group != null && this.groups.remove(group);
    }

    boolean prune(final Point point, final Predicate<Point> solid) {
        final Group group = this.groupAt(point);
        if (group == null || group.hasSolid(solid)) {
            return false;
        }
        return this.groups.remove(group);
    }

    List<Box> boxes() {
        final List<Box> boxes = new ArrayList<>();
        for (final Group group : this.groups) {
            boxes.addAll(group.boxes);
        }
        return List.copyOf(boxes);
    }

    boolean isEmpty() {
        return this.groups.isEmpty();
    }

    /** Only explicitly glued, connected blocks are gathered; an unglued target remains a single block. */
    Gather gather(final Point origin, final Predicate<Point> solid, final int limit) {
        if (limit < 1 || !solid.test(origin)) {
            return new Gather(List.of(), limit < 1);
        }
        final Group group = this.groupAt(origin);
        if (group == null) {
            return new Gather(List.of(origin), false);
        }
        final LinkedHashSet<Point> visited = new LinkedHashSet<>();
        final ArrayDeque<Point> frontier = new ArrayDeque<>();
        visited.add(origin);
        frontier.add(origin);
        while (!frontier.isEmpty()) {
            final Point point = frontier.removeFirst();
            for (final int[] offset : NEIGHBORS) {
                final Point candidate = new Point(point.x + offset[0], point.y + offset[1], point.z + offset[2]);
                if (visited.contains(candidate) || !group.contains(candidate) || !solid.test(candidate)) {
                    continue;
                }
                visited.add(candidate);
                if (visited.size() > limit) {
                    return new Gather(List.of(), true);
                }
                frontier.addLast(candidate);
            }
        }
        return new Gather(List.copyOf(visited), false);
    }

    /** Computes both sides before Sable moves blocks, so a failed assembly cannot lose glue data. */
    Transfer plan(final Collection<Point> moving, final Predicate<Point> solid) {
        final Set<Point> moved = new HashSet<>(moving);
        final List<Box> remaining = new ArrayList<>();
        final List<Box> transferred = new ArrayList<>();
        for (final Group group : this.groups) {
            if (moved.stream().noneMatch(group::contains)) {
                remaining.addAll(group.boxes);
                continue;
            }
            final Set<Point> points = group.solidPoints(solid);
            final Set<Point> movedPoints = new HashSet<>();
            final Set<Point> remainingPoints = new HashSet<>();
            for (final Point point : points) {
                (moved.contains(point) ? movedPoints : remainingPoints).add(point);
            }
            if (movedPoints.isEmpty()) {
                remaining.addAll(group.boxes);
            } else if (remainingPoints.isEmpty()) {
                transferred.addAll(group.boxes);
            } else {
                remaining.addAll(group.subsetBoxes(points, remainingPoints));
                transferred.addAll(group.subsetBoxes(points, movedPoints));
            }
        }
        return new Transfer(List.copyOf(remaining), List.copyOf(transferred));
    }

    void apply(final Transfer transfer) {
        if (transfer.moved().isEmpty()) {
            return;
        }
        this.groups.clear();
        for (final Box box : transfer.remaining()) {
            this.add(box);
        }
    }

    boolean importBoxes(final Collection<Box> boxes, final UnaryOperator<Point> transform) {
        boolean changed = false;
        for (final Box box : boxes) {
            changed |= this.add(box.map(transform));
        }
        return changed;
    }

    public enum Status { VALID, TOO_FAR, TOO_LARGE }

    public record Point(int x, int y, int z) {
        long distanceSquared(final Point other) {
            final long dx = (long) this.x - other.x;
            final long dy = (long) this.y - other.y;
            final long dz = (long) this.z - other.z;
            try {
                return Math.addExact(Math.addExact(Math.multiplyExact(dx, dx), Math.multiplyExact(dy, dy)), Math.multiplyExact(dz, dz));
            } catch (final ArithmeticException ignored) {
                return Long.MAX_VALUE;
            }
        }
    }

    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public Box {
            if (minX > maxX || minY > maxY || minZ > maxZ) {
                throw new IllegalArgumentException("Glue box minimum exceeds maximum");
            }
        }

        public static Box between(final Point first, final Point second) {
            return new Box(Math.min(first.x, second.x), Math.min(first.y, second.y), Math.min(first.z, second.z),
                    Math.max(first.x, second.x), Math.max(first.y, second.y), Math.max(first.z, second.z));
        }

        static Box single(final Point point) {
            return between(point, point);
        }

        public boolean contains(final Point point) {
            return point.x >= this.minX && point.x <= this.maxX && point.y >= this.minY && point.y <= this.maxY
                    && point.z >= this.minZ && point.z <= this.maxZ;
        }

        boolean overlaps(final Box other) {
            return this.minX <= other.maxX && other.minX <= this.maxX && this.minY <= other.maxY && other.minY <= this.maxY
                    && this.minZ <= other.maxZ && other.minZ <= this.maxZ;
        }

        boolean covers(final Box other) {
            return this.minX <= other.minX && this.minY <= other.minY && this.minZ <= other.minZ
                    && this.maxX >= other.maxX && this.maxY >= other.maxY && this.maxZ >= other.maxZ;
        }

        public long volume() {
            try {
                final long width = (long) this.maxX - this.minX + 1;
                final long height = (long) this.maxY - this.minY + 1;
                final long depth = (long) this.maxZ - this.minZ + 1;
                return Math.multiplyExact(Math.multiplyExact(width, height), depth);
            } catch (final ArithmeticException ignored) {
                return Long.MAX_VALUE;
            }
        }

        Box map(final UnaryOperator<Point> transform) {
            final List<Point> corners = List.of(
                    transform.apply(new Point(this.minX, this.minY, this.minZ)), transform.apply(new Point(this.minX, this.minY, this.maxZ)),
                    transform.apply(new Point(this.minX, this.maxY, this.minZ)), transform.apply(new Point(this.minX, this.maxY, this.maxZ)),
                    transform.apply(new Point(this.maxX, this.minY, this.minZ)), transform.apply(new Point(this.maxX, this.minY, this.maxZ)),
                    transform.apply(new Point(this.maxX, this.maxY, this.minZ)), transform.apply(new Point(this.maxX, this.maxY, this.maxZ)));
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (final Point point : corners) {
                minX = Math.min(minX, point.x); minY = Math.min(minY, point.y); minZ = Math.min(minZ, point.z);
                maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y); maxZ = Math.max(maxZ, point.z);
            }
            return new Box(minX, minY, minZ, maxX, maxY, maxZ);
        }

        static Box enclosing(final Collection<Point> points) {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (final Point point : points) {
                minX = Math.min(minX, point.x); minY = Math.min(minY, point.y); minZ = Math.min(minZ, point.z);
                maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y); maxZ = Math.max(maxZ, point.z);
            }
            if (minX == Integer.MAX_VALUE) {
                return null;
            }
            return new Box(minX, minY, minZ, maxX, maxY, maxZ);
        }

        void forEach(final java.util.function.Consumer<Point> consumer) {
            for (long x = this.minX; x <= this.maxX; x++) {
                for (long y = this.minY; y <= this.maxY; y++) {
                    for (long z = this.minZ; z <= this.maxZ; z++) {
                        consumer.accept(new Point((int) x, (int) y, (int) z));
                    }
                }
            }
        }
    }

    record Group(List<Box> boxes) {
        Group {
            boxes = List.copyOf(boxes);
        }

        boolean contains(final Point point) {
            return this.boxes.stream().anyMatch(box -> box.contains(point));
        }

        Set<Point> solidPoints(final Predicate<Point> solid) {
            final Set<Point> points = new HashSet<>();
            for (final Box box : this.boxes) {
                box.forEach(point -> {
                    if (solid.test(point)) {
                        points.add(point);
                    }
                });
            }
            return points;
        }

        boolean hasSolid(final Predicate<Point> solid) {
            for (final Box box : this.boxes) {
                for (long x = box.minX; x <= box.maxX; x++) {
                    for (long y = box.minY; y <= box.maxY; y++) {
                        for (long z = box.minZ; z <= box.maxZ; z++) {
                            if (solid.test(new Point((int) x, (int) y, (int) z))) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        List<Box> subsetBoxes(final Set<Point> all, final Set<Point> subset) {
            final List<Box> result = new ArrayList<>();
            for (final Box box : this.boxes) {
                final List<Point> inBox = new ArrayList<>();
                for (final Point point : all) {
                    if (box.contains(point)) {
                        inBox.add(point);
                    }
                }
                if (inBox.isEmpty()) {
                    continue;
                }
                if (subset.containsAll(inBox)) {
                    result.add(box);
                } else {
                    final List<Point> selected = inBox.stream().filter(subset::contains).toList();
                    if (!selected.isEmpty()) {
                        result.add(Box.enclosing(selected));
                    }
                }
            }
            return result;
        }
    }

    record Gather(List<Point> blocks, boolean tooLarge) {}

    record Transfer(List<Box> remaining, List<Box> moved) {
        boolean isEmpty() {
            return this.moved.isEmpty();
        }
    }
}
