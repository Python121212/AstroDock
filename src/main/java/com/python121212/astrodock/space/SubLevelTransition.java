package com.python121212.astrodock.space;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.Locale;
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
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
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
 * <p>Three things matter for correctness:</p>
 * <ul>
 *   <li>The destination sub-level gets a <b>fresh UUID</b> and every reference to the old UUID in
 *       the saved plot is rewritten, so it spawns on clients exactly like a newly assembled ship.</li>
 *   <li>Destination plots are picked from the container's <b>occupancy bitset</b> (which includes
 *       sub-levels that are currently unloaded) and are searched <b>from the top of the grid</b>,
 *       so a transfer never steals the plot of a ship that is merely parked/unloaded.</li>
 *   <li>The ship is spawned a few ticks after the original is removed, so Sable ejects the crew
 *       into world space first and the clients on the other side have switched dimensions.</li>
 * </ul>
 */
public final class SubLevelTransition {
    /** Slack used when collecting entities that ride along with a ship. */
    private static final double ENTITY_MARGIN = 2.0;

    /** Ticks to wait after the crew is moved before the ship is spawned on the other side. */
    private static final int SPAWN_DELAY_TICKS = 3;

    /** Radius in which players are nudged so their chunk view is refreshed after a spawn. */
    private static final double TRACKING_NUDGE_RADIUS = 128.0;

    private static final int TAG_COMPOUND = Tag.TAG_COMPOUND;

    private static final List<PendingTransfer> PENDING = new ArrayList<>();

    private SubLevelTransition() {
    }

