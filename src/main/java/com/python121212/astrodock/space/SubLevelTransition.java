package com.python121212.astrodock.space;

import java.util.List;
import java.util.UUID;

import org.joml.Vector3d;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Moves whole Sable sub-levels (ships) between dimensions without a visible reload.
 *
 * <p>The blocks of a sub-level live in a plot owned by the {@link ServerSubLevelContainer} of a
 * single {@link ServerLevel}, so a ship cannot simply be re-parented. Instead this copies the
 * plot into the destination container, keeps the sub-level UUID (so thrusters, physics
 * assemblers and other block entities that reference it keep working), restores the pose and
 * velocity, and finally removes the original. Everything happens in one server tick, so the ship
 * never disappears from the player's point of view.</p>
 */
public final class SubLevelTransition {
    /** Vertical slack used when collecting entities that ride along with a ship. */
    private static final double ENTITY_MARGIN = 1.5;

    private static final int TAG_COMPOUND = Tag.TAG_COMPOUND;

    private SubLevelTransition() {
    }

    /**
     * Copies {@code subLevel} into {@code target} at {@code targetY}, carrying over its blocks,
     * block entities, pose, velocity, name and the entities standing on it.
     *
     * @return {@code true} when the ship now lives in {@code target}
     */
    public static boolean transfer(ServerSubLevel subLevel, ServerLevel target, double targetY) {
        if (subLevel == null || subLevel.isRemoved()) {
            return false;
        }

        ServerLevel source = subLevel.getLevel();
        if (source == target) {
            return false;
        }

        ServerSubLevelContainer sourceContainer = SubLevelContainer.getContainer(source);
        ServerSubLevelContainer targetContainer = SubLevelContainer.getContainer(target);
        if (sourceContainer == null || targetContainer == null) {
            return false;
        }

        ServerLevelPlot sourcePlot = subLevel.getPlot();
        Pose3d sourcePose = subLevel.logicalPose();
        if (sourcePlot == null || sourcePose == null) {
            return false;
        }

        Vector3d sourcePos = new Vector3d(sourcePose.position());
        if (!isFinite(sourcePos)) {
            return false;
        }

        Vector3d targetPos = new Vector3d(sourcePos.x, targetY, sourcePos.z);
        Pose3d targetPose = new Pose3d(sourcePose);
        targetPose.position().set(targetPos);

        // Pick the destination plot up-front so a failure cannot strand entities mid-air.
        int[] localPlot = findFreePlot(targetContainer, sourceContainer, sourcePlot);
        if (localPlot == null) {
            return false;
        }

        CompoundTag plotTag;
        Vector3d linearVelocity = new Vector3d();
        Vector3d angularVelocity = new Vector3d();
        String name = subLevel.getName();
        UUID uuid = subLevel.getUniqueId();

        try {
            plotTag = sourcePlot.save();
            PhysicsPipeline sourcePipeline = sourceContainer.physicsSystem().getPipeline();
            sourcePipeline.getLinearVelocity(subLevel, linearVelocity);
            sourcePipeline.getAngularVelocity(subLevel, angularVelocity);
        } catch (Exception exception) {
            return false;
        }

        // Move the riders first: they must be present in the destination level before the plot is
        // loaded, otherwise Sable has nobody to send the new sub-level chunks to.
        carryEntities(subLevel, target, targetPos.x - sourcePos.x, targetY - sourcePos.y, targetPos.z - sourcePos.z);

        ServerSubLevel copy;
        try {
            SubLevel allocated = targetContainer.allocateSubLevel(uuid, localPlot[0], localPlot[1], targetPose);
            if (!(allocated instanceof ServerSubLevel serverSubLevel)) {
                return false;
            }
            copy = serverSubLevel;
        } catch (Exception exception) {
            return false;
        }

        ServerLevelPlot targetPlot = copy.getPlot();
        try {
            rebasePlotTag(plotTag, sourcePlot, targetPlot);
            targetPlot.load(plotTag);
        } catch (Exception exception) {
            targetContainer.removeSubLevel(copy, SubLevelRemovalReason.REMOVED);
            return false;
        }

        PhysicsPipeline targetPipeline = targetContainer.physicsSystem().getPipeline();
        copy.logicalPose().set(targetPose);
        targetPipeline.teleport(copy, targetPos, targetPose.orientation());
        copy.updateLastPose();
        targetPipeline.addLinearAndAngularVelocity(copy, linearVelocity, angularVelocity);
        if (name != null) {
            copy.setName(name);
        }
        copy.updateBoundingBox();
        copy.forceUpdateGlobalBounds();

        sourceContainer.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
        return true;
    }

