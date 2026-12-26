package com.python121212.astrodock.block.entity;

import java.util.List;
import java.util.UUID;

import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.block.PhysicsAssemblerBlock;
import com.python121212.astrodock.glue.GlueData;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.FreeConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.FreeConstraintHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

// Adapted from Simulated's PhysicsAssemblerBlockEntity (MIT code, Simulated
// Team): disassembly first aligns the sub-level to the nearest yaw / block
// grid with a free constraint, then places the blocks back with the matching
// rotation. Create-specific parts (lever animation, GUIs, packets) are not
// ported; the stored glue box is a Super Glue area instead of an entity.
public class PhysicsAssemblerBlockEntity extends BlockEntity {
    private static final double LINEAR_STIFFNESS = 1000.0;
    private static final double LINEAR_DAMPING = 50.0;
    private static final double ANGULAR_STIFFNESS = 13000.0;
    private static final double ANGULAR_DAMPING = 1000.0;
    private static final int MAX_DISASSEMBLY_TICKS = 20;
    private static final double DISASSEMBLY_TOLERANCE_DEGREES = 4.0;

    private UUID subLevelId;
    private BlockPos plotAnchor;
    // Glue area that was physicalized together with this assembler, stored
    // relative to the suction target block (the block that sits at the plot
    // centre) so it can be restored around the blocks at disassembly.
    private boolean hasGlueBox;
    private BlockPos glueMinRel;
    private BlockPos glueMaxRel;
    // Last redstone signal level seen by this assembler in the world.
    // Edge-triggered automation compares against it: rising edge assembles,
    // falling edge disassembles. Persisted so a lever's state is not
    // re-interpreted as a fresh edge after a reload or a physicalize cycle.
    private boolean redstoneSignal;

    // Transient alignment state while disassembling (not saved to NBT).
    private boolean disassembling;
    private int disassemblingTicks;
    private int disassemblyReadyTicks;
    private int disassemblyAngle;
    private Quaterniondc disassemblyOrientation;
    private FreeConstraintHandle alignmentConstraint;
    private UUID disassemblePlayerId;

