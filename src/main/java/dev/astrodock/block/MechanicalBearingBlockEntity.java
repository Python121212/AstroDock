package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Server-side assembly and rotary-joint controller for a Mechanical Bearing. */
public final class MechanicalBearingBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    private static final String SUBLEVEL_ID_KEY = "BearingSubLevel";
    private static final double ROTATIONS_PER_MINUTE = 4.0;
    /** Angular velocity the bearing drives its block at, in radians per second. */
    private static final double TARGET_ANGULAR_VELOCITY = Math.PI * 2.0 * ROTATIONS_PER_MINUTE / 60.0;
    /**
     * How quickly the bearing may change the block's angular velocity, in radians per second
     * squared. Keeping this small means a punch or a collision is corrected smoothly instead of
     * being answered with a violent torque spike.
     */
    private static final double MAX_ANGULAR_ACCELERATION = 4.0;
    private static final double TICKS_PER_SECOND = 20.0;

    private UUID subLevelId;
    private RotaryConstraintHandle rotaryJoint;
    private UUID jointParentId;
    /** Guards against releasing the same attached block twice (break event and block removal). */
    private boolean releasing;

    public MechanicalBearingBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.MECHANICAL_BEARING_BLOCK_ENTITY.get(), pos, state);
    }

    public static void serverTick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
                                  MechanicalBearingBlockEntity bearing) {
        if (level instanceof ServerLevel serverLevel) {
            bearing.tickServer(serverLevel, state);
        }
    }

    /** Toggles the bearing's single-block assembly from an empty-hand click. */
    public boolean toggleAssembly(ServerLevel level, Direction facing) {
        if (subLevelId == null) {
            return assembleAttachedBlock(level, facing);
        }

        ServerSubLevel subLevel = findSubLevel(level);
        if (subLevel == null || subLevel.isRemoved()) {
            clearAssemblyState();
            return assembleAttachedBlock(level, facing);
        }

        return disassembleAttachedBlock(level, subLevel, facing);
    }

    /**
     * Block entities inside a sub-level plot are not ticked by the world chunk ticker, so
     * Sable calls this once per server tick for the bearing itself.
     */
    @Override
    public void sable$tick(ServerSubLevel subLevel) {
        if (subLevelId == null || subLevel.isRemoved()) {
            return;
        }
        tickServer(subLevel.getLevel(), getBlockState(), subLevel);
    }

    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        if (subLevelId == null || subLevel.isRemoved()) {
            return;
        }
        ServerSubLevel attached = findSubLevel(subLevel.getLevel());
        if (attached == null || attached.isRemoved() || rotaryJoint == null || !rotaryJoint.isValid()) {
            return;
        }
        driveRotation(attached, subLevel, getBlockState().getValue(MechanicalBearingBlock.FACING), timeStep);
    }

    private void tickServer(ServerLevel level, BlockState state) {
        tickServer(level, state, findBearingSubLevel(level));
    }

    private void tickServer(ServerLevel level, BlockState state, ServerSubLevel parent) {
        if (subLevelId == null) {
            return;
        }

        ServerSubLevel subLevel = findSubLevel(level);
        if (subLevel == null || subLevel.isRemoved()) {
            clearAssemblyState();
            return;
        }

        Direction facing = state.getValue(MechanicalBearingBlock.FACING);
        UUID parentId = parent == null ? null : parent.getUniqueId();
        if (rotaryJoint != null && !Objects.equals(jointParentId, parentId)) {
            removeRotaryJoint();
        }
        if (rotaryJoint == null || !rotaryJoint.isValid()) {
            createRotaryJoint(level, parent, subLevel, facing);
        }

        // A bearing that sits in the world is ticked by the chunk ticker, so it drives the
        // rotation from here. Bearings on a sub-level drive it in sable$physicsTick instead.
        if (parent == null && rotaryJoint != null && rotaryJoint.isValid()) {
            driveRotation(subLevel, null, facing, 1.0 / TICKS_PER_SECOND);
        }
    }

    /**
     * Turns the block attached to this bearing one step about its own centre.
     * <p>
     * The pose is set directly instead of only nudging the block's angular velocity. Adding
     * angular velocity alone left the block to the solver: gravity, the joint and any contact
     * could take that velocity away again, which is why the block turned a quarter of the way
     * and then sat there. Writing the pose keeps the bearing turning whatever the block weighs
     * or leans on, while the joint still holds the block on the bearing and keeps its contacts
     * off the world.
     */
    private static void driveRotation(ServerSubLevel subLevel, @Nullable ServerSubLevel parent, Direction facing,
                                      double deltaSeconds) {
        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        if (handle == null || !handle.isValid()) {
            return;
        }

        Vector3d axis = rotationAxis(parent, facing);
        double step = TARGET_ANGULAR_VELOCITY * Math.max(deltaSeconds, 1.0 / TICKS_PER_SECOND);

        // The pivot is the middle of the attached block, the same point the joint holds.
        var pose = subLevel.logicalPose();
        BlockPos plotAnchor = subLevel.getPlot().getCenterBlock();
        Vector3d pivot = new Vector3d(plotAnchor.getX() + 0.5, plotAnchor.getY() + 0.5, plotAnchor.getZ() + 0.5);
        pose.transformPosition(pivot);

        Quaterniond turn = new Quaterniond().fromAxisAngleRad(axis, step);
        Vector3d position = new Vector3d(pose.position()).sub(pivot).rotate(turn).add(pivot);
        Quaterniond orientation = turn.mul(new Quaterniond(pose.orientation()));

        Vector3d wanted = new Vector3d(axis).mul(TARGET_ANGULAR_VELOCITY);
        if (parent != null) {
            RigidBodyHandle parentHandle = RigidBodyHandle.of(parent);
            if (parentHandle != null && parentHandle.isValid()) {
                // Keep the same speed relative to the bearing, even when the bearing itself moves.
                wanted.add(new Vector3d(axis).mul(parentHandle.getAngularVelocity(new Vector3d()).dot(axis)));
            }
        }

        handle.teleport(position, orientation);

        // Velocities are read back after the teleport, so a teleport that clears them cannot
        // leave the block with a stale speed. The block then carries the turn it was given.
        Vector3d linear = new Vector3d();
        if (parent == null) {
            // A world-mounted bearing does not travel, so leftover falling speed is dropped
            // instead of letting it fight the joint every step.
            linear.set(handle.getLinearVelocity(new Vector3d())).negate();
        }
        Vector3d angular = wanted.sub(handle.getAngularVelocity(new Vector3d()));
        handle.addLinearAndAngularVelocity(linear, angular);
    }

    /** The world-space direction the bearing spins its block around. */
    private static Vector3d rotationAxis(@Nullable ServerSubLevel parent, Direction facing) {
        Vector3d axis = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        if (parent != null) {
            Quaterniondc orientation = parent.logicalPose().orientation();
            orientation.transform(axis);
        }
        return axis.normalize();
    }

    private boolean assembleAttachedBlock(ServerLevel level, Direction facing) {
        BlockPos targetPos = worldPosition.relative(facing);
        if (!level.hasChunkAt(targetPos)) {
            return false;
        }

        BlockState targetState = level.getBlockState(targetPos);
        // The target must belong to the same body as the bearing, whether that is
        // the stationary world or a moving Sable sub-level.
        SubLevel parent = Sable.HELPER.getContaining(level, worldPosition);
        if (targetState.isAir() || targetState.getDestroySpeed(level, targetPos) < 0.0F
                || Sable.HELPER.getContaining(level, targetPos) != parent) {
            return false;
        }

        BoundingBox3i bounds = new BoundingBox3i(
                targetPos.getX() - 1, targetPos.getY() - 1, targetPos.getZ() - 1,
                targetPos.getX() + 1, targetPos.getY() + 1, targetPos.getZ() + 1);
        try {
            ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(
                    level, targetPos, List.of(targetPos.immutable()), bounds);
            subLevelId = subLevel.getUniqueId();
            setChanged();
            return true;
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not assemble block at {}", worldPosition, targetPos,
                    exception);
            return false;
        }
    }

    private boolean disassembleAttachedBlock(ServerLevel level, ServerSubLevel subLevel, Direction facing) {
        if (releasing) {
            return false;
        }
        releasing = true;
        try {
            ServerSubLevel parent = findBearingSubLevel(level);
            if (parent != null) {
                return releaseIntoSubLevel(level, subLevel, facing);
            }
            return releaseIntoWorld(level, subLevel, facing);
        } finally {
            releasing = false;
        }
    }

    /** Releases the attached block back into the world. This path works for world bearings. */
    private boolean releaseIntoWorld(ServerLevel level, ServerSubLevel subLevel, Direction facing) {
        BlockPos destination = worldPosition.relative(facing);
        if (!level.getBlockState(destination).canBeReplaced()) {
            return false;
        }

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }

        SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(level);
        if (physicsSystem != null) {
            physicsSystem.getPipeline().resetVelocity(subLevel);
        }
        removeRotaryJoint();

        BlockPos plotBlock = subLevel.getPlot().getCenterBlock();
        List<BlockPos> blocks = List.of(plotBlock.immutable());
        BoundingBox3i bounds = new BoundingBox3i(
                plotBlock.getX() - 1, plotBlock.getY() - 1, plotBlock.getZ() - 1,
                plotBlock.getX() + 1, plotBlock.getY() + 1, plotBlock.getZ() + 1);
        SubLevelAssemblyHelper.AssemblyTransform transform = new SubLevelAssemblyHelper.AssemblyTransform(
                plotBlock, destination, 0, Rotation.NONE, level);

        try {
            SubLevelAssemblyHelper.moveOtherStuff(level, transform, blocks, bounds);
            SubLevelAssemblyHelper.moveTrackingPoints(level, bounds, null, transform);
            SubLevelAssemblyHelper.moveBlocks(level, transform, blocks);
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            clearAssemblyState();
            return true;
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not disassemble its block", worldPosition,
                    exception);
            return false;
        }
    }

    /**
     * Releases the attached block back into the sub-level the bearing sits on.
     * <p>
     * The world assembly helper writes through the level's chunks, which does not reach the plot of
     * the body the surviving block belongs to. It cleared the rotating block but left nothing
     * behind, so breaking a physicalized bearing made the rotating block vanish. Writing the block
     * back with the level's own setBlock targets the parent plot directly and is verified before the
     * released sub-level is deleted.
     */
    private boolean releaseIntoSubLevel(ServerLevel level, ServerSubLevel subLevel, Direction facing) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }

        BlockPos plotBlock = subLevel.getPlot().getCenterBlock();
        BlockState releasedState = level.getBlockState(plotBlock);
        if (releasedState.isAir()) {
            clearAssemblyState();
            return false;
        }
        CompoundTag releasedTag = saveBlockEntityTag(level, plotBlock);

        BlockPos destination = findReleaseDestination(level, facing);
        if (destination == null) {
            AstroDock.LOGGER.warn("Mechanical Bearing at {} has no free space for its attached block", worldPosition);
            return false;
        }

        removeRotaryJoint();

        try {
            if (!level.setBlock(destination, releasedState, Block.UPDATE_ALL)) {
                AstroDock.LOGGER.warn("Mechanical Bearing at {} could not release its block to {}", worldPosition,
                        destination);
                return false;
            }
            loadBlockEntityTag(level, destination, releasedTag);
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            clearAssemblyState();
            return true;
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not release its block into the sub-level",
                    worldPosition, exception);
            return false;
        }
    }

    /** Picks the first free position near the bearing, preferring the facing side. */
    private @Nullable BlockPos findReleaseDestination(ServerLevel level, Direction facing) {
        List<BlockPos> candidates = new ArrayList<>();
        candidates.add(worldPosition.relative(facing));
        candidates.add(worldPosition);
        for (Direction direction : Direction.values()) {
            candidates.add(worldPosition.relative(direction));
            candidates.add(worldPosition.relative(facing).relative(direction));
        }
        for (BlockPos candidate : candidates) {
            if (!level.hasChunkAt(candidate)) {
                continue;
            }
            if (level.getBlockState(candidate).canBeReplaced()) {
                return candidate.immutable();
            }
        }
        return null;
    }

    private static @Nullable CompoundTag saveBlockEntityTag(ServerLevel level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        return blockEntity == null ? null : blockEntity.saveWithFullMetadata(level.registryAccess());
    }

    private static void loadBlockEntityTag(ServerLevel level, BlockPos pos, @Nullable CompoundTag tag) {
        if (tag == null) {
            return;
        }
        CompoundTag positioned = tag.copy();
        positioned.putInt("x", pos.getX());
        positioned.putInt("y", pos.getY());
        positioned.putInt("z", pos.getZ());
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity != null) {
            blockEntity.loadWithComponents(positioned, level.registryAccess());
        }
    }

    private void createRotaryJoint(ServerLevel level, ServerSubLevel parent, ServerSubLevel subLevel, Direction facing) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(level);
        if (container == null || physicsSystem == null) {
            return;
        }

        // The joint sits in the middle of the attached block rather than on the face between
        // the block and the bearing. A block that pivots about its own centre never leaves its
        // own cube, so it cannot grind into the bearing or the ground and the bearing can keep
        // turning all the way round. Pivoting on the face made the block collide at a quarter
        // turn and stop dead whenever the bearing pointed sideways.
        BlockPos plotAnchor = subLevel.getPlot().getCenterBlock();
        BlockPos attachedPos = worldPosition.relative(facing);
        Vector3d worldAnchor = new Vector3d(
                attachedPos.getX() + 0.5,
                attachedPos.getY() + 0.5,
                attachedPos.getZ() + 0.5);
        Vector3d localAnchor = new Vector3d(
                plotAnchor.getX() + 0.5,
                plotAnchor.getY() + 0.5,
                plotAnchor.getZ() + 0.5);
        Vector3d axis = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());

        try {
            RotaryConstraintConfiguration config = new RotaryConstraintConfiguration(
                    worldAnchor, localAnchor, axis, axis);
            rotaryJoint = physicsSystem.getPipeline().addConstraint(parent, subLevel, config);
            if (rotaryJoint != null) {
                jointParentId = parent == null ? null : parent.getUniqueId();
                // The joint only has to hold the block on the bearing; rotation is driven by
                // correcting its angular velocity, so no motor is configured here.
                rotaryJoint.setContactsEnabled(false);
            }
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not create its rotary joint", worldPosition,
                    exception);
        }
    }

    private ServerSubLevel findBearingSubLevel(ServerLevel level) {
        SubLevel containing = Sable.HELPER.getContaining(level, worldPosition);
        return containing instanceof ServerSubLevel serverSubLevel ? serverSubLevel : null;
    }

    private ServerSubLevel findSubLevel(ServerLevel level) {
        if (subLevelId == null) {
            return null;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        SubLevel subLevel = container.getSubLevel(subLevelId);
        return subLevel instanceof ServerSubLevel serverSubLevel ? serverSubLevel : null;
    }

    public void onBearingRemoved(Direction facing) {
        if (level instanceof ServerLevel serverLevel && subLevelId != null) {
            ServerSubLevel subLevel = findSubLevel(serverLevel);
            if (subLevel != null && !subLevel.isRemoved()) {
                disassembleAttachedBlock(serverLevel, subLevel, facing);
            }
        }
        removeRotaryJoint();
    }

    private void removeRotaryJoint() {
        if (rotaryJoint != null && rotaryJoint.isValid()) {
            rotaryJoint.remove();
        }
        rotaryJoint = null;
        jointParentId = null;
    }

    private void clearAssemblyState() {
        removeRotaryJoint();
        subLevelId = null;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (subLevelId != null) {
            tag.putUUID(SUBLEVEL_ID_KEY, subLevelId);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        subLevelId = tag.hasUUID(SUBLEVEL_ID_KEY) ? tag.getUUID(SUBLEVEL_ID_KEY) : null;
        rotaryJoint = null;
    }
}
