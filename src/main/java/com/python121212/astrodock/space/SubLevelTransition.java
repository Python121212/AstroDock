package com.python121212.astrodock.space;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;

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
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Moves whole Sable sub-levels (ships) between dimensions without a visible reload.
 *
 * <p>The blocks of a sub-level live in a plot owned by the {@link ServerSubLevelContainer} of a
 * single {@link ServerLevel}, so a ship cannot simply be re-parented. Instead this copies the
 * plot into the destination container, keeps the pose and velocity, and removes the original.</p>
 *
 * <p>The destination sub-level is given a <b>fresh UUID</b> and every reference to the old UUID
 * inside the saved plot is rewritten, so it spawns on clients exactly like a newly assembled ship.
 * Re-using the old UUID made Sable's tracking system believe clients already knew the sub-level,
 * which left the ship invisible after a transition. Spawning is also delayed by
 * {@link #SPAWN_DELAY_TICKS} ticks so the client has finished switching dimensions.</p>
 */
public final class SubLevelTransition {
    /** Vertical slack used when collecting entities that ride along with a ship. */
    private static final double ENTITY_MARGIN = 1.5;

    /** Ticks to wait after the crew is moved before the ship is spawned on the other side. */
    private static final int SPAWN_DELAY_TICKS = 3;

    private static final int TAG_COMPOUND = Tag.TAG_COMPOUND;

    private static final List<PendingTransfer> PENDING = new ArrayList<>();

    private SubLevelTransition() {
    }

    /**
     * Starts a transfer. The riders are moved immediately (so the destination level is loaded and
     * the client has switched dimensions) while the ship itself is spawned a few ticks later.
     *
     * @return {@code true} when the transfer was accepted
     */
    public static boolean queue(ServerSubLevel subLevel, ServerLevel target, double targetY) {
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
            AstroDock.LOGGER.error("[AstroDock] cannot transfer {}: no Sable container for {} -> {}",
                    subLevel.getUniqueId(), source.dimension().location(), target.dimension().location());
            return false;
        }

        ServerLevelPlot sourcePlot = subLevel.getPlot();
        Pose3d sourcePose = subLevel.logicalPose();
        if (sourcePlot == null || sourcePose == null) {
            return false;
        }

        Vector3d sourcePos = new Vector3d(sourcePose.position());
        if (!isFinite(sourcePos)) {
            AstroDock.LOGGER.error("[AstroDock] cannot transfer {}: invalid pose {}", subLevel.getUniqueId(), sourcePose);
            return false;
        }

        CompoundTag plotTag;
        Vector3d linearVelocity = new Vector3d();
        Vector3d angularVelocity = new Vector3d();
        ChunkPos sourceOrigin;
        try {
            plotTag = sourcePlot.save();
            PhysicsPipeline sourcePipeline = sourceContainer.physicsSystem().getPipeline();
            sourcePipeline.getLinearVelocity(subLevel, linearVelocity);
            sourcePipeline.getAngularVelocity(subLevel, angularVelocity);
            sourceOrigin = sourcePlot.toGlobal(new ChunkPos(0, 0));
        } catch (Throwable throwable) {
            AstroDock.LOGGER.error("[AstroDock] failed to serialize sub-level {}", subLevel.getUniqueId(), throwable);
            return false;
        }

        Pose3d targetPose = new Pose3d(sourcePose);
        targetPose.position().set(sourcePos.x, targetY, sourcePos.z);

        double dy = targetY - sourcePos.y();
        List<Rider> riders = carryEntities(subLevel, target, dy);

        UUID oldUuid = subLevel.getUniqueId();
        String name = subLevel.getName();

        PENDING.add(new PendingTransfer(
                target,
                targetPose,
                plotTag,
                sourceOrigin,
                linearVelocity,
                angularVelocity,
                name,
                oldUuid,
                riders,
                SPAWN_DELAY_TICKS));

        sourceContainer.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);

        AstroDock.LOGGER.info("[AstroDock] queued sub-level {} ({} riders) {} -> {} at Y {}",
                oldUuid, riders.size(), source.dimension().location(), target.dimension().location(), targetY);
        return true;
    }

    /** Advances pending transfers; called once per server tick. */
    public static void onServerTick(ServerTickEvent.Post event) {
        tickPending(event.getServer());
    }

    private static void tickPending(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        for (Iterator<PendingTransfer> iterator = PENDING.iterator(); iterator.hasNext();) {
            PendingTransfer pending = iterator.next();
            if (pending.target.getServer() != server) {
                iterator.remove();
                continue;
            }
            if (pending.delay > 0) {
                pending.delay--;
                continue;
            }

            iterator.remove();
            try {
                spawn(pending);
            } catch (Throwable throwable) {
                AstroDock.LOGGER.error("[AstroDock] failed to spawn transferred sub-level {} in {}",
                        pending.oldUuid, pending.target.dimension().location(), throwable);
            }
        }
    }

    /** Drops queued transfers, e.g. when the server shuts down. */
    public static void clearPending() {
        PENDING.clear();
    }

    private static boolean spawn(PendingTransfer pending) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(pending.target);
        if (container == null) {
            return false;
        }

        int[] plot = findFreePlot(container);
        if (plot == null) {
            AstroDock.LOGGER.error("[AstroDock] destination plot grid is full in {}", pending.target.dimension().location());
            return false;
        }

        UUID newUuid = UUID.randomUUID();
        SubLevel allocated = container.allocateSubLevel(newUuid, plot[0], plot[1], pending.pose);
        if (!(allocated instanceof ServerSubLevel copy)) {
            return false;
        }

        ServerLevelPlot targetPlot = copy.getPlot();
        rebasePlotTag(pending.plotTag, pending.sourceOrigin, targetPlot, pending.oldUuid, newUuid);
        targetPlot.load(pending.plotTag);

        PhysicsPipeline pipeline = container.physicsSystem().getPipeline();
        copy.logicalPose().set(pending.pose);
        pipeline.teleport(copy, pending.pose.position(), pending.pose.orientation());
        copy.updateLastPose();
        pipeline.addLinearAndAngularVelocity(copy, pending.linearVelocity, pending.angularVelocity);
        if (pending.name != null) {
            copy.setName(pending.name);
        }
        copy.updateBoundingBox();
        copy.forceUpdateGlobalBounds();

        // Re-pin the crew: they spent a few ticks in the destination level while the ship was
        // still being restored, so put them back on the exact spot relative to the hull.
        for (Rider rider : pending.riders) {
            Entity entity = pending.target.getEntity(rider.id());
            if (entity != null) {
                place(entity, pending.target, rider.position());
            }
        }

        AstroDock.LOGGER.info("[AstroDock] spawned sub-level {} as {} in {} at {} ({} riders re-placed)",
                pending.oldUuid, newUuid, pending.target.dimension().location(), pending.pose.position(), pending.riders.size());
        return true;
    }

    /**
     * Finds a free local plot in {@code container}.
     *
     * @return {@code {localPlotX, localPlotZ}} or {@code null} when the destination grid is full
     */
    private static int[] findFreePlot(ServerSubLevelContainer container) {
        int side = 1 << container.getLogSideLength();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                if (container.getSubLevel(x, z) == null) {
                    return new int[] { x, z };
                }
            }
        }
        return null;
    }

    /**
     * Block entity tags saved by {@link ServerLevelPlot#save()} carry absolute plot coordinates, so
     * they have to be shifted when the destination plot sits at a different offset. The per-chunk
     * light flag (which Sable saves on the root tag) is restored as well, and every reference to
     * the old sub-level UUID inside the plot is rewritten to the new one.
     */
    private static void rebasePlotTag(
            CompoundTag plotTag,
            ChunkPos sourceOrigin,
            ServerLevelPlot targetPlot,
            UUID oldUuid,
            UUID newUuid) {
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

        rewriteUuid(plotTag, oldUuid, newUuid);
    }

    /** Recursively replaces references to {@code oldUuid} (string or int-array form) with {@code newUuid}. */
    private static void rewriteUuid(Tag tag, UUID oldUuid, UUID newUuid) {
        if (tag instanceof CompoundTag compound) {
            for (String key : new ArrayList<>(compound.getAllKeys())) {
                Tag child = compound.get(key);
                if (child == null) {
                    continue;
                }
                Tag replacement = replaceUuid(child, oldUuid, newUuid);
                if (replacement != null) {
                    compound.put(key, replacement);
                } else {
                    rewriteUuid(child, oldUuid, newUuid);
                }
            }
        } else if (tag instanceof ListTag list) {
            for (int i = 0; i < list.size(); i++) {
                Tag child = list.get(i);
                Tag replacement = replaceUuid(child, oldUuid, newUuid);
                if (replacement != null) {
                    list.set(i, replacement);
                } else {
                    rewriteUuid(child, oldUuid, newUuid);
                }
            }
        }
    }

    private static Tag replaceUuid(Tag tag, UUID oldUuid, UUID newUuid) {
        if (tag instanceof StringTag stringTag) {
            return stringTag.getAsString().equalsIgnoreCase(oldUuid.toString())
                    ? StringTag.valueOf(newUuid.toString())
                    : null;
        }
        if (tag instanceof IntArrayTag intArrayTag && intArrayTag.getAsIntArray().length == 4) {
            try {
                if (oldUuid.equals(NbtUtils.loadUUID(intArrayTag))) {
                    return NbtUtils.createUUID(newUuid);
                }
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * Teleports every entity standing on or inside the sub-level to the destination, preserving
     * its pose relative to the ship.
     *
     * @return the riders and the exact destination position each of them should end up at
     */
    private static List<Rider> carryEntities(ServerSubLevel subLevel, ServerLevel target, double dy) {
        List<Rider> riders = new ArrayList<>();
        BoundingBox3dc bounds = subLevel.boundingBox();
        if (bounds == null) {
            return riders;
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
            Vec3 position = entity.position().add(0.0, dy, 0.0);
            riders.add(new Rider(entity.getUUID(), position));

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
        return riders;
    }

    private static void place(Entity entity, ServerLevel level, Vec3 position) {
        entity.setDeltaMovement(Vec3.ZERO);
        if (entity instanceof ServerPlayer player) {
            player.teleportTo(level, position.x, position.y, position.z, Set.of(), player.getYRot(), player.getXRot());
        } else {
            entity.moveTo(position.x, position.y, position.z, entity.getYRot(), entity.getXRot());
            entity.setPos(position);
        }
    }

    private static boolean isFinite(Vector3d vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    private record Rider(UUID id, Vec3 position) {
    }

    private static final class PendingTransfer {
        private final ServerLevel target;
        private final Pose3d pose;
        private final CompoundTag plotTag;
        private final ChunkPos sourceOrigin;
        private final Vector3d linearVelocity;
        private final Vector3d angularVelocity;
        private final String name;
        private final UUID oldUuid;
        private final List<Rider> riders;
        private int delay;

        private PendingTransfer(
                ServerLevel target,
                Pose3d pose,
                CompoundTag plotTag,
                ChunkPos sourceOrigin,
                Vector3d linearVelocity,
                Vector3d angularVelocity,
                String name,
                UUID oldUuid,
                List<Rider> riders,
                int delay) {
            this.target = target;
            this.pose = pose;
            this.plotTag = plotTag;
            this.sourceOrigin = sourceOrigin;
            this.linearVelocity = linearVelocity;
            this.angularVelocity = angularVelocity;
            this.name = name;
            this.oldUuid = oldUuid;
            this.riders = riders;
            this.delay = delay;
        }
    }
}
