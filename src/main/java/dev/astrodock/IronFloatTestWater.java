package dev.astrodock;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionContainer;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionRegion;
import dev.ryanhcode.sable.util.BoundedBitVolume3i;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keeps world water out of an intact iron test hull, without modifying any world blocks. */
public final class IronFloatTestWater {
    private static final String MODE_KEY = "astrodock_iron_float_hull";
    private static final int SCAN_TICKS = 5;
    private static final double EPSILON = 1.0e-7;
    private static final Map<Level, Map<UUID, Region>> REGIONS = new WeakHashMap<>();
    private static volatile Consumer<IronFloatTestWaterPayload> clientState = payload -> {};

    private IronFloatTestWater() {
    }

    public static void setClientState(final Consumer<IronFloatTestWaterPayload> consumer) {
        clientState = consumer;
    }

    static void clientState(final IronFloatTestWaterPayload payload) {
        clientState.accept(payload);
    }

    static void mark(final ServerSubLevel body, final IronFloatTestShape.Mode mode) {
        CompoundTag data = body.getUserDataTag();
        if (data == null) {
            data = new CompoundTag();
        }
        data.putString(MODE_KEY, mode.name());
        body.setUserDataTag(data);
    }

    public static void apply(final Level level, final UUID id, final int mode, final BlockPos center, final boolean dry) {
        apply(level, id, IronFloatTestShape.waterMode(mode), center, dry);
    }

    static void apply(final Level level, final UUID id, final IronFloatTestShape.Mode mode,
                      final BlockPos center, final boolean dry) {
        if (level == null || id == null) {
            return;
        }
        final WaterOcclusionContainer<?> container = WaterOcclusionContainer.getContainer(level);
        if (container == null) {
            return;
        }
        synchronized (REGIONS) {
            Map<UUID, Region> regions = REGIONS.get(level);
            final Region previous = regions == null ? null : regions.get(id);
            if (mode == null || mode.solid() || !dry || center == null) {
                if (previous != null) {
                    container.removeRegion(previous.region());
                    regions.remove(id);
                    if (regions.isEmpty()) {
                        REGIONS.remove(level);
                    }
                }
                return;
            }
            final BlockPos immutable = center.immutable();
            if (previous != null && previous.mode() == mode && previous.center().equals(immutable)
                    && container.getRegions().contains(previous.region())) {
                return;
            }
            if (previous != null && container.getRegions().contains(previous.region())) {
                container.removeRegion(previous.region());
            }
            if (regions == null) {
                regions = new HashMap<>();
                REGIONS.put(level, regions);
            }
            final WaterOcclusionRegion region = container.addRegion(volume(mode, immutable));
            regions.put(id, new Region(mode, immutable, region));
        }
    }

    public static void clear(final Level level) {
        if (level == null) {
            return;
        }
        synchronized (REGIONS) {
            final Map<UUID, Region> regions = REGIONS.remove(level);
            final WaterOcclusionContainer<?> container = WaterOcclusionContainer.getContainer(level);
            if (regions == null || container == null) {
                return;
            }
            for (final Region region : regions.values()) {
                container.removeRegion(region.region());
            }
        }
    }