    /**
     * Finds a free local plot in {@code targetContainer}, preferring the plot coordinates the ship
     * already used so that block entity positions (which are absolute plot coordinates) stay valid.
     *
     * @return {@code {localPlotX, localPlotZ}} or {@code null} when the destination grid is full
     */
    private static int[] findFreePlot(
            ServerSubLevelContainer targetContainer,
            ServerSubLevelContainer sourceContainer,
            ServerLevelPlot sourcePlot) {
        int side = 1 << targetContainer.getLogSideLength();

        int preferredX = sourcePlot.plotPos.x - sourceContainer.getOrigin().x;
        int preferredZ = sourcePlot.plotPos.z - sourceContainer.getOrigin().y;
        if (isFree(targetContainer, preferredX, preferredZ, side)) {
            return new int[] { preferredX, preferredZ };
        }

        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                if (isFree(targetContainer, x, z, side)) {
                    return new int[] { x, z };
                }
            }
        }
        return null;
    }

    private static boolean isFree(ServerSubLevelContainer container, int x, int z, int side) {
        return x >= 0 && z >= 0 && x < side && z < side && container.getSubLevel(x, z) == null;
    }

    /**
     * Block entity tags saved by {@link ServerLevelPlot#save()} carry absolute plot coordinates.
     * When the destination plot sits at a different offset the tags have to be shifted, and the
     * per-chunk light flag (which Sable writes to the root tag) has to be restored.
     */
    private static void rebasePlotTag(CompoundTag plotTag, ServerLevelPlot sourcePlot, ServerLevelPlot targetPlot) {
        ChunkPos sourceOrigin = sourcePlot.toGlobal(new ChunkPos(0, 0));
        ChunkPos targetOrigin = targetPlot.toGlobal(new ChunkPos(0, 0));

        int shiftX = (targetOrigin.x - sourceOrigin.x) << 4;
        int shiftZ = (targetOrigin.z - sourceOrigin.z) << 4;
        boolean lightCorrect = plotTag.getBoolean("isLightOn");

        CompoundTag chunks = plotTag.getCompound("chunks");
        for (String key : chunks.getAllKeys()) {
            CompoundTag chunkTag = chunks.getCompound(key);
            chunkTag.putBoolean("isLightOn", lightCorrect);

            ListTag blockEntities = chunkTag.getList("block_entities", TAG_COMPOUND);
            if (shiftX != 0 || shiftZ != 0) {
                for (int i = 0; i < blockEntities.size(); i++) {
                    CompoundTag blockEntityTag = blockEntities.getCompound(i);
                    if (blockEntityTag.contains("x")) {
                        blockEntityTag.putInt("x", blockEntityTag.getInt("x") + shiftX);
                    }
                    if (blockEntityTag.contains("z")) {
                        blockEntityTag.putInt("z", blockEntityTag.getInt("z") + shiftZ);
                    }
                    blockEntities.set(i, blockEntityTag);
                }
                chunkTag.put("block_entities", blockEntities);
            }
            chunks.put(key, chunkTag);
        }
    }

    /**
     * Teleports every entity standing on or inside the sub-level to the destination, preserving
     * its pose relative to the ship.
     */
    private static void carryEntities(ServerSubLevel subLevel, ServerLevel target, double dx, double dy, double dz) {
        BoundingBox3dc bounds = subLevel.boundingBox();
        if (bounds == null) {
            return;
        }

        AABB area = new AABB(
                bounds.minX() - ENTITY_MARGIN,
                bounds.minY() - ENTITY_MARGIN,
                bounds.minZ() - ENTITY_MARGIN,
                bounds.maxX() + ENTITY_MARGIN,
                bounds.maxY() + ENTITY_MARGIN,
                bounds.maxZ() + ENTITY_MARGIN);

        ServerLevel source = subLevel.getLevel();
        List<Entity> entities = source.getEntities((Entity) null, area,
                entity -> !entity.isRemoved() && !entity.isPassenger());
        for (Entity entity : entities) {
            if (entity.level() != source) {
                continue;
            }
            Vec3 position = entity.position().add(dx, dy, dz);
            DimensionTransition transition = new DimensionTransition(
                    target,
                    position,
                    entity.getDeltaMovement(),
                    entity.getYRot(),
                    entity.getXRot(),
                    DimensionTransition.DO_NOTHING);
            entity.fallDistance = 0.0F;
            entity.changeDimension(transition);
        }
    }

    private static boolean isFinite(Vector3d vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
