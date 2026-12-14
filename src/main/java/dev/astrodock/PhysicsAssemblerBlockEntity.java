package dev.astrodock;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class PhysicsAssemblerBlockEntity extends BlockEntity {
    private UUID subLevelId;
    private BlockPos origin;

    public PhysicsAssemblerBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.PHYSICS_ASSEMBLER_ENTITY.get(), pos, state);
    }

    public Result toggle(final ServerLevel level, final boolean assemble) {
        if (assemble) {
            return this.assemble(level);
        }
        return this.disassemble(level);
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
            this.clearTracking(level, true);
        }

        final BlockPos target = PhysicsAssemblerBlock.targetPosition(this.worldPosition, this.getBlockState());
        final BlockState state = level.getBlockState(target);
        if (state.isAir()) {
            return Result.NO_TARGET;
        }
        if (!this.isValidTarget(level, target, state)) {
            return Result.INVALID_TARGET;
        }

        final BoundingBox3i bounds = new BoundingBox3i(target, target);
        final BlockEntity targetEntity = level.getBlockEntity(target);
        final CompoundTag targetData = targetEntity == null ? null : targetEntity.saveWithFullMetadata(level.registryAccess());
        final ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, target, List.of(target), bounds);
        if (subLevel.isRemoved() || subLevel.getSelfMassTracker().isInvalid()) {
            if (this.restoreAt(level, subLevel, target, false) != Result.SUCCESS && this.canRestore(level, target)) {
                level.setBlock(target, state, Block.UPDATE_ALL);
            }
            if (level.getBlockState(target).equals(state)) {
                this.restoreEntityData(level, target, targetData);
            }
            return Result.INVALID_TARGET;
        }

        this.subLevelId = subLevel.getUniqueId();
        this.origin = target.immutable();
        container.addForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
        this.setActive(level, true);
        level.playSound(null, this.worldPosition, SoundEvents.LEVER_CLICK_ON, SoundSource.BLOCKS, 0.5F, 1.0F);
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
            this.clearTracking(level, true);
            return Result.MISSING;
        }

        final BlockPos source = subLevel.getPlot().getCenterBlock();
        if (level.getBlockState(source).isAir()) {
            this.removeSubLevel(container, subLevel);
            this.clearTracking(level, true);
            return Result.MISSING;
        }
        if (!this.isSingleBlock(level, subLevel, source)) {
            return Result.MULTIPLE_BLOCKS;
        }

        final Vec3 center = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(source));
        final BlockPos destination = BlockPos.containing(center);
        final Result result = this.restoreAt(level, subLevel, destination, true);
        if (result == Result.SUCCESS) {
            this.clearTracking(level, true);
            level.playSound(null, this.worldPosition, SoundEvents.LEVER_CLICK_OFF, SoundSource.BLOCKS, 0.5F, 1.0F);
        }
        return result;
    }

    /** Restore safely when the assembler is broken; never overwrite a different block. */
    public void onAssemblerBroken(final ServerLevel level) {
        if (this.subLevelId == null) {
            return;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        final ServerSubLevel subLevel = this.findSubLevel(container);
        if (subLevel == null) {
            return;
        }
        final BlockPos source = subLevel.getPlot().getCenterBlock();
        if (!this.isSingleBlock(level, subLevel, source)) {
            return;
        }

        final Vec3 center = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(source));
        final BlockPos current = BlockPos.containing(center);
        if (this.restoreAt(level, subLevel, current, true) == Result.SUCCESS) {
            this.clearTracking(level, false);
        } else if (this.origin != null && this.restoreAt(level, subLevel, this.origin, true) == Result.SUCCESS) {
            this.clearTracking(level, false);
        }
    }

    private boolean isValidTarget(final ServerLevel level, final BlockPos pos, final BlockState state) {
        return !(state.getBlock() instanceof PhysicsAssemblerBlock)
                && !(state.getBlock() instanceof LiquidBlock)
                && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.BARRIER)
                && state.getDestroySpeed(level, pos) >= 0.0F
                && !state.getCollisionShape(level, pos).isEmpty()
                && PhysicsBlockPropertyHelper.getMass(level, pos, state) > 0.0;
    }

    private boolean isSingleBlock(final ServerLevel level, final ServerSubLevel subLevel, final BlockPos source) {
        final BoundingBox3ic bounds = subLevel.getPlot().getBoundingBox();
        if (bounds == BoundingBox3i.EMPTY) {
            return false;
        }
        final long width = (long) bounds.maxX() - bounds.minX() + 1;
        final long height = (long) bounds.maxY() - bounds.minY() + 1;
        final long depth = (long) bounds.maxZ() - bounds.minZ() + 1;
        if (width <= 0 || height <= 0 || depth <= 0 || width > 64 || height > 64 || depth > 64
                || width * height * depth > 64) {
            return false;
        }
        if (level.getBlockState(source).isAir()) {
            return false;
        }
        for (long x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (long y = bounds.minY(); y <= bounds.maxY(); y++) {
                for (long z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    final BlockPos pos = new BlockPos((int) x, (int) y, (int) z);
                    if (!pos.equals(source) && !level.getBlockState(pos).isAir()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private Result restoreAt(final ServerLevel level, final ServerSubLevel subLevel, final BlockPos destination,
                             final boolean requireSingleBlock) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return Result.UNAVAILABLE;
        }
        final BlockPos source = subLevel.getPlot().getCenterBlock();
        if (requireSingleBlock && !this.isSingleBlock(level, subLevel, source)) {
            return Result.MULTIPLE_BLOCKS;
        }
        final BlockState state = level.getBlockState(source);
        if (state.isAir()) {
            this.removeSubLevel(container, subLevel);
            return Result.MISSING;
        }
        if (!this.canRestore(level, destination)) {
            return Result.BLOCKED;
        }
        final BlockEntity oldEntity = level.getBlockEntity(source);
        final CompoundTag oldData = oldEntity == null ? null : oldEntity.saveWithFullMetadata(level.registryAccess());

        final Rotation rotation = this.rotationFor(subLevel);
        final int angle = switch (rotation) {
            case CLOCKWISE_90 -> 3;
            case CLOCKWISE_180 -> 2;
            case COUNTERCLOCKWISE_90 -> 1;
            default -> 0;
        };
        final SubLevelAssemblyHelper.AssemblyTransform transform = new SubLevelAssemblyHelper.AssemblyTransform(
                source, destination, angle, rotation, level);
        final BlockState expected = transform.apply(state);
        final BoundingBox3i sourceBounds = new BoundingBox3i(source, source);
        SubLevelAssemblyHelper.moveOtherStuff(level, transform, List.of(source), sourceBounds);
        SubLevelAssemblyHelper.moveBlocks(level, transform, List.of(source));
        SubLevelAssemblyHelper.moveTrackingPoints(level, sourceBounds, null, transform);

        // Sable logs and catches individual move failures; keep a fallback so a block cannot disappear.
        if (!level.getBlockState(destination).equals(expected) && this.canRestore(level, destination)) {
            level.setBlock(destination, expected, Block.UPDATE_ALL);
        }

        if (!level.getBlockState(destination).equals(expected)) {
            return Result.BLOCKED;
        }
        this.restoreEntityData(level, destination, oldData);
        this.removeSubLevel(container, subLevel);
        return Result.SUCCESS;
    }

    private Rotation rotationFor(final ServerSubLevel subLevel) {
        final Vec3 facing = subLevel.logicalPose().transformNormal(new Vec3(0.0, 0.0, -1.0));
        if (Math.abs(facing.x) + Math.abs(facing.z) < 0.0001) {
            return Rotation.NONE;
        }
        if (Math.abs(facing.x) > Math.abs(facing.z)) {
            return facing.x > 0.0 ? Rotation.CLOCKWISE_90 : Rotation.COUNTERCLOCKWISE_90;
        }
        return facing.z > 0.0 ? Rotation.CLOCKWISE_180 : Rotation.NONE;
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
                && !destination.equals(this.worldPosition)
                && level.getBlockState(destination).isAir();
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

    private void removeSubLevel(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        container.removeForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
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
                    container.removeForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
                }
            }
        }
        this.subLevelId = null;
        this.origin = null;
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
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.subLevelId = tag.hasUUID("sub_level") ? tag.getUUID("sub_level") : null;
        this.origin = tag.contains("origin_x", Tag.TAG_INT) && tag.contains("origin_y", Tag.TAG_INT)
                && tag.contains("origin_z", Tag.TAG_INT)
                ? new BlockPos(tag.getInt("origin_x"), tag.getInt("origin_y"), tag.getInt("origin_z"))
                : null;
    }

    public enum Result {
        SUCCESS(null),
        NO_TARGET("message.astrodock.physics_assembler.no_target"),
        INVALID_TARGET("message.astrodock.physics_assembler.invalid_target"),
        UNAVAILABLE("message.astrodock.physics_assembler.unavailable"),
        MISSING("message.astrodock.physics_assembler.missing"),
        BLOCKED("message.astrodock.physics_assembler.blocked"),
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
