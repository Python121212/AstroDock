package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.util.List;
import java.util.UUID;

/** Server-side assembly and rotary-joint controller for a Mechanical Bearing. */
public final class MechanicalBearingBlockEntity extends BlockEntity {
    private static final String SUBLEVEL_ID_KEY = "BearingSubLevel";
    private static final String ANGLE_KEY = "BearingAngle";
    private static final double ROTATIONS_PER_MINUTE = 4.0;
    private static final double RADIANS_PER_TICK = Math.PI * 2.0 * ROTATIONS_PER_MINUTE / (60.0 * 20.0);
    private static final double MOTOR_STIFFNESS = 80.0;
    private static final double MOTOR_DAMPING = 12.0;

    private UUID subLevelId;
    private double commandedAngle;
    private boolean wasPowered;
    private RotaryConstraintHandle rotaryJoint;

    public MechanicalBearingBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.MECHANICAL_BEARING_BLOCK_ENTITY.get(), pos, state);
    }

    public static void serverTick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
                                  MechanicalBearingBlockEntity bearing) {
        if (level instanceof ServerLevel serverLevel) {
            bearing.tickServer(serverLevel, state);
        }
    }

    private void tickServer(ServerLevel level, BlockState state) {
        boolean powered = level.hasNeighborSignal(worldPosition);
        if (powered != wasPowered) {
            wasPowered = powered;
            setChanged();
            if (powered && subLevelId == null) {
                assembleAttachedBlock(level, state.getValue(MechanicalBearingBlock.FACING));
            }
        }

        if (subLevelId == null) {
            return;
        }

        ServerSubLevel subLevel = findSubLevel(level);
        if (subLevel == null || subLevel.isRemoved()) {
            subLevelId = null;
            commandedAngle = 0.0;
            rotaryJoint = null;
            setChanged();
            return;
        }

        if (rotaryJoint == null || !rotaryJoint.isValid()) {
            createRotaryJoint(level, subLevel, state.getValue(MechanicalBearingBlock.FACING));
        }

        if (rotaryJoint != null && rotaryJoint.isValid() && powered) {
            commandedAngle += RADIANS_PER_TICK;
            rotaryJoint.setMotor(RotaryConstraintHandle.DEFAULT_AXIS, commandedAngle,
                    MOTOR_STIFFNESS, MOTOR_DAMPING, false, 0.0);
            if (level.getGameTime() % 20L == 0L) {
                setChanged();
            }
        }
    }

    private void assembleAttachedBlock(ServerLevel level, Direction facing) {
        BlockPos targetPos = worldPosition.relative(facing);
        if (!level.hasChunkAt(targetPos)) {
            return;
        }

        BlockState targetState = level.getBlockState(targetPos);
        if (targetState.isAir() || targetState.getDestroySpeed(level, targetPos) < 0.0F
                || Sable.HELPER.getContaining(level, targetPos) != null) {
            return;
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
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not assemble block at {}", worldPosition, targetPos,
                    exception);
        }
    }

    private void createRotaryJoint(ServerLevel level, ServerSubLevel subLevel, Direction facing) {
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
            rotaryJoint = physicsSystem.getPipeline().addConstraint(null, subLevel, config);
            if (rotaryJoint != null) {
                rotaryJoint.setMotor(RotaryConstraintHandle.DEFAULT_AXIS, commandedAngle,
                        MOTOR_STIFFNESS, MOTOR_DAMPING, false, 0.0);
            }
        } catch (RuntimeException exception) {
            AstroDock.LOGGER.error("Mechanical Bearing at {} could not create its rotary joint", worldPosition,
                    exception);
        }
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

    public void onBearingRemoved() {
        if (level instanceof ServerLevel serverLevel) {
            ServerSubLevel subLevel = findSubLevel(serverLevel);
            SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(serverLevel);
            if (subLevel != null && physicsSystem != null) {
                physicsSystem.getPipeline().resetVelocity(subLevel);
            }
        }
        if (rotaryJoint != null && rotaryJoint.isValid()) {
            rotaryJoint.remove();
        }
        rotaryJoint = null;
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
        wasPowered = false;
        rotaryJoint = null;
    }

}
