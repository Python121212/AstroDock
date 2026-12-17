package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class PhysicsAssemblerBlockEntity extends BlockEntity {
    private static final int MOVE_FLAG = 64;
    private static final int MAX_RESTORE_BLOCKS = SuperGlueRegions.MAX_ASSEMBLY_BLOCKS;

    private UUID subLevelId;
    private BlockPos origin; // original target position (also the legacy 1.1 field)
    private BlockPos assemblerOrigin;
    private Direction targetDirection;
    private boolean paired;

    public PhysicsAssemblerBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.PHYSICS_ASSEMBLER_ENTITY.get(), pos, state);
    }

    public Result toggle(final ServerLevel level, final boolean assemble) {
        if (this.subLevelId == null) {
            this.attachIfPossible(level);
        }
        return assemble ? this.assemble(level) : this.disassemble(level);
    }

    public boolean tracks(final UUID id) {
        return this.paired && id != null && id.equals(this.subLevelId);
    }

    private Result assemble(final ServerLevel level) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return Result.UNAVAILABLE;
        }

        if (this.subLevelId != null) {
            final ServerSubLevel existing = this.findSubLevel(container);
            if (existing != null && !existing.isRemoved()) {
                this.setActive(level, true);
                return Result.SUCCESS;
            }
            if (existing == null && container.getAllTickets().containsKey(this.subLevelId)) {
                return Result.UNAVAILABLE;
            }
            this.clearTracking(level, true);
        }

        final BlockPos assemblerPos = this.worldPosition.immutable();
        final BlockState assemblerState = level.getBlockState(assemblerPos);
        if (!(assemblerState.getBlock() instanceof PhysicsAssemblerBlock)) {
            return Result.UNAVAILABLE;
        }
        final Direction direction = assemblerState.getValue(PhysicsAssemblerBlock.FACING);
        final BlockPos target = PhysicsAssemblerBlock.targetPosition(assemblerPos, assemblerState);
        final BlockState targetState = level.getBlockState(target);
        if (targetState.isAir()) {
            return Result.NO_TARGET;
        }
        if (!isValidTarget(level, target, targetState)) {
            return Result.INVALID_TARGET;
        }

        final UUID owner = SuperGlueData.owner(level, target);
        final SuperGlueData glue = SuperGlueData.getOrLoad(level);
        final SuperGlueRegions regions = glue.regions(owner);
        final SuperGlueRegions.Gather gathered = regions == null
                ? new SuperGlueRegions.Gather(List.of(SuperGlueData.point(target)), false)
                : regions.gather(SuperGlueData.point(target), point -> {
                    final BlockPos pos = SuperGlueData.pos(point);
                    // Glued members that already live in another body stay where they are; moving them
                    // is impossible and their storage coordinates would blow up the assembly bounds.
                    return isGlueable(level, pos, level.getBlockState(pos))
                            && Sable.HELPER.getContaining(level, pos) == null;
                }, MAX_RESTORE_BLOCKS - 1);
        if (gathered.tooLarge()) {
            return Result.TOO_LARGE;
        }
        final LinkedHashSet<BlockPos> selected = new LinkedHashSet<>();
        selected.add(assemblerPos);
        selected.add(target);
        for (final SuperGlueRegions.Point point : gathered.blocks()) {
            selected.add(SuperGlueData.pos(point));
        }
        final List<BlockPos> blocks = new ArrayList<>(selected);
        final BoundingBox3i assemblyBounds = bounds(blocks);
        if (volume(assemblyBounds) > MAX_RESTORE_BLOCKS) {
            return Result.TOO_LARGE;
        }
        final List<Snapshot> snapshots = new ArrayList<>(blocks.size());
        for (final BlockPos pos : blocks) {
            final Snapshot snapshot = this.snapshot(level, pos);
            if (snapshot == null) {
                return Result.INVALID_TARGET;
            }
            snapshots.add(snapshot);
        }
        final SuperGlueData.Transfer transfer = glue.prepare(owner, blocks,
                pos -> isGlueable(level, pos, level.getBlockState(pos)));
        final ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, assemblerPos, blocks, assemblyBounds);
        final BlockPos center = subLevel.getPlot().getCenterBlock();
        final BlockPos targetSource = center.relative(direction);
        final BlockState movedAssembler = level.getBlockState(center);
        final BlockState movedTarget = level.getBlockState(targetSource);
        boolean complete = !subLevel.isRemoved() && !subLevel.getSelfMassTracker().isInvalid()
                && movedAssembler.getBlock() instanceof PhysicsAssemblerBlock && movedTarget.equals(targetState)
                && level.getBlockEntity(center) instanceof PhysicsAssemblerBlockEntity;
        if (complete) {
            for (final Snapshot snapshot : snapshots) {
                final BlockPos destination = SuperGlueData.translate(snapshot.source(), assemblerPos, center);
                if (!level.getBlockState(destination).equals(snapshot.state())) {
                    complete = false;
                    break;
                }
            }
        }
        if (!complete) {
            this.restoreAssemblyFailure(level, container, subLevel, snapshots);
            return Result.INVALID_TARGET;
        }

        final PhysicsAssemblerBlockEntity moved = (PhysicsAssemblerBlockEntity) level.getBlockEntity(center);
        moved.track(subLevel.getUniqueId(), assemblerPos, target, direction);
        moved.setActive(level, true);
        PhysicsAssemblerBodies.markManaged(container, subLevel);
        if (glue.commit(transfer, subLevel.getUniqueId(), pos -> SuperGlueData.translate(pos, assemblerPos, center))) {
            SuperGlueItem.syncNearby(level);
        }
        level.playSound(null, assemblerPos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.6F);
        return Result.SUCCESS;
    }

    private Result disassemble(final ServerLevel level) {
        if (this.subLevelId == null) {
            this.setActive(level, false);
            return Result.SUCCESS;
        }

        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return Result.UNAVAILABLE;
        }
        final ServerSubLevel subLevel = this.findSubLevel(container);
        if (subLevel == null) {
            if (container.getAllTickets().containsKey(this.subLevelId)) {
                return Result.UNAVAILABLE;
            }
            this.clearTracking(level, true);
            return Result.MISSING;
        }

        final BlockPos center = subLevel.getPlot().getCenterBlock();
        if (!this.paired) {
            return this.disassembleLegacy(level, container, subLevel, center);
        }

        final BlockPos anchor = this.worldPosition.immutable();
        final Snapshot assembler = this.snapshot(level, anchor);
        if (assembler == null || !(assembler.state().getBlock() instanceof PhysicsAssemblerBlock)
                || Sable.HELPER.getContaining(level, anchor) != subLevel) {
            return Result.MISSING;
        }
        final Direction direction = this.direction(assembler.state());
        final BlockPos targetSource = anchor.relative(direction);
        final Snapshot target = Sable.HELPER.getContaining(level, targetSource) == subLevel
                ? this.snapshot(level, targetSource) : null;
        final List<Snapshot> snapshots = this.snapshots(level, subLevel, assembler, target);
        if (snapshots == null) {
            return Result.TOO_LARGE;
        }
        final Rotation rotation = this.rotationFor(subLevel);
        final BlockPos assemblerDestination = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(anchor)));
        final SubLevelAssemblyHelper.AssemblyTransform transform = transform(level, anchor, assemblerDestination, rotation);
        final List<Move> moves = new ArrayList<>(snapshots.size());
        for (final Snapshot snapshot : snapshots) {
            moves.add(new Move(snapshot, transform.apply(snapshot.source())));
        }
        final SuperGlueData glue = SuperGlueData.getOrLoad(level);
        final SuperGlueData.Transfer transfer = glue.prepare(subLevel.getUniqueId(),
                snapshots.stream().map(Snapshot::source).toList(), pos -> isGlueable(level, pos, level.getBlockState(pos)));
        final Result result = this.restoreMoves(level, anchor, assemblerDestination, rotation, moves);
        if (result != Result.SUCCESS) {
            return result;
        }
        if (glue.commit(transfer, SuperGlueData.WORLD, transform::apply)) {
            SuperGlueItem.syncNearby(level);
        }

        if (level.getBlockEntity(assemblerDestination) instanceof PhysicsAssemblerBlockEntity destinationAssembler) {
            destinationAssembler.clearTracking(level, true);
        }
        this.removeSubLevel(container, subLevel);
        final Vec3 sound = Vec3.atCenterOf(assemblerDestination);
        level.playSound(null, sound.x, sound.y, sound.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.5F);
        return Result.SUCCESS;
    }

    private Result disassembleLegacy(final ServerLevel level, final ServerSubLevelContainer container,
                                     final ServerSubLevel subLevel, final BlockPos center) {
        final Snapshot target = this.snapshot(level, center);
        final List<Snapshot> snapshots = this.snapshots(level, subLevel, target);
        if (snapshots == null) {
            return Result.TOO_LARGE;
        }
        if (snapshots.isEmpty()) {
            this.removeSubLevel(container, subLevel);
            this.clearTracking(level, true);
            return Result.MISSING;
        }
        final Rotation rotation = this.rotationFor(subLevel);
        final BlockPos destination = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(center)));
        final SubLevelAssemblyHelper.AssemblyTransform transform = transform(level, center, destination, rotation);
        final List<Move> moves = new ArrayList<>(snapshots.size());
        for (final Snapshot snapshot : snapshots) {
            moves.add(new Move(snapshot, transform.apply(snapshot.source())));
        }
        final SuperGlueData glue = SuperGlueData.getOrLoad(level);
        final SuperGlueData.Transfer transfer = glue.prepare(subLevel.getUniqueId(),
                snapshots.stream().map(Snapshot::source).toList(), pos -> isGlueable(level, pos, level.getBlockState(pos)));
        final Result result = this.restoreMoves(level, center, destination, rotation, moves);
        if (result == Result.SUCCESS) {
            if (glue.commit(transfer, SuperGlueData.WORLD, transform::apply)) {
                SuperGlueItem.syncNearby(level);
            }
            this.removeSubLevel(container, subLevel);
            this.clearTracking(level, true);
            final Vec3 sound = PhysicsAssemblerBlock.worldPosition(level, this.worldPosition);
            level.playSound(null, sound.x, sound.y, sound.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.5F);
        }
        return result;
    }

    /** The assembler is optional after assembly; breaking it must never turn the remaining body back into blocks. */
    public void onAssemblerBroken(final ServerLevel level) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        final ServerSubLevel subLevel = this.findSubLevel(container);
        if (subLevel != null) {
            PhysicsAssemblerBodies.markManaged(container, subLevel);
        } else if (Sable.HELPER.getContaining(level, this.worldPosition) instanceof ServerSubLevel containing
                && PhysicsAssemblerBodies.isManaged(container, containing)) {
            PhysicsAssemblerBodies.markManaged(container, containing);
        }
    }

    /** A replacement placed against a managed physical block takes control of that body without requiring an extra ON. */
    public void attachIfPossible(final ServerLevel level) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !(Sable.HELPER.getContaining(level, this.worldPosition) instanceof ServerSubLevel subLevel)
                || subLevel.isRemoved()) {
            return;
        }
        if (this.tracks(subLevel.getUniqueId())) {
            this.setActive(level, true);
            return;
        }
        final BlockState state = level.getBlockState(this.worldPosition);
        if (!(state.getBlock() instanceof PhysicsAssemblerBlock)) {
            return;
        }
        final Direction direction = state.getValue(PhysicsAssemblerBlock.FACING);
        final BlockPos target = this.worldPosition.relative(direction);
        if (!PhysicsAssemblerAttachment.canAttach(PhysicsAssemblerBodies.isManaged(container, subLevel),
                Sable.HELPER.getContaining(level, target) == subLevel, isValidTarget(level, target, level.getBlockState(target)))) {
            return;
        }
        final BlockPos assemblerWorld = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(this.worldPosition)));
        final BlockPos targetWorld = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(target)));
        this.track(subLevel.getUniqueId(), assemblerWorld, targetWorld, direction);
        this.setActive(level, true);
        PhysicsAssemblerBodies.markManaged(container, subLevel);
    }

    /** Retargets an active assembler when Sable moves it to a newly allocated split body. */
    public void retargetAfterMove(final ServerLevel level, final ServerSubLevel subLevel) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || subLevel.isRemoved()) {
            return;
        }
        final BlockState state = level.getBlockState(this.worldPosition);
        if (!(state.getBlock() instanceof PhysicsAssemblerBlock) || (!state.getValue(PhysicsAssemblerBlock.ACTIVE)
                && this.subLevelId == null)) {
            return;
        }
        final Direction direction = state.getValue(PhysicsAssemblerBlock.FACING);
        final BlockPos target = this.worldPosition.relative(direction);
        if (Sable.HELPER.getContaining(level, target) != subLevel
                || !isValidTarget(level, target, level.getBlockState(target))) {
            this.origin = null;
        }
        this.subLevelId = subLevel.getUniqueId();
        this.targetDirection = direction;
        this.paired = true;
        this.setActive(level, true);
        PhysicsAssemblerBodies.markManaged(container, subLevel);
    }

    /**
     * True when the sub-level's plot can serve a read at this plot-grid position without forcing
     * world generation. Sable's world lookup falls back to generating real terrain at the plot's
     * (far-away) grid coordinates whenever the plot chunk is not registered yet; that fallback
     * crashes worldgen (the known sable aquifer-overflow issue) and stalls the server, so every
     * query the mod makes at plot coordinates must be guarded by this check first.
     */
    static boolean plotReadable(final SubLevel subLevel, final BlockPos plotPos) {
        final var plot = subLevel.getPlot();
        return plot.getChunkHolder(plot.toLocal(new ChunkPos(plotPos))) != null;
    }

    static boolean isValidTarget(final BlockGetter level, final BlockPos pos, final BlockState state) {
        return isGlueable(level, pos, state) && !state.getCollisionShape(level, pos).isEmpty()
                && PhysicsBlockPropertyHelper.getMass(level, pos, state) > 0.0;
    }

    /** Decorations with no collision can travel with a glued structure but are not standalone suction targets. */
    static boolean isGlueable(final BlockGetter level, final BlockPos pos, final BlockState state) {
        return !state.isAir()
                && !(state.getBlock() instanceof PhysicsAssemblerBlock)
                && !(state.getBlock() instanceof LiquidBlock)
                && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.BARRIER)
                && state.getDestroySpeed(level, pos) >= 0.0F;
    }

    private List<Snapshot> snapshots(final ServerLevel level, final ServerSubLevel subLevel, final Snapshot... fallbacks) {
        final BoundingBox3ic bounds = subLevel.getPlot().getBoundingBox();
        if (bounds == null || bounds == BoundingBox3i.EMPTY) {
            final List<Snapshot> known = new ArrayList<>();
            for (final Snapshot fallback : fallbacks) {
                if (fallback != null && known.stream().noneMatch(snapshot -> snapshot.source().equals(fallback.source()))) {
                    known.add(fallback);
                }
            }
            return known;
        }
        final long width = (long) bounds.maxX() - bounds.minX() + 1;
        final long height = (long) bounds.maxY() - bounds.minY() + 1;
        final long depth = (long) bounds.maxZ() - bounds.minZ() + 1;
        if (width <= 0 || height <= 0 || depth <= 0 || width > MAX_RESTORE_BLOCKS || height > MAX_RESTORE_BLOCKS
                || depth > MAX_RESTORE_BLOCKS || width * height * depth > MAX_RESTORE_BLOCKS) {
            return null;
        }
        final List<Snapshot> snapshots = new ArrayList<>();
        for (long x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (long y = bounds.minY(); y <= bounds.maxY(); y++) {
                for (long z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    final Snapshot snapshot = this.snapshot(level, new BlockPos((int) x, (int) y, (int) z));
                    if (snapshot != null) {
                        snapshots.add(snapshot);
                    }
                }
            }
        }
        for (final Snapshot fallback : fallbacks) {
            if (fallback != null && snapshots.stream().noneMatch(snapshot -> snapshot.source().equals(fallback.source()))) {
                snapshots.add(fallback);
            }
        }
        return snapshots;
    }

    private Result restoreMoves(final ServerLevel level, final BlockPos anchorSource, final BlockPos anchorDestination,
                                final Rotation rotation, final List<Move> moves) {
        if (moves.isEmpty()) {
            return Result.MISSING;
        }
        final Set<BlockPos> destinations = new HashSet<>();
        for (final Move move : moves) {
            if (!destinations.add(move.destination()) || !this.canRestore(level, move.destination())) {
                return Result.BLOCKED;
            }
        }
        final List<BlockPos> sources = moves.stream().map(move -> move.snapshot().source()).toList();
        final BoundingBox3i sourceBounds = bounds(sources);
        final SubLevelAssemblyHelper.AssemblyTransform transform = transform(level, anchorSource, anchorDestination, rotation);
        for (final Move move : moves) {
            if (!transform.apply(move.snapshot().source()).equals(move.destination())) {
                return Result.NOT_ALIGNED;
            }
        }
        SubLevelAssemblyHelper.moveOtherStuff(level, transform, sources, sourceBounds);
        SubLevelAssemblyHelper.moveBlocks(level, transform, sources);

        boolean complete = true;
        for (final Move move : moves) {
            final BlockState expected = this.restoredState(move.snapshot().state(), transform);
            if (!this.matches(level.getBlockState(move.destination()), expected) && this.canRestore(level, move.destination())) {
                level.setBlock(move.destination(), expected, Block.UPDATE_ALL);
            }
            if (!this.matches(level.getBlockState(move.destination()), expected)) {
                complete = false;
            }
        }
        if (!complete) {
            this.rollback(level, moves, transform);
            return Result.BLOCKED;
        }

        for (final Move move : moves) {
            final BlockState expected = this.restoredState(move.snapshot().state(), transform);
            if (expected.getBlock() instanceof PhysicsAssemblerBlock) {
                final BlockState placed = level.getBlockState(move.destination());
                if (placed.getValue(PhysicsAssemblerBlock.ACTIVE)) {
                    level.setBlock(move.destination(), placed.setValue(PhysicsAssemblerBlock.ACTIVE, false), Block.UPDATE_ALL);
                }
            }
            this.restoreEntityData(level, move.destination(), move.snapshot().data());
        }
        SubLevelAssemblyHelper.moveTrackingPoints(level, sourceBounds, null, transform);
        return Result.SUCCESS;
    }

    private void rollback(final ServerLevel level, final List<Move> moves,
                          final SubLevelAssemblyHelper.AssemblyTransform transform) {
        for (final Move move : moves) {
            final BlockState expected = this.restoredState(move.snapshot().state(), transform);
            if (this.matches(level.getBlockState(move.destination()), expected)) {
                level.setBlock(move.destination(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | MOVE_FLAG);
            }
        }
        for (final Move move : moves) {
            this.restoreSnapshot(level, move.snapshot().source(), move.snapshot());
        }
    }

    private BlockState restoredState(final BlockState state, final SubLevelAssemblyHelper.AssemblyTransform transform) {
        final BlockState rotated = transform.apply(state);
        return rotated.getBlock() instanceof PhysicsAssemblerBlock
                ? rotated.setValue(PhysicsAssemblerBlock.ACTIVE, false) : rotated;
    }

    private boolean matches(final BlockState actual, final BlockState expected) {
        if (actual.getBlock() instanceof PhysicsAssemblerBlock && expected.getBlock() instanceof PhysicsAssemblerBlock) {
            return actual.setValue(PhysicsAssemblerBlock.ACTIVE, false).equals(expected.setValue(PhysicsAssemblerBlock.ACTIVE, false));
        }
        return actual.equals(expected);
    }

    private static SubLevelAssemblyHelper.AssemblyTransform transform(final ServerLevel level, final BlockPos source,
                                                                      final BlockPos destination, final Rotation rotation) {
        final int angle = PhysicsAssemblerGrid.assemblyAngle(switch (rotation) {
            case CLOCKWISE_90 -> 1;
            case CLOCKWISE_180 -> 2;
            case COUNTERCLOCKWISE_90 -> 3;
            default -> 0;
        });
        return new SubLevelAssemblyHelper.AssemblyTransform(source, destination, angle, rotation, level);
    }

    private Rotation rotationFor(final ServerSubLevel subLevel) {
        final Vec3 north = subLevel.logicalPose().transformNormal(new Vec3(0.0, 0.0, -1.0));
        final Vec3 up = subLevel.logicalPose().transformNormal(new Vec3(0.0, 1.0, 0.0));
        int turns = PhysicsAssemblerGrid.quarterTurns(north.x, north.y, north.z, up.x, up.y, up.z);
        if (turns < 0) {
            turns = PhysicsAssemblerGrid.snapQuarterTurns(north.x, north.y, north.z, up.x, up.y, up.z);
        }
        return switch (turns) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    private Direction direction(final BlockState state) {
        if (this.targetDirection != null) {
            return this.targetDirection;
        }
        return state.getBlock() instanceof PhysicsAssemblerBlock
                ? state.getValue(PhysicsAssemblerBlock.FACING) : Direction.NORTH;
    }

    static Snapshot snapshot(final ServerLevel level, final BlockPos pos) {
        final BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return null;
        }
        final BlockEntity entity = level.getBlockEntity(pos);
        final CompoundTag data = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
        return new Snapshot(pos.immutable(), state, data);
    }

    private void restoreAssemblyFailure(final ServerLevel level, final ServerSubLevelContainer container,
                                        final ServerSubLevel subLevel, final List<Snapshot> snapshots) {
        for (final Snapshot snapshot : snapshots) {
            this.restoreSnapshot(level, snapshot.source(), snapshot);
        }
        if (container.getSubLevel(subLevel.getUniqueId()) == subLevel) {
            this.removeSubLevel(container, subLevel);
        }
    }

    static void restoreSnapshot(final ServerLevel level, final BlockPos pos, final Snapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        if (canRestore(level, pos)) {
            level.setBlock(pos, snapshot.state(), Block.UPDATE_ALL);
        }
        if (level.getBlockState(pos).equals(snapshot.state())) {
            restoreEntityData(level, pos, snapshot.data());
        }
    }

    static void restoreEntityData(final ServerLevel level, final BlockPos pos, final CompoundTag data) {
        if (data == null) {
            return;
        }
        data.putInt("x", pos.getX());
        data.putInt("y", pos.getY());
        data.putInt("z", pos.getZ());
        final BlockEntity entity = level.getBlockEntity(pos);
        if (entity != null) {
            entity.loadWithComponents(data, level.registryAccess());
        }
    }

    static boolean canRestore(final ServerLevel level, final BlockPos destination) {
        return destination.getY() >= level.getMinBuildHeight()
                && destination.getY() < level.getMaxBuildHeight()
                && level.isLoaded(destination)
                && level.getWorldBorder().isWithinBounds(destination)
                && level.getBlockState(destination).isAir();
    }

    static BoundingBox3i bounds(final List<BlockPos> positions) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (final BlockPos pos : positions) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        return new BoundingBox3i(minX, minY, minZ, maxX, maxY, maxZ);
    }

    static long volume(final BoundingBox3ic box) {
        final long width = (long) box.maxX() - box.minX() + 1;
        final long height = (long) box.maxY() - box.minY() + 1;
        final long depth = (long) box.maxZ() - box.minZ() + 1;
        try {
            return Math.multiplyExact(Math.multiplyExact(width, height), depth);
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    private ServerSubLevel findSubLevel(final ServerSubLevelContainer container) {
        if (this.subLevelId == null) {
            return null;
        }
        if (container.getSubLevel(this.subLevelId) instanceof ServerSubLevel subLevel) {
            return subLevel;
        }
        return null;
    }

    private void track(final UUID id, final BlockPos assembler, final BlockPos target, final Direction direction) {
        this.subLevelId = id;
        this.assemblerOrigin = assembler.immutable();
        this.origin = target.immutable();
        this.targetDirection = direction;
        this.paired = true;
        this.setChanged();
    }

    private void releaseTicket(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        PhysicsAssemblerBodies.release(container, subLevel);
    }

    private void removeSubLevel(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        this.releaseTicket(container, subLevel);
        if (container.getSubLevel(subLevel.getUniqueId()) == subLevel) {
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
        }
    }

    private void clearTracking(final ServerLevel level, final boolean updateState) {
        if (this.subLevelId != null) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container != null) {
                final ServerSubLevel subLevel = this.findSubLevel(container);
                if (subLevel != null) {
                    this.releaseTicket(container, subLevel);
                }
            }
        }
        this.subLevelId = null;
        this.origin = null;
        this.assemblerOrigin = null;
        this.targetDirection = null;
        this.paired = false;
        if (updateState) {
            this.setActive(level, false);
        } else {
            this.setChanged();
        }
    }

    private void setActive(final ServerLevel level, final boolean active) {
        final BlockState state = level.getBlockState(this.worldPosition);
        if (state.getBlock() instanceof PhysicsAssemblerBlock && state.getValue(PhysicsAssemblerBlock.ACTIVE) != active) {
            level.setBlock(this.worldPosition, state.setValue(PhysicsAssemblerBlock.ACTIVE, active), Block.UPDATE_ALL);
        }
        this.setChanged();
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.subLevelId != null) {
            tag.putUUID("sub_level", this.subLevelId);
        }
        if (this.origin != null) {
            tag.putInt("origin_x", this.origin.getX());
            tag.putInt("origin_y", this.origin.getY());
            tag.putInt("origin_z", this.origin.getZ());
        }
        if (this.assemblerOrigin != null) {
            tag.putInt("assembler_origin_x", this.assemblerOrigin.getX());
            tag.putInt("assembler_origin_y", this.assemblerOrigin.getY());
            tag.putInt("assembler_origin_z", this.assemblerOrigin.getZ());
        }
        if (this.targetDirection != null) {
            tag.putInt("target_direction", this.targetDirection.ordinal());
        }
        tag.putBoolean("paired", this.paired);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.subLevelId = tag.hasUUID("sub_level") ? tag.getUUID("sub_level") : null;
        this.origin = this.readPosition(tag, "origin");
        this.assemblerOrigin = this.readPosition(tag, "assembler_origin");
        this.targetDirection = tag.contains("target_direction", Tag.TAG_INT)
                && tag.getInt("target_direction") >= 0 && tag.getInt("target_direction") < Direction.values().length
                ? Direction.values()[tag.getInt("target_direction")] : null;
        this.paired = tag.getBoolean("paired") || this.assemblerOrigin != null;
    }

    private BlockPos readPosition(final CompoundTag tag, final String prefix) {
        return tag.contains(prefix + "_x", Tag.TAG_INT) && tag.contains(prefix + "_y", Tag.TAG_INT)
                && tag.contains(prefix + "_z", Tag.TAG_INT)
                ? new BlockPos(tag.getInt(prefix + "_x"), tag.getInt(prefix + "_y"), tag.getInt(prefix + "_z"))
                : null;
    }

    record Snapshot(BlockPos source, BlockState state, CompoundTag data) {}

    private record Move(Snapshot snapshot, BlockPos destination) {}

    public enum Result {
        SUCCESS(null),
        NO_TARGET("message.astrodock.physics_assembler.no_target"),
        INVALID_TARGET("message.astrodock.physics_assembler.invalid_target"),
        UNAVAILABLE("message.astrodock.physics_assembler.unavailable"),
        MISSING("message.astrodock.physics_assembler.missing"),
        BLOCKED("message.astrodock.physics_assembler.blocked"),
        NOT_ALIGNED("message.astrodock.physics_assembler.not_aligned"),
        MULTIPLE_BLOCKS("message.astrodock.physics_assembler.multiple_blocks"),
        TOO_LARGE("message.astrodock.physics_assembler.too_large");

        private final String messageKey;

        Result(final String messageKey) {
            this.messageKey = messageKey;
        }

        public String messageKey() {
            return this.messageKey;
        }
    }
}
