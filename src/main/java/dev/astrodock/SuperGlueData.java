package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/** Per-dimension glue in world coordinates and in each Sable body's local plot coordinates. */
public final class SuperGlueData extends SavedData {
    public static final UUID WORLD = new UUID(0, 0);
    static final int MAX_OUTLINES = 256;
    private static final String FILE_ID = "astrodock_super_glue";
    private static final double VIEW_DISTANCE_SQUARED = 64.0 * 64.0;

    private final ServerLevel level;
    private final Map<UUID, SuperGlueRegions> owners = new HashMap<>();

    private SuperGlueData(final ServerLevel level) {
        this.level = level;
    }

    static SuperGlueData getOrLoad(final ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(() -> new SuperGlueData(level),
                (tag, provider) -> load(level, tag), DataFixTypes.LEVEL), FILE_ID);
    }

    public static UUID owner(final Level level, final BlockPos pos) {
        final SubLevel subLevel = Sable.HELPER.getContaining(level, pos);
        return subLevel == null || subLevel.isRemoved() || subLevel.getUniqueId() == null ? WORLD : subLevel.getUniqueId();
    }

    public static SuperGlueRegions.Point point(final BlockPos pos) {
        return new SuperGlueRegions.Point(pos.getX(), pos.getY(), pos.getZ());
    }

    public static BlockPos pos(final SuperGlueRegions.Point point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    static BlockPos translate(final BlockPos pos, final BlockPos source, final BlockPos destination) {
        return new BlockPos(destination.getX() + pos.getX() - source.getX(),
                destination.getY() + pos.getY() - source.getY(), destination.getZ() + pos.getZ() - source.getZ());
    }

    SuperGlueRegions regions(final UUID owner) {
        return this.owners.get(owner);
    }

    boolean contains(final UUID owner, final BlockPos pos) {
        final SuperGlueRegions regions = this.regions(owner);
        return regions != null && regions.contains(point(pos));
    }

    boolean add(final UUID owner, final SuperGlueRegions.Box box) {
        final SuperGlueRegions regions = this.owners.computeIfAbsent(owner, ignored -> new SuperGlueRegions());
        if (!regions.add(box)) {
            if (regions.isEmpty()) {
                this.owners.remove(owner);
            }
            return false;
        }
        this.setDirty();
        return true;
    }

    boolean remove(final UUID owner, final BlockPos pos) {
        final SuperGlueRegions regions = this.regions(owner);
        if (regions == null || !regions.removeAt(point(pos))) {
            return false;
        }
        if (regions.isEmpty()) {
            this.owners.remove(owner);
        }
        this.setDirty();
        return true;
    }

    boolean prune(final UUID owner, final BlockPos pos, final Predicate<BlockPos> solid) {
        final SuperGlueRegions regions = this.regions(owner);
        if (regions == null || !regions.prune(point(pos), p -> solid.test(SuperGlueData.pos(p)))) {
            return false;
        }
        if (regions.isEmpty()) {
            this.owners.remove(owner);
        }
        this.setDirty();
        return true;
    }

    boolean removeOwner(final UUID owner) {
        if (owner.equals(WORLD) || this.owners.remove(owner) == null) {
            return false;
        }
        this.setDirty();
        return true;
    }

    Transfer prepare(final UUID owner, final Collection<BlockPos> moved, final Predicate<BlockPos> solid) {
        final SuperGlueRegions regions = this.regions(owner);
        if (regions == null) {
            return new Transfer(owner, List.of(), List.of());
        }
        final List<SuperGlueRegions.Point> points = moved.stream().map(SuperGlueData::point).toList();
        final SuperGlueRegions.Transfer plan = regions.plan(points, point -> solid.test(pos(point)));
        return new Transfer(owner, plan.remaining(), plan.moved());
    }

    boolean commit(final Transfer transfer, final UUID destination, final UnaryOperator<BlockPos> transform) {
        if (transfer.moved().isEmpty()) {
            return false;
        }
        final SuperGlueRegions source = this.regions(transfer.owner());
        if (source == null) {
            return false;
        }
        source.apply(new SuperGlueRegions.Transfer(transfer.remaining(), transfer.moved()));
        if (source.isEmpty()) {
            this.owners.remove(transfer.owner());
        }
        final SuperGlueRegions target = this.owners.computeIfAbsent(destination, ignored -> new SuperGlueRegions());
        target.importBoxes(transfer.moved(), point -> point(transform.apply(pos(point))));
        this.setDirty();
        return true;
    }

    List<SuperGlueStatePayload.Outline> outlines(final ServerPlayer player) {
        final List<SuperGlueStatePayload.Outline> outlines = new ArrayList<>();
        for (final Map.Entry<UUID, SuperGlueRegions> entry : this.owners.entrySet()) {
            final UUID owner = entry.getKey();
            ServerSubLevel body = null;
            if (!owner.equals(WORLD)) {
                final var container = SubLevelContainer.getContainer(this.level);
                if (container == null || !(container.getSubLevel(owner) instanceof ServerSubLevel subLevel) || subLevel.isRemoved()) {
                    continue;
                }
                body = subLevel;
            }
            for (final SuperGlueRegions.Box box : entry.getValue().boxes()) {
                if (near(player.position(), box, body)) {
                    outlines.add(new SuperGlueStatePayload.Outline(owner, box));
                    if (outlines.size() >= MAX_OUTLINES) {
                        return outlines;
                    }
                }
            }
        }
        return outlines;
    }

    private static boolean near(final Vec3 position, final SuperGlueRegions.Box box, final ServerSubLevel body) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (final int x : new int[]{box.minX(), box.maxX() + 1}) {
            for (final int y : new int[]{box.minY(), box.maxY() + 1}) {
                for (final int z : new int[]{box.minZ(), box.maxZ() + 1}) {
                    final Vec3 corner = body == null ? new Vec3(x, y, z) : body.logicalPose().transformPosition(new Vec3(x, y, z));
                    minX = Math.min(minX, corner.x); minY = Math.min(minY, corner.y); minZ = Math.min(minZ, corner.z);
                    maxX = Math.max(maxX, corner.x); maxY = Math.max(maxY, corner.y); maxZ = Math.max(maxZ, corner.z);
                }
            }
        }
        final double dx = position.x - Math.max(minX, Math.min(maxX, position.x));
        final double dy = position.y - Math.max(minY, Math.min(maxY, position.y));
        final double dz = position.z - Math.max(minZ, Math.min(maxZ, position.z));
        return dx * dx + dy * dy + dz * dz <= VIEW_DISTANCE_SQUARED;
    }

    private static SuperGlueData load(final ServerLevel level, final CompoundTag tag) {
        final SuperGlueData data = new SuperGlueData(level);
        if (!tag.contains("owners", Tag.TAG_LIST)) {
            return data;
        }
        final ListTag owners = tag.getList("owners", Tag.TAG_COMPOUND);
        for (int i = 0; i < owners.size(); i++) {
            final CompoundTag owner = owners.getCompound(i);
            if (!owner.hasUUID("id") || !owner.contains("boxes", Tag.TAG_LIST)) {
                continue;
            }
            final UUID id = owner.getUUID("id");
            final ListTag boxes = owner.getList("boxes", Tag.TAG_INT_ARRAY);
            for (int j = 0; j < boxes.size(); j++) {
                final int[] coordinates = ((IntArrayTag) boxes.get(j)).getAsIntArray();
                if (coordinates.length == 6 && coordinates[0] <= coordinates[3] && coordinates[1] <= coordinates[4]
                        && coordinates[2] <= coordinates[5]) {
                    final SuperGlueRegions.Box box = new SuperGlueRegions.Box(coordinates[0], coordinates[1], coordinates[2],
                            coordinates[3], coordinates[4], coordinates[5]);
                    if (box.volume() <= SuperGlueRegions.MAX_VOLUME) {
                        data.owners.computeIfAbsent(id, ignored -> new SuperGlueRegions()).add(box);
                    }
                }
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries) {
        final ListTag owners = new ListTag();
        for (final Map.Entry<UUID, SuperGlueRegions> entry : this.owners.entrySet()) {
            final ListTag boxes = new ListTag();
            for (final SuperGlueRegions.Box box : entry.getValue().boxes()) {
                boxes.add(new IntArrayTag(new int[]{box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()}));
            }
            if (!boxes.isEmpty()) {
                final CompoundTag owner = new CompoundTag();
                owner.putUUID("id", entry.getKey());
                owner.put("boxes", boxes);
                owners.add(owner);
            }
        }
        tag.put("owners", owners);
        return tag;
    }

    record Transfer(UUID owner, List<SuperGlueRegions.Box> remaining, List<SuperGlueRegions.Box> moved) {
        boolean isEmpty() {
            return this.moved.isEmpty();
        }
    }
}