    /** The fog renderer deliberately bypasses Sable's occlusion; only our dry interior should override it. */
    public static boolean cameraInDryInterior(final Level level, final Vec3 position) {
        if (level == null || position == null) {
            return false;
        }
        synchronized (REGIONS) {
            final Map<UUID, Region> regions = REGIONS.get(level);
            if (regions == null || regions.isEmpty()) {
                return false;
            }
            final SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return false;
            }
            for (final Map.Entry<UUID, Region> entry : regions.entrySet()) {
                final SubLevel body = container.getSubLevel(entry.getKey());
                if (body == null || body.isRemoved()) {
                    continue;
                }
                final Region region = entry.getValue();
                final Pose3dc pose = body.logicalPose();
                final Vec3 local = pose.transformPositionInverse(position);
                final BlockPos center = region.center();
                if (!IronFloatTestShape.cameraInterior(region.mode(), local.x - center.getX(), local.y - center.getY(),
                        local.z - center.getZ())) {
                    continue;
                }
                final BlockPos pos = BlockPos.containing(local);
                final FluidState fluid = level.getFluidState(pos);
                if (!fluid.is(FluidTags.WATER) || local.y - pos.getY() >= fluid.getHeight(level, pos) + EPSILON) {
                    return true;
                }
            }
            return false;
        }
    }

    private static BoundedBitVolume3i volume(final IronFloatTestShape.Mode mode, final BlockPos center) {
        final int halfWidth = mode.width() / 2;
        final int halfDepth = mode.depth() / 2;
        final int minX = center.getX() - halfWidth;
        final int maxX = center.getX() + halfWidth;
        final int minY = center.getY();
        final int maxY = center.getY() + mode.height() - 1;
        final int minZ = center.getZ() - halfDepth;
        final int maxZ = center.getZ() + halfDepth;
        final BoundedBitVolume3i volume = new BoundedBitVolume3i(minX, minY, minZ, maxX, maxY, maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    if (IronFloatTestShape.isOcclusionCell(mode, x - center.getX(), y - center.getY(), z - center.getZ())) {
                        volume.setOccupied(x, y, z, true);
                    }
                }
            }
        }
        return volume;
    }

    record Hull(IronFloatTestShape.Mode mode, boolean dry, boolean rimWet, boolean openingWet,
                boolean interiorWater, boolean connectedInterior) {
        boolean connectedWater() {
            return IronFloatTestShape.connectedWater(this.openingWet, this.connectedInterior);
        }
    }

    static final class Tracker {
        private final ServerLevel level;
        private final Map<UUID, State> states = new HashMap<>();
        private final Map<UUID, Long> checked = new HashMap<>();

        Tracker(final ServerLevel level) {
            this.level = level;
        }

        void tick(final ServerSubLevel body) {
            if (body.isRemoved()) {
                this.forget(body);
                return;
            }
            final UUID id = body.getUniqueId();
            final long now = this.level.getGameTime();
            State state = this.states.get(id);
            if (state == null) {
                final Long lastCheck = this.checked.get(id);
                if (lastCheck != null && now - lastCheck < 20) {
                    return;
                }
                this.checked.put(id, now);
                final IronFloatTestShape.Mode mode = detect(body);
                if (mode == null || mode.solid()) {
                    return;
                }
                this.checked.remove(id);
                state = new State(mode, body.getPlot().getCenterBlock().immutable());
                this.states.put(id, state);
            }
            if (state.lastScan == Long.MIN_VALUE || now - state.lastScan >= SCAN_TICKS) {
                final Scan scan = scan(body, state.mode, state.center);
                if (scan != null) {
                    state.lastScan = now;
                    final boolean seeded = this.flow(state, scan.seeds);
                    final boolean interiorWater = scan.interiorWater || seeded;
                    final boolean dry = !IronFloatTestShape.flooded(scan.rimWet, scan.openingWet, interiorWater);
                    final Hull hull = new Hull(state.mode, dry, scan.rimWet, scan.openingWet, interiorWater, scan.connectedInterior);
                    if (state.hull == null || state.hull.dry() != dry) {
                        state.notified.clear();
                        apply(this.level, id, state.mode, state.center, dry);
                    }
                    state.hull = hull;
                }
            }
            if (state.hull != null) {
                this.sync(body, state);
            }
        }

        Hull hull(final ServerSubLevel body) {
            final State state = this.states.get(body.getUniqueId());
            return state == null ? null : state.hull;
        }

        void invalidate(final ServerSubLevel body) {
            final State state = this.states.get(body.getUniqueId());
            if (state != null) {
                state.lastScan = Long.MIN_VALUE;
            }
        }

        void forget(final ServerSubLevel body) {
            this.checked.remove(body.getUniqueId());
            final State state = this.states.remove(body.getUniqueId());
            apply(this.level, body.getUniqueId(), null, BlockPos.ZERO, false);
            if (state == null) {
                return;
            }
            state.notified.addAll(body.getTrackingPlayers());
            for (final UUID playerId : state.notified) {
                if (this.level.getPlayerByUUID(playerId) instanceof ServerPlayer player) {
                    PacketDistributor.sendToPlayer(player, IronFloatTestWaterPayload.clear(body.getUniqueId()));
                }
            }
        }

        private void sync(final ServerSubLevel body, final State state) {
            state.notified.retainAll(body.getTrackingPlayers());
            for (final UUID playerId : body.getTrackingPlayers()) {
                if (state.notified.contains(playerId)) {
                    continue;
                }
                if (this.level.getPlayerByUUID(playerId) instanceof ServerPlayer player) {
                    PacketDistributor.sendToPlayer(player, new IronFloatTestWaterPayload(body.getUniqueId(),
                            IronFloatTestShape.waterModeId(state.mode), state.center, state.hull.dry()));
                    state.notified.add(playerId);
                }
            }
        }

        private IronFloatTestShape.Mode detect(final ServerSubLevel body) {
            final CompoundTag data = body.getUserDataTag();
            if (data != null && data.contains(MODE_KEY)) {
                try {
                    return IronFloatTestShape.Mode.valueOf(data.getString(MODE_KEY));
                } catch (final IllegalArgumentException ignored) {
                    // Old or third-party data must not prevent geometry detection.
                }
            }
            final LevelPlot plot = body.getPlot();
            final BoundingBox3ic bounds = plot.getBoundingBox();
            if (bounds == null || bounds == BoundingBox3i.EMPTY || bounds.minX() > bounds.maxX()
                    || bounds.minY() > bounds.maxY() || bounds.minZ() > bounds.maxZ()) {
                return null;
            }
            final BlockPos center = plot.getCenterBlock();
            if (matches(bounds, center, IronFloatTestShape.Mode.LARGE_HOLLOW) && marker(body, center, IronFloatTestShape.Mode.LARGE_HOLLOW)) {
                return IronFloatTestShape.Mode.LARGE_HOLLOW;
            }
            if (matches(bounds, center, IronFloatTestShape.Mode.HOLLOW) && marker(body, center, IronFloatTestShape.Mode.HOLLOW)) {
                final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                for (int y = 1; y < IronFloatTestShape.HEIGHT; y++) {
                    for (int z = -1; z <= 1; z++) {
                        for (int x = -1; x <= 1; x++) {
                            pos.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                            if (marker(this.level.getBlockState(pos))) {
                                return IronFloatTestShape.Mode.SOLID;
                            }
                        }
                    }
                }
                return IronFloatTestShape.Mode.HOLLOW;
            }
            return null;
        }

        private boolean marker(final ServerSubLevel body, final BlockPos center, final IronFloatTestShape.Mode mode) {
            final Set<Long> loaded = loaded(body.getPlot());
            final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int found = 0;
            for (final IronFloatTestShape.Cell cell : IronFloatTestShape.blocks(mode)) {
                pos.set(center.getX() + cell.x(), center.getY() + cell.y(), center.getZ() + cell.z());
                if (loaded.contains(chunkKey(pos)) && marker(this.level.getBlockState(pos)) && ++found >= 8) {
                    return true;
                }
            }
            return false;
        }

        private boolean marker(final BlockState state) {
            return state.getBlock() == AstroDock.IRON_FLOAT_TEST_BLOCK.get();
        }

        private Scan scan(final ServerSubLevel body, final IronFloatTestShape.Mode mode, final BlockPos center) {
            final LevelPlot plot = body.getPlot();
            final Set<Long> loaded = loaded(plot);
            final Pose3d pose = body.logicalPose();
            final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            final Set<BlockPos> seeds = new HashSet<>();
            boolean openingWet = false;
            boolean rimWet = false;
            boolean rimSeeded = false;
            boolean interiorWater = false;
            boolean connectedInterior = false;
            for (final IronFloatTestShape.Cell cell : IronFloatTestShape.blocks(mode)) {
                pos.set(center.getX() + cell.x(), center.getY() + cell.y(), center.getZ() + cell.z());
                if (!loaded.contains(chunkKey(pos))) {
                    return null;
                }
                final BlockState state = this.level.getBlockState(pos);
                if (!sealed(state, pos)) {
                    if (waterAt(outside(pose, center, mode, cell.x(), cell.y(), cell.z()))
                            || waterAt(pose.transformPosition(new Vec3(pos.getX() + 0.5, pos.getY() + 0.05, pos.getZ() + 0.5)))) {
                        final int highest = highestWater(pose, center, mode, cell.x(), cell.y(), cell.z());
                        if (cell.y() > 0 || highest > 0) {
                            openingWet = true;
                            seed(center, mode, seeds, cell.x(), cell.y(), cell.z());
                            for (int y = Math.max(1, cell.y() + 1); y <= highest; y++) {
                                seed(center, mode, seeds, cell.x(), y, cell.z());
                            }
                        }
                    }
                }
            }
            final int halfWidth = mode.width() / 2;
            final int halfDepth = mode.depth() / 2;
            for (int y = 1; y < mode.height(); y++) {
                for (int z = -halfDepth + 1; z < halfDepth; z++) {
                    for (int x = -halfWidth + 1; x < halfWidth; x++) {
                        pos.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                        if (!loaded.contains(chunkKey(pos))) {
                            return null;
                        }
                        if (this.level.getBlockState(pos).getFluidState().is(FluidTags.WATER)) {
                            interiorWater = true;
                            if (y < mode.height() - 1) {
                                connectedInterior = true;
                            }
                        }
                    }
                }
            }
            for (int z = -halfDepth; z <= halfDepth; z++) {
                for (int x = -halfWidth; x <= halfWidth; x++) {
                    if (Math.abs(x) != halfWidth && Math.abs(z) != halfDepth) {
                        continue;
                    }
                    final double offsetX = x == -halfWidth ? 0.05 : x == halfWidth ? 0.95 : 0.5;
                    final double offsetZ = z == -halfDepth ? 0.05 : z == halfDepth ? 0.95 : 0.5;
                    final Vec3 point = new Vec3(center.getX() + x + offsetX, center.getY() + mode.height() + 0.05,
                            center.getZ() + z + offsetZ);
                    if (waterAt(pose.transformPosition(point))) {
                        rimWet = true;
                        // Water can enter along an entire edge, but a few sources let vanilla spread without thousands of writes.
                        if (!rimSeeded || Math.abs(x) == halfWidth && (z == 0 || Math.abs(z) == halfDepth)
                                || Math.abs(z) == halfDepth && x == 0) {
                            seed(center, mode, seeds, x, mode.height(), z);
                            rimSeeded = true;
                        }
                    }
                }
            }
            return new Scan(rimWet, openingWet, interiorWater, connectedInterior, seeds);
        }

        private boolean flow(final State state, final Set<BlockPos> seeds) {
            boolean hasWater = false;
            for (final BlockPos seed : seeds) {
                final BlockState current = this.level.getBlockState(seed);
                if (current.isAir() || current.getBlock() == Blocks.WATER && !current.getFluidState().isSource()) {
                    if (this.level.setBlock(seed, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS)) {
                        state.sources.add(seed);
                        this.level.scheduleTick(seed, Fluids.WATER, 5);
                        hasWater = true;
                    }
                } else if (current.getFluidState().is(FluidTags.WATER)) {
                    hasWater = true;
                }
            }
            final var iterator = state.sources.iterator();
            while (iterator.hasNext()) {
                final BlockPos source = iterator.next();
                if (seeds.contains(source)) {
                    continue;
                }
                final BlockState current = this.level.getBlockState(source);
                if (current.getBlock() == Blocks.WATER && current.getFluidState().isSource()) {
                    this.level.setBlock(source, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1), Block.UPDATE_CLIENTS);
                    this.level.scheduleTick(source, Fluids.FLOWING_WATER, 5);
                }
                iterator.remove();
            }
            return hasWater;
        }

        private int highestWater(final Pose3d pose, final BlockPos center, final IronFloatTestShape.Mode mode,
                                 final int x, final int openingY, final int z) {
            int highest = openingY;
            for (int y = Math.max(1, openingY + 1); y < mode.height(); y++) {
                final Vec3 point;
                if (openingY == 0) {
                    final IronFloatTestShape.Cell inlet = IronFloatTestShape.inlet(mode, x, y, z);
                    point = pose.transformPosition(new Vec3(center.getX() + inlet.x() + 0.5,
                            center.getY() + inlet.y() + 0.05, center.getZ() + inlet.z() + 0.5));
                } else {
                    point = outside(pose, center, mode, x, y, z);
                }
                if (!waterAt(point)) {
                    break;
                }
                highest = y;
            }
            return highest;
        }

        private boolean sealed(final BlockState state, final BlockPos pos) {
            if (marker(state)) {
                return true;
            }
            try {
                return !state.isAir() && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(this.level, pos);
            } catch (final RuntimeException ignored) {
                return false;
            }
        }

        private boolean waterAt(final Vec3 point) {
            final int x = Mth.floor(point.x);
            final int y = Mth.floor(point.y);
            final int z = Mth.floor(point.z);
            if (y < this.level.getMinBuildHeight() || y >= this.level.getMaxBuildHeight()) {
                return false;
            }
            final BlockPos pos = new BlockPos(x, y, z);
            if (!this.level.isLoaded(pos)) {
                return false;
            }
            final FluidState fluid = this.level.getFluidState(pos);
            return fluid.is(FluidTags.WATER) && point.y - y < fluid.getHeight(this.level, pos) + EPSILON;
        }
    }

    private static Vec3 outside(final Pose3d pose, final BlockPos center, final IronFloatTestShape.Mode mode,
                                final int x, final int y, final int z) {
        final int halfWidth = mode.width() / 2;
        final int halfDepth = mode.depth() / 2;
        double offsetX = x == -halfWidth ? -0.05 : x == halfWidth ? 1.05 : 0.5;
        double offsetZ = z == -halfDepth ? -0.05 : z == halfDepth ? 1.05 : 0.5;
        double offsetY = y == 0 ? -0.05 : 0.05;
        if (y == 0 && (Math.abs(x) == halfWidth || Math.abs(z) == halfDepth)) {
            // Floor edge openings are checked underneath; a wall opening above is checked separately.
            offsetX = 0.5;
            offsetZ = 0.5;
        }
        return pose.transformPosition(new Vec3(center.getX() + x + offsetX, center.getY() + y + offsetY,
                center.getZ() + z + offsetZ));
    }

    private static void seed(final BlockPos center, final IronFloatTestShape.Mode mode, final Set<BlockPos> seeds,
                             final int x, final int y, final int z) {
        final IronFloatTestShape.Cell inlet = IronFloatTestShape.inlet(mode, x, y, z);
        if (inlet != null) {
            seeds.add(center.offset(inlet.x(), inlet.y(), inlet.z()));
        }
    }

    private static boolean matches(final BoundingBox3ic bounds, final BlockPos center, final IronFloatTestShape.Mode mode) {
        final int halfWidth = mode.width() / 2;
        final int halfDepth = mode.depth() / 2;
        return bounds.minX() >= center.getX() - halfWidth && bounds.maxX() <= center.getX() + halfWidth
                && bounds.minZ() >= center.getZ() - halfDepth && bounds.maxZ() <= center.getZ() + halfDepth
                && bounds.minY() >= center.getY() && bounds.maxY() <= center.getY() + mode.height() - 1
                && bounds.maxX() - bounds.minX() + 1 >= mode.width() - 1
                && bounds.maxZ() - bounds.minZ() + 1 >= mode.depth() - 1
                && bounds.maxY() - bounds.minY() + 1 >= mode.height() - 1;
    }

    private static Set<Long> loaded(final LevelPlot plot) {
        final Set<Long> chunks = new HashSet<>();
        plot.getLoadedChunks().forEach(chunk -> chunks.add(chunk.getPos().toLong()));
        return chunks;
    }

    private static long chunkKey(final BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private record Region(IronFloatTestShape.Mode mode, BlockPos center, WaterOcclusionRegion region) {}

    private record Scan(boolean rimWet, boolean openingWet, boolean interiorWater, boolean connectedInterior,
                        Set<BlockPos> seeds) {}

    private static final class State {
        private final IronFloatTestShape.Mode mode;
        private final BlockPos center;
        private final Set<UUID> notified = new HashSet<>();
        private final Set<BlockPos> sources = new HashSet<>();
        private long lastScan = Long.MIN_VALUE;
        private Hull hull;

        private State(final IronFloatTestShape.Mode mode, final BlockPos center) {
            this.mode = mode;
            this.center = center;
        }
    }
}