    public PhysicsAssemblerBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.PHYSICS_ASSEMBLER_TYPE.get(), pos, state);
    }

    public UUID getSubLevelId() {
        return this.subLevelId;
    }

    public BlockPos getPlotAnchor() {
        return this.plotAnchor;
    }

    public boolean isRedstoneSignal() {
        return this.redstoneSignal;
    }

    public void setRedstoneSignal(boolean redstoneSignal) {
        if (this.redstoneSignal != redstoneSignal) {
            this.redstoneSignal = redstoneSignal;
            this.setChanged();
        }
    }

    public void setSubLevel(UUID subLevelId, BlockPos plotAnchor) {
        this.subLevelId = subLevelId;
        this.plotAnchor = plotAnchor == null ? null : plotAnchor.immutable();
        this.setChanged();
    }

    public void clearSubLevel() {
        this.subLevelId = null;
        this.plotAnchor = null;
        this.hasGlueBox = false;
        this.glueMinRel = null;
        this.glueMaxRel = null;
        this.setChanged();
    }

    public boolean hasGlueBox() {
        return this.hasGlueBox;
    }

    public BlockPos getGlueMinRel() {
        return this.glueMinRel;
    }

    public BlockPos getGlueMaxRel() {
        return this.glueMaxRel;
    }

    public void setGlueBox(BlockPos minRel, BlockPos maxRel) {
        this.hasGlueBox = true;
        this.glueMinRel = minRel.immutable();
        this.glueMaxRel = maxRel.immutable();
        this.setChanged();
    }

    public void clearGlueBox() {
        this.hasGlueBox = false;
        this.glueMinRel = null;
        this.glueMaxRel = null;
        this.setChanged();
    }

    public void tick() {
        if (this.level == null || this.level.isClientSide || !this.disassembling) {
            return;
        }
        this.tickDisassembling();
    }

    /**
     * Starts aligning the sub-level to its nearest yaw / block grid so it can
     * be placed back cleanly. Ported from Simulated's startDisassembling.
     */
    public void startDisassembling(ServerLevel level, ServerSubLevel subLevel, UUID playerId) {
        if (this.disassembling) {
            // Already aligning: a second right-click (or a redstone edge while
            // the alignment runs) must not add a second constraint, otherwise
            // the first one is never removed and keeps fighting the body.
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        // A constraint may have been left behind by an interrupted alignment.
        this.stopDisassembling();
        PhysicsPipeline pipeline = container.physicsSystem().getPipeline();
        MassData massTracker = subLevel.getMassTracker();
        Vector3dc centerOfMass = massTracker != null ? massTracker.getCenterOfMass() : null;
        Vector3d anchorPos2 = centerOfMass != null
                ? new Vector3d(centerOfMass).floor().add(0.5, 0.5, 0.5)
                : new Vector3d(this.worldPosition.getX() + 0.5, this.worldPosition.getY() + 0.5, this.worldPosition.getZ() + 0.5);

        double closestYRotation = getClosestYaw(subLevel.logicalPose().orientation());
        double ninety = Math.PI / 2.0;
        int turns = -(int) Math.floor(closestYRotation / ninety + 0.5);
        this.disassemblyAngle = turns;

        FreeConstraintConfiguration config = new FreeConstraintConfiguration(new Vector3d(), anchorPos2,
                this.disassemblyOrientation = new Quaterniond().rotateY(turns * ninety));
        this.alignmentConstraint = pipeline.addConstraint(null, subLevel, config);

        this.alignmentConstraint.setMotor(ConstraintJointAxis.ANGULAR_X, 0.0, ANGULAR_STIFFNESS, ANGULAR_DAMPING, false, 0.0);
        this.alignmentConstraint.setMotor(ConstraintJointAxis.ANGULAR_Z, 0.0, ANGULAR_STIFFNESS, ANGULAR_DAMPING, false, 0.0);
        this.alignmentConstraint.setMotor(ConstraintJointAxis.ANGULAR_Y, 0.0, ANGULAR_STIFFNESS, ANGULAR_DAMPING, false, 0.0);

        this.alignmentConstraint.setMotor(ConstraintJointAxis.LINEAR_X, 0.0, 0.000001, LINEAR_DAMPING, false, 0.0);
        this.alignmentConstraint.setMotor(ConstraintJointAxis.LINEAR_Y, 0.0, 0.000001, LINEAR_DAMPING, false, 0.0);
        this.alignmentConstraint.setMotor(ConstraintJointAxis.LINEAR_Z, 0.0, 0.000001, LINEAR_DAMPING, false, 0.0);

        this.disassembling = true;
        this.disassemblingTicks = 0;
        this.disassemblyReadyTicks = 0;
        this.disassemblePlayerId = playerId;
    }

    private void tickDisassembling() {
        this.disassemblingTicks++;

        if (this.disassemblingTicks >= MAX_DISASSEMBLY_TICKS * 5) {
            this.assemblyFailed("astrodock.message.physics_assembler.could_not_align");
            return;
        }

        if (!(this.level instanceof ServerLevel level)) {
            this.stopDisassembling();
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SubLevel subLevel = container == null || this.subLevelId == null ? null : container.getSubLevel(this.subLevelId);
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) {
            this.stopDisassembling();
            return;
        }
        if (this.alignmentConstraint == null || !this.alignmentConstraint.isValid() || this.disassemblyOrientation == null) {
            this.stopDisassembling();
            return;
        }

        Pose3d pose = subLevel.logicalPose();
        double angle = pose.orientation().div(this.disassemblyOrientation, new Quaterniond()).angle();

        Vector3d current = pose.transformPosition(new Vector3d(pose.rotationPoint()).floor().add(0.5, 0.5, 0.5));
        Vector3d goal = current.floor(new Vector3d()).add(0.5, 0.5, 0.5);
        Vector3d localGoal = this.disassemblyOrientation.transformInverse(goal);

        this.alignmentConstraint.setMotor(ConstraintJointAxis.LINEAR_X, localGoal.x, LINEAR_STIFFNESS, LINEAR_DAMPING, false, 0.0);
        this.alignmentConstraint.setMotor(ConstraintJointAxis.LINEAR_Y, localGoal.y, LINEAR_STIFFNESS, LINEAR_DAMPING, false, 0.0);
        this.alignmentConstraint.setMotor(ConstraintJointAxis.LINEAR_Z, localGoal.z, LINEAR_STIFFNESS, LINEAR_DAMPING, false, 0.0);

        if (Math.toDegrees(Math.abs(angle)) <= DISASSEMBLY_TOLERANCE_DEGREES && current.distance(goal) < 0.2) {
            this.disassemblyReadyTicks++;
        } else {
            this.disassemblyReadyTicks = 0;
        }

        if (this.disassemblyReadyTicks > 5) {
            this.placeIntoWorld(level, serverSubLevel);
            this.stopDisassembling();
        }
    }

    private void placeIntoWorld(ServerLevel level, ServerSubLevel serverSubLevel) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        LevelPlot plot = serverSubLevel.getPlot();
        BoundingBox3i plotBounds = new BoundingBox3i(plot.getBoundingBox());

        List<BlockPos> blocks = PhysicsAssemblerBlock.collectPlotBlocks(level, plot);
        if (blocks.isEmpty()) {
            this.assemblyFailed("astrodock.message.physics_assembler.no_blocks");
            return;
        }

        // Anchor for the transform must be a plot-space position. Normally
        // this assembler sits in the plot itself; if it was placed in the
        // world with its suction cup against the body, fall back to the
        // stored plot anchor (the plot centre).
        BlockPos anchorPos = this.getBlockPos();
        if (this.plotAnchor != null && Sable.HELPER.getContaining(level, anchorPos) != serverSubLevel) {
            anchorPos = this.plotAnchor;
        }
        BlockPos goal = BlockPos.containing(serverSubLevel.logicalPose().transformPosition(Vec3.atCenterOf(anchorPos)));
        Rotation rotation = rotationFrom90DegRots(this.disassemblyAngle);
        SubLevelAssemblyHelper.AssemblyTransform transform = new SubLevelAssemblyHelper.AssemblyTransform(
                anchorPos, goal, rotation == Rotation.NONE ? 0 : (4 - rotation.ordinal()), rotation, level);
        BlockPos assemblerWorldPos = transform.apply(anchorPos);
        // Sync the stored redstone signal with the surroundings at the
        // restoration spot, so a lever that is on there is not mistaken
        // for a fresh rising edge (which would instantly re-assemble).
        this.setRedstoneSignal(level.hasNeighborSignal(assemblerWorldPos));

        // Restore the stored glue area around the restored blocks, rotated
        // together with them (the rel box is relative to the target block,
        // which sits at the plot anchor).
        if (this.hasGlueBox && this.plotAnchor != null && this.glueMinRel != null && this.glueMaxRel != null) {
            BlockPos minWorld = BlockPos.containing(transform.apply(Vec3.atCenterOf(this.plotAnchor.offset(this.glueMinRel))));
            BlockPos maxWorld = BlockPos.containing(transform.apply(Vec3.atCenterOf(this.plotAnchor.offset(this.glueMaxRel))));
            GlueData.Area restored = GlueData.Area.of(minWorld, maxWorld);
            GlueData.get(level).addArea(restored);
            AstroDock.LOGGER.debug("[astrodock-glue] restored glue box {} at goal {} rotation {}", restored, goal, rotation);
        }

        SubLevelAssemblyHelper.moveBlocks(level, transform, blocks);
        SubLevelAssemblyHelper.moveTrackingPoints(level, plotBounds, null, transform);

        UUID movedId = this.subLevelId;
        try {
            if (container != null) {
                container.removeSubLevel(serverSubLevel, SubLevelRemovalReason.REMOVED);
            }
        } catch (Exception e) {
            // The sub-level may already have been removed by the move; only
            // report it if it is actually still around afterwards (below).
            AstroDock.LOGGER.error("[astrodock-disassemble] removeSubLevel failed for {}: {}", movedId, e.toString());
        }
        if (container != null && movedId != null && container.getSubLevel(movedId) != null) {
            List<BlockPos> remaining = PhysicsAssemblerBlock.collectPlotBlocks(level, plot);
            AstroDock.LOGGER.error(
                    "[astrodock-disassemble] sub-level {} still exists after disassembly with {} block(s) left in the plot: {}",
                    movedId, remaining.size(), remaining);
        }
        AstroDock.LOGGER.info("[astrodock-disassemble] moved {} block(s) out of sub-level {}", blocks.size(), movedId);

        this.clearSubLevel();
        BlockState worldState = level.getBlockState(assemblerWorldPos);
        if (worldState.is(AstroDock.PHYSICS_ASSEMBLER.get())) {
            if (level.getBlockEntity(assemblerWorldPos) instanceof PhysicsAssemblerBlockEntity worldAssembler) {
                worldAssembler.clearSubLevel();
            }
            level.setBlock(assemblerWorldPos, worldState.setValue(PhysicsAssemblerBlock.POWERED, false), Block.UPDATE_ALL);
        }
        level.playSound(null, assemblerWorldPos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.messagePlayer("astrodock.message.physics_assembler.disassembled", blocks.size());
    }

    private void stopDisassembling() {
        if (this.alignmentConstraint != null && this.alignmentConstraint.isValid()) {
            this.alignmentConstraint.remove();
            this.alignmentConstraint = null;
        }
        this.disassemblingTicks = 0;
        this.disassemblyReadyTicks = 0;
        this.disassembling = false;
    }

    private void assemblyFailed(String key) {
        this.stopDisassembling();
        AstroDock.LOGGER.warn("[astrodock-disassemble] failed at {}: {}", this.worldPosition, key);
        this.messagePlayer(key);
    }

    private void messagePlayer(String key, Object... args) {
        if (this.disassemblePlayerId == null || !(this.level instanceof ServerLevel serverLevel)) {
            return;
        }
        ServerPlayer player = serverLevel.getServer().getPlayerList().getPlayer(this.disassemblePlayerId);
        if (player != null) {
            player.displayClientMessage(Component.translatable(key, args), true);
        }
    }

    @Override
    public void setRemoved() {
        this.stopDisassembling();
        super.setRemoved();
    }

    // Ported from Simulated's SimMathUtils: closest yaw of an orientation,
    // negated (Minecraft yaw convention).
    private static double getClosestYaw(Quaterniondc orientation) {
        return 2.0 * Math.atan2(-orientation.y(), orientation.w());
    }

    // Ported from Simulated's SimAssemblyHelper.rotationFrom90DegRots.
    private static Rotation rotationFrom90DegRots(int rots) {
        return switch (Math.floorMod(rots, 4)) {
            case 0 -> Rotation.NONE;
            case 1 -> Rotation.COUNTERCLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.CLOCKWISE_90;
            default -> throw new AssertionError(); // unreachable
        };
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("RedstoneSignal", this.redstoneSignal);
        if (this.subLevelId != null) {
            tag.putString("SubLevelId", this.subLevelId.toString());
        }
        if (this.plotAnchor != null) {
            tag.putIntArray("PlotAnchor", new int[] {
                    this.plotAnchor.getX(), this.plotAnchor.getY(), this.plotAnchor.getZ() });
        }
        if (this.hasGlueBox && this.glueMinRel != null && this.glueMaxRel != null) {
            tag.putBoolean("HasGlueBox", true);
            tag.putIntArray("GlueMinRel", new int[] {
                    this.glueMinRel.getX(), this.glueMinRel.getY(), this.glueMinRel.getZ() });
            tag.putIntArray("GlueMaxRel", new int[] {
                    this.glueMaxRel.getX(), this.glueMaxRel.getY(), this.glueMaxRel.getZ() });
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.subLevelId = null;
        this.plotAnchor = null;
        this.hasGlueBox = false;
        this.glueMinRel = null;
        this.glueMaxRel = null;
        this.redstoneSignal = tag.getBoolean("RedstoneSignal");
        if (tag.contains("SubLevelId")) {
            try {
                this.subLevelId = UUID.fromString(tag.getString("SubLevelId"));
            } catch (IllegalArgumentException ignored) {
                this.subLevelId = null;
            }
        }
        if (tag.contains("PlotAnchor")) {
            int[] anchor = tag.getIntArray("PlotAnchor");
            if (anchor.length == 3) {
                this.plotAnchor = new BlockPos(anchor[0], anchor[1], anchor[2]);
            }
        }
        if (tag.getBoolean("HasGlueBox") && tag.contains("GlueMinRel") && tag.contains("GlueMaxRel")) {
            int[] min = tag.getIntArray("GlueMinRel");
            int[] max = tag.getIntArray("GlueMaxRel");
            if (min.length == 3 && max.length == 3) {
                this.hasGlueBox = true;
                this.glueMinRel = new BlockPos(min[0], min[1], min[2]);
                this.glueMaxRel = new BlockPos(max[0], max[1], max[2]);
            }
        }
    }
}