    /**
     * Starts a transfer. The original sub-level is removed immediately (which makes Sable eject the
     * crew into world space) and the ship itself is spawned in the destination a few ticks later.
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
        BoundingBox3dc bounds = subLevel.boundingBox();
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

        UUID oldUuid = subLevel.getUniqueId();
        String name = subLevel.getName();
        double dy = targetY - sourcePos.y();

        // Remove first: Sable ejects everything inside the hull (players on deck, loose items,
        // mobs in the plot space) into world space at the old position, where we can pick it up.
        sourceContainer.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
        List<Rider> riders = carryEntities(source, target, bounds, dy);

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
                SPAWN_DELAY_TICKS,
                source.dimension(),
                new Vector3d(sourcePos)));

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

    /**
     * Relocates every loaded sub-level of {@code level} that sits in the lower part of the plot grid
     * to a free plot near the top of the grid.
     *
     * <p>Sable hands out plots from the bottom of the grid, and a ship that is unloaded (parked) is
     * not part of the container's occupancy until it is loaded again. Moving our own ships out of
     * that low region keeps them from ever colliding with a parked ship, and also repairs saves
     * where such a collision already happened: once the blocker moves away, the parked ship can be
     * loaded again.</p>
     *
     * @return how many sub-levels were moved
     */
    public static int rescueLowPlots(ServerLevel level) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return 0;
        }
        int threshold = (1 << container.getLogSideLength()) * (1 << container.getLogSideLength()) / 4;
        int moved = 0;

        for (ServerSubLevel subLevel : new ArrayList<>(container.getAllSubLevels())) {
            if (subLevel.isRemoved() || subLevel.getPlot() == null) {
                continue;
            }
            int index = plotIndex(container, subLevel.getPlot());
            if (index < 0 || index >= threshold) {
                continue;
            }
            if (relocate(container, subLevel)) {
                moved++;
            }
        }

        if (moved > 0) {
            AstroDock.LOGGER.info("[AstroDock] relocated {} sub-level(s) out of the low plot region in {}",
                    moved, level.dimension().location());
        }
        return moved;
    }

    private static int plotIndex(ServerSubLevelContainer container, ServerLevelPlot plot) {
        int localX = plot.plotPos.x - container.getOrigin().x;
        int localZ = plot.plotPos.z - container.getOrigin().y;
        int side = 1 << container.getLogSideLength();
        if (localX < 0 || localZ < 0 || localX >= side || localZ >= side) {
            return -1;
        }
        return container.getIndex(localX, localZ);
    }

    /** Copies a loaded sub-level into a fresh plot of the same container, keeping its world position. */
    private static boolean relocate(ServerSubLevelContainer container, ServerSubLevel subLevel) {
        ServerLevelPlot sourcePlot = subLevel.getPlot();
        Pose3d pose = new Pose3d(subLevel.logicalPose());
        UUID oldUuid = subLevel.getUniqueId();
        String name = subLevel.getName();
        Vector3d linearVelocity = new Vector3d();
        Vector3d angularVelocity = new Vector3d();

        CompoundTag plotTag;
        ChunkPos sourceOrigin;
        try {
            plotTag = sourcePlot.save();
            PhysicsPipeline pipeline = container.physicsSystem().getPipeline();
            pipeline.getLinearVelocity(subLevel, linearVelocity);
            pipeline.getAngularVelocity(subLevel, angularVelocity);
            sourceOrigin = sourcePlot.toGlobal(new ChunkPos(0, 0));
        } catch (Throwable throwable) {
            AstroDock.LOGGER.error("[AstroDock] failed to serialize sub-level {} while relocating", oldUuid, throwable);
            return false;
        }

        int[] target = findFreePlot(container);
        if (target == null) {
            return false;
        }

        UUID newUuid = UUID.randomUUID();
        ServerSubLevel copy;
        try {
            SubLevel allocated = container.allocateSubLevel(newUuid, target[0], target[1], pose);
            if (!(allocated instanceof ServerSubLevel serverSubLevel)) {
                return false;
            }
            copy = serverSubLevel;
        } catch (Throwable throwable) {
            AstroDock.LOGGER.error("[AstroDock] failed to allocate a plot for {}", oldUuid, throwable);
            return false;
        }

        ServerLevelPlot targetPlot = copy.getPlot();
        try {
            rebasePlotTag(plotTag, sourceOrigin, targetPlot, oldUuid, newUuid);
            targetPlot.load(plotTag);
        } catch (Throwable throwable) {
            container.removeSubLevel(copy, SubLevelRemovalReason.REMOVED);
            AstroDock.LOGGER.error("[AstroDock] failed to load relocated sub-level {}", oldUuid, throwable);
            return false;
        }

        PhysicsPipeline pipeline = container.physicsSystem().getPipeline();
        copy.logicalPose().set(pose);
        fixRotationPoint(copy);
        pipeline.teleport(copy, pose.position(), pose.orientation());
        copy.updateLastPose();
        pipeline.addLinearAndAngularVelocity(copy, linearVelocity, angularVelocity);
        if (name != null) {
            copy.setName(name);
        }
        copy.updateBoundingBox();
        copy.forceUpdateGlobalBounds();

        container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);

        AstroDock.LOGGER.info("[AstroDock] relocated sub-level {} as {} to plot ({}, {})",
                oldUuid, newUuid, target[0], target[1]);
        return true;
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
        ServerSubLevel copy;
        try {
            SubLevel allocated = container.allocateSubLevel(newUuid, plot[0], plot[1], pending.pose);
            if (!(allocated instanceof ServerSubLevel serverSubLevel)) {
                return false;
            }
            copy = serverSubLevel;
        } catch (Throwable throwable) {
            AstroDock.LOGGER.error("[AstroDock] failed to allocate plot ({}, {}) in {}",
                    plot[0], plot[1], pending.target.dimension().location(), throwable);
            return false;
        }

        ServerLevelPlot targetPlot = copy.getPlot();
        try {
            rebasePlotTag(pending.plotTag, pending.sourceOrigin, targetPlot, pending.oldUuid, newUuid);
            targetPlot.load(pending.plotTag);
        } catch (Throwable throwable) {
            container.removeSubLevel(copy, SubLevelRemovalReason.REMOVED);
            AstroDock.LOGGER.error("[AstroDock] failed to load transferred sub-level {} in {}",
                    pending.oldUuid, pending.target.dimension().location(), throwable);
            return false;
        }

        PhysicsPipeline pipeline = container.physicsSystem().getPipeline();
        copy.logicalPose().set(pending.pose);
        fixRotationPoint(copy);
        pipeline.teleport(copy, pending.pose.position(), pending.pose.orientation());
        copy.updateLastPose();
        pipeline.addLinearAndAngularVelocity(copy, pending.linearVelocity, pending.angularVelocity);
        if (pending.name != null) {
            copy.setName(pending.name);
        }
        copy.updateBoundingBox();
        copy.forceUpdateGlobalBounds();

        // Re-pin the crew: they spent a few ticks in the destination level while the ship was still
        // being restored, so put them back on the exact spot relative to the hull.
        for (Rider rider : pending.riders) {
            Entity entity = pending.target.getEntity(rider.id());
            if (entity != null) {
                place(entity, pending.target, rider.position());
            }
        }

        nudgeTracking(pending.target, pending.pose.position());
        announceTransfer(pending);

        AstroDock.LOGGER.info("[AstroDock] spawned sub-level {} as {} in {} at {} plot ({}, {}) ({} riders re-placed)",
                pending.oldUuid, newUuid, pending.target.dimension().location(), pending.pose.position(),
                plot[0], plot[1], pending.riders.size());
        return true;
    }

    /**
     * Points the sub-level's rotationPoint at its (destination) plot center.
     *
     * <p>A pose copied from the source sub-level carries the SOURCE plot's rotationPoint, but Sable
     * transforms blocks for rendering and entity collision as
     * {@code position + R * (block - rotationPoint)}. With a stale rotationPoint the transferred
     * ship is displaced by the inter-plot offset (~260k blocks between plot (0, 0) and the top of
     * the grid), so it is neither visible nor solid at its logical position even though every
     * server-side step succeeded. Mirrors {@code SubLevelAssemblyHelper}, which anchors the
     * rotationPoint at the plot center block.</p>
     */
    private static void fixRotationPoint(ServerSubLevel subLevel) {
        ServerLevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return;
        }
        BlockPos center = plot.getCenterBlock();
        subLevel.logicalPose().rotationPoint().set(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5);
    }

    /**
     * TEMPORARY debug aid: announces where a transferred sub-level ended up so dimension crossings
     * can be verified in-game. The destination part is clickable and teleports the clicker there
     * (via {@code /astrodock goto}); every recipient also sees how far the sub-level now is from
     * them and from where it started. Remove once dimension transfers are reliable.
     */
    private static void announceTransfer(PendingTransfer pending) {
        var server = pending.target.getServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }

        Vector3d from = pending.sourcePosition;
        Vector3d to = pending.pose.position();
        double jumpDistance = distance(from.x, from.y, from.z, to.x, to.y, to.z);
        double speed = distance(0.0, 0.0, 0.0,
                pending.linearVelocity.x, pending.linearVelocity.y, pending.linearVelocity.z);

        String teleportCommand = String.format(Locale.ROOT, "/astrodock goto %s %.1f %.1f %.1f",
                pending.target.dimension().location(), to.x, to.y, to.z);
        Component destination = Component.literal(
                        pending.target.dimension().location() + " (" + formatVec(to) + ") [クリックでTP]")
                .withStyle(style -> style
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, teleportCommand))
                        .withUnderlined(true)
                        .withColor(ChatFormatting.AQUA));

        Component head = Component.literal("[AstroDock] サブレベル移動: "
                        + pending.sourceDimension.location() + " (" + formatVec(from) + ") -> ")
                .append(destination)
                .append(Component.literal(" | 元位置から約" + formatDistance(jumpDistance)
                        + "ブロック | 速度 約" + formatDistance(speed) + "ブロック/秒 | "));

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            double distance = distance(player.getX(), player.getY(), player.getZ(), to.x, to.y, to.z);
            player.sendSystemMessage(head.copy()
                    .append(Component.literal("あなたから約" + formatDistance(distance) + "ブロック")));
        }
    }

    private static double distance(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static String formatVec(Vector3d vector) {
        return String.format(Locale.ROOT, "%.1f, %.1f, %.1f", vector.x, vector.y, vector.z);
    }

    private static String formatDistance(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /**
     * Forces nearby players to refresh their chunk view so the freshly spawned sub-level is picked
     * up by Sable's tracking even if the first spawn packet raced the dimension change.
     */
    private static void nudgeTracking(ServerLevel level, Vector3d position) {
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - position.x;
            double dy = player.getY() - position.y;
            double dz = player.getZ() - position.z;
            if (dx * dx + dy * dy + dz * dz > TRACKING_NUDGE_RADIUS * TRACKING_NUDGE_RADIUS) {
                continue;
            }
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        }
    }

    /**
     * Finds a free plot in {@code container}, searching from the top of the grid.
     *
     * <p>Sable's own allocator starts at the bottom and a parked (unloaded) ship is not part of
     * {@link ServerSubLevelContainer#getOccupancy()} until it loads again, so the top of the grid is
     * both free and far away from the plots Sable hands out.</p>
     *
     * @return {@code {localPlotX, localPlotZ}} or {@code null} when the destination grid is full
     */
    private static int[] findFreePlot(ServerSubLevelContainer container) {
        int side = 1 << container.getLogSideLength();
        for (int x = side - 1; x >= 0; x--) {
            for (int z = side - 1; z >= 0; z--) {
                if (!container.getOccupancy().get(container.getIndex(x, z))) {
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
     * Teleports every entity that was riding the sub-level to the destination, preserving its pose
     * relative to the ship.
     *
     * @return the riders and the exact destination position each of them should end up at
     */
    private static List<Rider> carryEntities(
            ServerLevel source,
            ServerLevel target,
            BoundingBox3dc bounds,
            double dy) {
        List<Rider> riders = new ArrayList<>();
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
        private final ResourceKey<Level> sourceDimension;
        private final Vector3d sourcePosition;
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
                int delay,
                ResourceKey<Level> sourceDimension,
                Vector3d sourcePosition) {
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
            this.sourceDimension = sourceDimension;
            this.sourcePosition = sourcePosition;
        }
    }
}
