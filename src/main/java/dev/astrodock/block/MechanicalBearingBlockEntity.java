package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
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
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.util.List;
import java.util.UUID;

/** Server-side assembly and rotary-joint controller for a Mechanical Bearing. */
public final class MechanicalBearingBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    private static final String SUBLEVEL_ID_KEY = "BearingSubLevel";
    private static final String ANGLE_KEY = "BearingAngle";
    private static final double ROTATIONS_PER_MINUTE = 4.0;
    private static final double RADIANS_PER_TICK = Math.PI * 2.0 * ROTATIONS_PER_MINUTE / (60.0 * 20.0);
    private static final double MOTOR_STIFFNESS = 80.0;
    private static final double MOTOR_DAMPING = 12.0;

    private UUID subLevelId;
    private double commandedAngle;
    private RotaryConstraintHandle rotaryJoint;
    private UUID jointParentId;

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
        if (rotaryJoint != null && !java.util.Objects.equals(jointParentId, parentId)) {
            removeRotaryJoint();
        }
        if (rotaryJoint == null || !rotaryJoint.isValid()) {
            createRotaryJoint(level, parent, subLevel, facing);
        }

        if (rotaryJoint != null && rotaryJoint.isValid()) {
            commandedAngle += RADIANS_PER_TICK;
            rotaryJoint.setMotor(RotaryConstraintHandle.DEFAULT_AXIS, commandedAngle,
                    MOTOR_STIFFNESS, MOTOR_DAMPING, false, 0.0);
            if (level.getGameTime() % 20L == 0L) {
                setChanged();
            }
        }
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
            commandedAngle = 0.0;
            setChanged();
            return true;
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not assemble block at {}", worldPosition, targetPos,
                    exception);
            return false;
        }
    }

    private boolean disassembleAttachedBlock(ServerLevel level, ServerSubLevel subLevel, Direction facing) {
        BlockPos destination = worldPosition.relative(facing);
        if (!level.getBlockState(destination).canBeReplaced()) {
            return false;
        }

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }

        SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(level);
        if (physicsSystem != null && findBearingSubLevel(level) == null) {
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
            SubLevelAssemblyHelper.moveTrackingPoints(level, bounds, findBearingSubLevel(level), transform);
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

    private void createRotaryJoint(ServerLevel level, ServerSubLevel parent, ServerSubLevel subLevel, Direction facing) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(level);
        if (container == null || physicsSystem == null) {
            return;
        }

        BlockPos plotAnchor = subLevel.getPlot().getCenterBlock();
        Vector3d worldAnchor = new Vector3d(
                worldPosition.getX() + 0.5 + facing.getStepX() * 0.5,
                worldPosition.getY() + 0.5 + facing.getStepY() * 0.5,
                worldPosition.getZ() + 0.5 + facing.getStepZ() * 0.5);
        Vector3d localAnchor = new Vector3d(
                plotAnchor.getX() + 0.5 - facing.getStepX() * 0.5,
                plotAnchor.getY() + 0.5 - facing.getStepY() * 0.5,
                plotAnchor.getZ() + 0.5 - facing.getStepZ() * 0.5);
        Vector3d axis = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());

        try {
            RotaryConstraintConfiguration config = new RotaryConstraintConfiguration(
                    worldAnchor, localAnchor, axis, axis);
            rotaryJoint = physicsSystem.getPipeline().addConstraint(parent, subLevel, config);
            if (rotaryJoint != null) {
                jointParentId = parent == null ? null : parent.getUniqueId();
                rotaryJoint.setMotor(RotaryConstraintHandle.DEFAULT_AXIS, commandedAngle,
                        MOTOR_STIFFNESS, MOTOR_DAMPING, false, 0.0);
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
        commandedAngle = 0.0;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (subLevelId != null) {
            tag.putUUID(SUBLEVEL_ID_KEY, subLevelId);
        }
        tag.putDouble(ANGLE_KEY, commandedAngle);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        subLevelId = tag.hasUUID(SUBLEVEL_ID_KEY) ? tag.getUUID(SUBLEVEL_ID_KEY) : null;
        commandedAngle = tag.getDouble(ANGLE_KEY);
        rotaryJoint = null;
    }
}
