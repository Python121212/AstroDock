package com.python121212.astrodock.glue;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.python121212.astrodock.AstroDock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Server-side persistent storage for Super Glue areas.
 *
 * <p>An area is an inclusive axis-aligned box. Every non-air block inside a
 * glued area (plus areas that overlap or touch it) is treated as one piece:
 * when a Physics Assembler physicalizes a block inside an area, the whole
 * connected group inside the merged areas is assembled together.</p>
 *
 * <p>Areas are stored per dimension in a small NBT file in the world save
 * directory and rewritten on every change.</p>
 */
public final class GlueData {
    /** Maximum distance between the two selected corners (Create: less than 24 blocks). */
    public static final int MAX_CORNER_DISTANCE = 23;
    /** Maximum number of blocks in one glue area (inclusive box volume). */
    public static final int MAX_AREA_VOLUME = 7000;

    private static final Map<ResourceLocation, GlueData> BY_DIMENSION = new ConcurrentHashMap<>();

    /** An inclusive box from {@code min} to {@code max}. */
    public record Area(BlockPos min, BlockPos max) {
        public static Area of(BlockPos a, BlockPos b) {
            return new Area(
                    new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ())),
                    new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ())));
        }

        public boolean contains(BlockPos pos) {
            return pos.getX() >= this.min.getX() && pos.getX() <= this.max.getX()
                    && pos.getY() >= this.min.getY() && pos.getY() <= this.max.getY()
                    && pos.getZ() >= this.min.getZ() && pos.getZ() <= this.max.getZ();
        }

        public boolean intersects(Area other) {
            return this.intersectsExpanded(other, 0);
        }

        public boolean intersectsExpanded(Area other, int expand) {
            return this.min.getX() - expand <= other.max.getX() && other.min.getX() - expand <= this.max.getX()
                    && this.min.getY() - expand <= other.max.getY() && other.min.getY() - expand <= this.max.getY()
                    && this.min.getZ() - expand <= other.max.getZ() && other.min.getZ() - expand <= this.max.getZ();
        }

        public long volume() {
            long dx = (long) this.max.getX() - this.min.getX() + 1L;
            long dy = (long) this.max.getY() - this.min.getY() + 1L;
            long dz = (long) this.max.getZ() - this.min.getZ() + 1L;
            return dx * dy * dz;
        }

        public Area union(Area other) {
            return of(this.min, other.max).unionMin(other.min).unionMax(other.max);
        }

        private Area unionMin(BlockPos otherMin) {
            return new Area(new BlockPos(
                    Math.min(this.min.getX(), otherMin.getX()),
                    Math.min(this.min.getY(), otherMin.getY()),
                    Math.min(this.min.getZ(), otherMin.getZ())), this.max);
        }

        private Area unionMax(BlockPos otherMax) {
            return new Area(this.min, new BlockPos(
                    Math.max(this.max.getX(), otherMax.getX()),
                    Math.max(this.max.getY(), otherMax.getY()),
                    Math.max(this.max.getZ(), otherMax.getZ())));
        }
    }

    private final Path file;
    private final List<Area> areas = new ArrayList<>();

    private GlueData(Path file) {
        this.file = file;
        this.load();
    }

    /**
     * Drops every cached dimension. The cache is keyed by dimension id
     * only, so without this a different world opened in the same JVM
     * (single player switching saves, or a new server run) would inherit
     * the previous world's areas and keep writing them to its old file.
     * Called when the server stops.
     */
    public static void clearAll() {
        BY_DIMENSION.clear();
    }

    public static GlueData get(ServerLevel level) {
        ResourceLocation dimension = level.dimension().location();
        return BY_DIMENSION.computeIfAbsent(dimension,
                key -> new GlueData(level.getServer().getWorldPath(LevelResource.ROOT)
                        .resolve("astrodock_glue_" + key.toString().replace(':', '_').replace('/', '_') + ".dat")));
    }

    public static boolean isValidSize(Area area) {
        int dx = area.max().getX() - area.min().getX();
        int dy = area.max().getY() - area.min().getY();
        int dz = area.max().getZ() - area.min().getZ();
        if (Math.max(dx, Math.max(dy, dz)) > MAX_CORNER_DISTANCE) {
            return false;
        }
        return area.volume() <= MAX_AREA_VOLUME;
    }

    public synchronized List<Area> areas() {
        return List.copyOf(this.areas);
    }

    public synchronized void addArea(Area area) {
        this.areas.add(area);
        this.save();
    }

    /** Removes every area containing {@code pos}. Returns how many were removed. */
    public synchronized int removeContaining(BlockPos pos) {
        int before = this.areas.size();
        this.areas.removeIf(area -> area.contains(pos));
        int removed = before - this.areas.size();
        if (removed > 0) {
            this.save();
        }
        return removed;
    }

    public synchronized void removeAreas(List<Area> toRemove) {
        if (this.areas.removeAll(toRemove)) {
            this.save();
        }
    }

    public synchronized List<Area> containingAreas(BlockPos pos) {
        List<Area> result = new ArrayList<>();
        for (Area area : this.areas) {
            if (area.contains(pos)) {
                result.add(area);
            }
        }
        return result;
    }

    /** Areas containing {@code target}, merged with every area overlapping or touching them. */
    public synchronized List<Area> collectMergedAreas(BlockPos target) {
        List<Area> selected = new ArrayList<>(this.containingAreas(target));
        if (selected.isEmpty()) {
            return List.of();
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Area area : this.areas) {
                if (selected.contains(area)) {
                    continue;
                }
                for (Area sel : selected) {
                    if (area.intersectsExpanded(sel, 1)) {
                        selected.add(area);
                        changed = true;
                        break;
                    }
                }
            }
        }
        return List.copyOf(selected);
    }

    public static Area unionBox(List<Area> areas) {
        if (areas == null || areas.isEmpty()) {
            return null;
        }
        Area result = areas.get(0);
        for (int i = 1; i < areas.size(); i++) {
            result = result.union(areas.get(i));
        }
        return result;
    }

    /**
     * The blocks that should be physicalized together with {@code target}:
     * the face-connected non-air blocks inside the merged glue areas that
     * contain the target, plus directly attached non-full blocks (torches,
     * levers and similar "hanging" blocks). Without glue this is just the
     * target itself.
     */
    public List<BlockPos> collectGroupBlocks(ServerLevel level, BlockPos target) {
        List<Area> merged = this.collectMergedAreas(target);
        List<BlockPos> result = new ArrayList<>();
        if (merged.isEmpty()) {
            result.add(target.immutable());
            return result;
        }

        Set<BlockPos> component = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos start = target.immutable();
        component.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos current = queue.poll();
            for (Direction direction : Direction.values()) {
                BlockPos next = current.relative(direction).immutable();
                if (component.contains(next) || !insideAny(next, merged)) {
                    continue;
                }
                if (level.getBlockState(next).isAir()) {
                    continue;
                }
                component.add(next);
                queue.add(next);
            }
        }

        Set<BlockPos> group = new LinkedHashSet<>(component);
        // Hanging blocks attached to the group follow it even outside the areas.
        for (BlockPos block : component) {
            for (Direction direction : Direction.values()) {
                BlockPos next = block.relative(direction).immutable();
                if (group.contains(next)) {
                    continue;
                }
                BlockState state = level.getBlockState(next);
                if (!state.isAir() && !state.canOcclude()) {
                    group.add(next);
                }
            }
        }
        result.addAll(group);
        return result;
    }

    private static boolean insideAny(BlockPos pos, List<Area> areas) {
        for (Area area : areas) {
            if (area.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    private void load() {
        if (!Files.isRegularFile(this.file)) {
            return;
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(this.file))) {
            CompoundTag tag = NbtIo.read(in, NbtAccounter.unlimitedHeap());
            if (tag == null || !tag.contains("Areas")) {
                return;
            }
            ListTag list = tag.getList("Areas", Tag.TAG_INT_ARRAY);
            for (int i = 0; i < list.size(); i++) {
                int[] values = list.getIntArray(i);
                if (values.length == 6) {
                    this.areas.add(new Area(new BlockPos(values[0], values[1], values[2]),
                            new BlockPos(values[3], values[4], values[5])));
                }
            }
        } catch (Exception e) {
            AstroDock.LOGGER.warn("[astrodock-glue] failed to load {}", this.file, e);
        }
    }

    private void save() {
        try {
            CompoundTag tag = new CompoundTag();
            ListTag list = new ListTag();
            for (Area area : this.areas) {
                list.add(new IntArrayTag(new int[] {
                        area.min().getX(), area.min().getY(), area.min().getZ(),
                        area.max().getX(), area.max().getY(), area.max().getZ() }));
            }
            tag.put("Areas", list);
            if (this.file.getParent() != null) {
                Files.createDirectories(this.file.getParent());
            }
            NbtIo.write(tag, this.file);
        } catch (IOException e) {
            AstroDock.LOGGER.warn("[astrodock-glue] failed to save {}", this.file, e);
        }
    }
}
