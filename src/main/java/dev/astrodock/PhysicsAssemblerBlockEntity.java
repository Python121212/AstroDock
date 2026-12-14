package dev.astrodock;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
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

    private UUID subLevelId;
    private BlockPos origin; // original target position (also the legacy 1.1 field)
    private BlockPos assemblerOrigin;
    private Direction targetDirection;
    private boolean paired;
    private boolean brokenScheduled;

    public PhysicsAssemblerBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.PHYSICS_ASSEMBLER_ENTITY.get(), pos, state);
    }

    public Result toggle(final ServerLevel level, final boolean assemble) {
        return assemble ? this.assemble(level) : this.disassemble(level);
    }

    public boolean tracks(final UUID id) {
        return this.paired && id.equals(this.subLevelId);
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

        final Snapshot assembler = this.snapshot(level, assemblerPos);
        final Snapshot targetSnapshot = this.snapshot(level, target);
        final List<BlockPos> blocks = List.of(assemblerPos, target);
        final ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, assemblerPos, blocks, bounds(blocks));
        final BlockPos center = subLevel.getPlot().getCenterBlock();
        final BlockPos targetSource = center.relative(direction);
        final BlockState movedAssembler = level.getBlockState(center);
        final BlockState movedTarget = level.getBlockState(targetSource);
        if (subLevel.isRemoved() || subLevel.getSelfMassTracker().isInvalid()
                || !(movedAssembler.getBlock() instanceof PhysicsAssemblerBlock)
                || !movedTarget.equals(targetState)
                || !(level.getBlockEntity(center) instanceof PhysicsAssemblerBlockEntity)) {
            this.restoreAssemblyFailure(level, container, subLevel, assembler, targetSnapshot);
            return Result.INVALID_TARGET;
        }

        final PhysicsAssemblerBlockEntity moved = (PhysicsAssemblerBlockEntity) level.getBlockEntity(center);
        moved.track(subLevel.getUniqueId(), assemblerPos, target, direction);
        moved.setActive(level, true);
        container.addForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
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

        final Snapshot assembler = this.snapshot(level, center);
        if (assembler == null || !(assembler.state().getBlock() instanceof PhysicsAssemblerBlock)) {
            return Result.MISSING;
        }
        final Direction direction = this.direction(assembler.state());
        final BlockPos targetSource = center.relative(direction);
        final Snapshot target = this.snapshot(level, targetSource);
        if (this.hasExtras(level, subLevel, center, targetSource)) {
            return Result.MULTIPLE_BLOCKS;
        }
        final Rotation rotation = this.rotationFor(subLevel);
        if (rotation == null) {
            return Result.NOT_ALIGNED;
        }

        final BlockPos assemblerDestination = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(center)));
        final BlockPos targetDestination = assemblerDestination.relative(rotation.rotate(direction));
        final List<Move> moves = new ArrayList<>(2);
        moves.add(new Move(assembler, assemblerDestination));
        if (target != null) {
            moves.add(new Move(target, targetDestination));
        }
        final Result result = this.restoreMoves(level, center, assemblerDestination, rotation, moves);
        if (result != Result.SUCCESS) {
            return result;
        }

        if (level.getBlockEntity(assemblerDestination) instanceof PhysicsAssemblerBlockEntity destinationAssembler) {
            destinationAssembler.clearTracking(level, true);
        }
        this.removeSubLevel(container, subLevel);
        final Vec3 sound = Vec3.atCenterOf(assemblerDestination);
        level.playSound(null, sound.x, sound.y, sound.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.5F);
        return target == null ? Result.MISSING : Result.SUCCESS;
    }

    private Result disassembleLegacy(final ServerLevel level, final ServerSubLevelContainer container,
                                     final ServerSubLevel subLevel, final BlockPos center) {
        final Snapshot target = this.snapshot(level, center);
        if (target == null) {
            if (this.hasExtras(level, subLevel, center)) {
                return Result.MULTIPLE_BLOCKS;
            }
            this.removeSubLevel(container, subLevel);
            this.clearTracking(level, true);
            return Result.MISSING;
        }
        if (this.hasExtras(level, subLevel, center)) {
            return Result.MULTIPLE_BLOCKS;
        }
        final Rotation rotation = this.rotationFor(subLevel);
        if (rotation == null) {
            return Result.NOT_ALIGNED;
        }
        final BlockPos destination = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(center)));
        final Result result = this.restoreMoves(level, center, destination, rotation, List.of(new Move(target, destination)));
        if (result == Result.SUCCESS) {
            this.removeSubLevel(container, subLevel);
            this.clearTracking(level, true);
            final Vec3 sound = PhysicsAssemblerBlock.worldPosition(level, this.worldPosition);
            level.playSound(null, sound.x, sound.y, sound.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.5F);
        }
        return result;
    }

    /** Restore safely when the assembler is broken; never overwrite a different block. */
    public void onAssemblerBroken(final ServerLevel level) {
        if (this.subLevelId == null || this.brokenScheduled) {
            return;
        }
        this.brokenScheduled = true;
        // The chunk is in the middle of removing this BE. Wait until that operation has completed.
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> this.restoreAfterBreak(level)));
    }

    private void restoreAfterBreak(final ServerLevel level) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || this.subLevelId == null) {
            return;
        }
        final ServerSubLevel subLevel = this.findSubLevel(container);
        if (subLevel == null) {
            return;
        }
        final BlockPos center = subLevel.getPlot().getCenterBlock();
        final Direction direction = this.direction(this.getBlockState());
        final BlockPos targetSource = this.paired ? center.relative(direction) : center;
        final Snapshot target = this.snapshot(level, targetSource);
        if (target == null) {
            if (!this.hasExtras(level, subLevel, center, targetSource)) {
                this.removeSubLevel(container, subLevel);
            } else {
                this.releaseTicket(container, subLevel);
            }
            this.clearTracking(level, false);
            return;
        }

        final Rotation aligned = this.rotationFor(subLevel);
        final Rotation rotation = aligned == null ? Rotation.NONE : aligned;
        final BlockPos current = BlockPos.containing(subLevel.logicalPose().transformPosition(Vec3.atCenterOf(targetSource)));
        Result result = this.restoreMoves(level, targetSource, current, rotation, List.of(new Move(target, current)));
        if (result == Result.BLOCKED && this.origin != null && !this.origin.equals(current)) {
            result = this.restoreMoves(level, targetSource, this.origin, rotation, List.of(new Move(target, this.origin)));
        }
        if (result == Result.SUCCESS) {
            if (!this.hasExtras(level, subLevel, center, targetSource)) {
                this.removeSubLevel(container, subLevel);
            } else {
                this.releaseTicket(container, subLevel);
            }
            this.clearTracking(level, false);
        }
    }

    static boolean isValidTarget(final BlockGetter level, final BlockPos pos, final BlockState state) {
        return !state.isAir()
                && !(state.getBlock() instanceof PhysicsAssemblerBlock)
                && !(state.getBlock() instanceof LiquidBlock)
                && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.BARRIER)
                && state.getDestroySpeed(level, pos) >= 0.0F
                && !state.getCollisionShape(level, pos).isEmpty()
                && PhysicsBlockPropertyHelper.getMass(level, pos, state) > 0.0;
    }

    private boolean hasExtras(final ServerLevel level, final ServerSubLevel subLevel, final BlockPos... allowed) {
        final BoundingBox3ic bounds = subLevel.getPlot().getBoundingBox();
        if (bounds == null || bounds == BoundingBox3i.EMPTY) {
            for (final BlockPos pos : allowed) {
                if (!level.getBlockState(pos).isAir()) {
                    return true;
                }
            }
            return false;
        }
        final long width = (long) bounds.maxX() - bounds.minX() + 1;
        final long height = (long) bounds.maxY() - bounds.minY() + 1;
        final long depth = (long) bounds.maxZ() - bounds.minZ() + 1;
        if (width <= 0 || height <= 0 || depth <= 0 || width > 64 || height > 64 || depth > 64
                || width * height * depth > 64) {
            return true;
        }
        for (long x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (long y = bounds.minY(); y <= bounds.maxY(); y++) {
                for (long z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    final BlockPos pos = new BlockPos((int) x, (int) y, (int) z);
                    boolean known = false;
                    for (final BlockPos source : allowed) {
                        if (pos.equals(source)) {
                            known = true;
                            break;
                        }
                    }
                    if (!known && !level.getBlockState(pos).isAir()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private Result restoreMoves(final ServerLevel level, final BlockPos anchorSource, final BlockPos anchorDestination,
                                final Rotation rotation, final List<Move> moves) {
        if (moves.isEmpty()) {
            return Result.MISSING;
        }
        for (final Move move : moves) {
            if (!this.canRestore(level, move.destination())) {
                return Result.BLOCKED;
            }
        }
        final List<BlockPos> sources = moves.stream().map(move -> move.snapshot().source()).toList();
        final BoundingBox3i sourceBounds = bounds(sources);
        final int angle = PhysicsAssemblerGrid.assemblyAngle(switch (rotation) {
            case CLOCKWISE_90 -> 1;
            case CLOCKWISE_180 -> 2;
            case COUNTERCLOCKWISE_90 -> 3;
            default -> 0;
        });
        final SubLevelAssemblyHelper.AssemblyTransform transform = new SubLevelAssemblyHelper.AssemblyTransform(
                anchorSource, anchorDestination, angle, rotation, level);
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

    private Rotation rotationFor(final ServerSubLevel subLevel) {
        final Vec3 north = subLevel.logicalPose().transformNormal(new Vec3(0.0, 0.0, -1.0));
        final Vec3 up = subLevel.logicalPose().transformNormal(new Vec3(0.0, 1.0, 0.0));
        return switch (PhysicsAssemblerGrid.quarterTurns(north.x, north.y, north.z, up.x, up.y, up.z)) {
            case 0 -> Rotation.NONE;
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> null;
        };
    }

    private Direction direction(final BlockState state) {
        if (this.targetDirection != null) {
            return this.targetDirection;
        }
        return state.getBlock() instanceof PhysicsAssemblerBlock
                ? state.getValue(PhysicsAssemblerBlock.FACING) : Direction.NORTH;
    }

    private Snapshot snapshot(final ServerLevel level, final BlockPos pos) {
        final BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return null;
        }
        final BlockEntity entity = level.getBlockEntity(pos);
        final CompoundTag data = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
        return new Snapshot(pos.immutable(), state, data);
    }

    private void restoreAssemblyFailure(final ServerLevel level, final ServerSubLevelContainer container,
                                        final ServerSubLevel subLevel, final Snapshot assembler, final Snapshot target) {
        this.restoreSnapshot(level, assembler.source(), assembler);
        this.restoreSnapshot(level, target.source(), target);
        if (container.getSubLevel(subLevel.getUniqueId()) == subLevel) {
            this.removeSubLevel(container, subLevel);
        }
    }

    private void restoreSnapshot(final ServerLevel level, final BlockPos pos, final Snapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        if (this.canRestore(level, pos)) {
            level.setBlock(pos, snapshot.state(), Block.UPDATE_ALL);
        }
        if (level.getBlockState(pos).equals(snapshot.state())) {
            this.restoreEntityData(level, pos, snapshot.data());
        }
    }

    private void restoreEntityData(final ServerLevel level, final BlockPos pos, final CompoundTag data) {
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

    private boolean canRestore(final ServerLevel level, final BlockPos destination) {
        return destination.getY() >= level.getMinBuildHeight()
                && destination.getY() < level.getMaxBuildHeight()
                && level.isLoaded(destination)
                && level.getWorldBorder().isWithinBounds(destination)
                && level.getBlockState(destination).isAir();
    }

    private static BoundingBox3i bounds(final List<BlockPos> positions) {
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
        this.brokenScheduled = false;
        this.setChanged();
    }

    private void releaseTicket(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        container.removeForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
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

    private record Snapshot(BlockPos source, BlockState state, CompoundTag data) {}

    private record Move(Snapshot snapshot, BlockPos destination) {}

    public enum Result {
        SUCCESS(null),
        NO_TARGET("message.astrodock.physics_assembler.no_target"),
        INVALID_TARGET("message.astrodock.physics_assembler.invalid_target"),
        UNAVAILABLE("message.astrodock.physics_assembler.unavailable"),
        MISSING("message.astrodock.physics_assembler.missing"),
        BLOCKED("message.astrodock.physics_assembler.blocked"),
        NOT_ALIGNED("message.astrodock.physics_assembler.not_aligned"),
        MULTIPLE_BLOCKS("message.astrodock.physics_assembler.multiple_blocks");

        private final String messageKey;

        Result(final String messageKey) {
            this.messageKey = messageKey;
        }

        public String messageKey() {
            return this.messageKey;
        }
    }
}
