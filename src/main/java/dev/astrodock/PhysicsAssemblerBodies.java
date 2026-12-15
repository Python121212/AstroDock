package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelTicketInfo;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.heat.SubLevelHeatMapManager;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keeps assembler-created bodies physical, including fragments created by Sable. */
public final class PhysicsAssemblerBodies {
    private static final String MANAGED = "astrodock_managed";
    private static final Map<ServerSubLevelContainer, WeakReference<Observer>> OBSERVED = new WeakHashMap<>();
    private static boolean registered;

    private PhysicsAssemblerBodies() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        SubLevelHeatMapManager.addSplitListener(PhysicsAssemblerBodies::beforeSplit);
        SableEventPlatform.INSTANCE.onSubLevelContainerReady((level, container) -> {
            if (container instanceof ServerSubLevelContainer serverContainer) {
                observe(serverContainer);
            }
        });
        SableEventPlatform.INSTANCE.onPhysicsTick(PhysicsAssemblerBodies::physicsTick);
    }

    private static Observer observe(final ServerSubLevelContainer container) {
        Observer observer = observer(container);
        if (observer == null) {
            observer = new Observer(container);
            OBSERVED.put(container, new WeakReference<>(observer));
            container.addObserver(observer);
        }
        return observer;
    }

    private static Observer observer(final ServerSubLevelContainer container) {
        final WeakReference<Observer> reference = OBSERVED.get(container);
        return reference == null ? null : reference.get();
    }

    public static void markManaged(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        if (subLevel == null || subLevel.isRemoved()) {
            return;
        }
        final Observer observer = observe(container);
        container.addForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
        CompoundTag data = subLevel.getUserDataTag();
        if (data == null) {
            data = new CompoundTag();
        }
        if (!data.getBoolean(MANAGED)) {
            data.putBoolean(MANAGED, true);
            subLevel.setUserDataTag(data);
        }
        observer.sync(subLevel);
    }

    public static void release(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        if (subLevel == null) {
            return;
        }
        container.removeForceLoadTicket(subLevel, AstroDock.ASSEMBLER_TICKET, Unit.INSTANCE);
        final CompoundTag data = subLevel.getUserDataTag();
        if (data != null && data.getBoolean(MANAGED)) {
            data.remove(MANAGED);
            subLevel.setUserDataTag(data);
        }
        final Observer observer = observer(container);
        if (observer != null) {
            observer.forget(subLevel);
        }
    }

    public static boolean isManaged(final ServerSubLevelContainer container, final ServerSubLevel subLevel) {
        if (subLevel == null || subLevel.isRemoved()) {
            return false;
        }
        final CompoundTag data = subLevel.getUserDataTag();
        if (data != null && data.getBoolean(MANAGED)) {
            return true;
        }
        final SubLevelTicketInfo info = container.getAllTickets().get(subLevel.getUniqueId());
        if (info != null && info.tickets().stream().anyMatch(ticket -> ticket.type().name().equals(AstroDock.ASSEMBLER_TICKET.name()))) {
            return true;
        }
        final BlockPos center = subLevel.getPlot().getCenterBlock();
        return subLevel.getLevel().getBlockEntity(center) instanceof PhysicsAssemblerBlockEntity assembler
                && assembler.tracks(subLevel.getUniqueId());
    }

    private static void beforeSplit(final Level level, final BoundingBox3ic bounds, final Collection<BlockPos> blocks) {
        if (!(level instanceof ServerLevel serverLevel) || blocks.isEmpty()) {
            return;
        }
        final BlockPos anchor = blocks.iterator().next();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(serverLevel);
        if (container == null) {
            return;
        }
        final Observer observer = observe(container);
        observer.splits.clear();
        observer.glueSplits.clear();
        observer.glueSplit = null;
        observer.glueAnchor = null;
        if (!(Sable.HELPER.getContaining(serverLevel, anchor) instanceof ServerSubLevel parent)) {
            return;
        }
        final Vec3 position = parent.logicalPose().transformPosition(Vec3.atCenterOf(anchor));
        final SuperGlueData glue = SuperGlueData.getOrLoad(serverLevel);
        final SuperGlueData.Transfer transfer = glue.prepare(parent.getUniqueId(), blocks,
                pos -> PhysicsAssemblerBlockEntity.isGlueable(serverLevel, pos, serverLevel.getBlockState(pos)));
        if (!transfer.isEmpty()) {
            observer.glueSplit = transfer;
            observer.glueAnchor = anchor.immutable();
            observer.glueSplits.expect(position.x, position.y, position.z);
        }
        if (isManaged(container, parent)) {
            observer.buoyancy.invalidate(parent);
            observer.water.invalidate(parent);
            observer.splits.expect(position.x, position.y, position.z);
        }
    }

    private static void physicsTick(final SubLevelPhysicsSystem physics, final double timeStep) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(physics.getLevel());
        if (container == null) {
            return;
        }
        final Observer observer = observe(container);
        for (final ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (isManaged(container, subLevel)) {
                observer.buoyancy.apply(physics, subLevel, observer.water.hull(subLevel), timeStep);
            }
        }
    }

    private static final class Observer implements SubLevelObserver {
        private final ServerSubLevelContainer container;
        private final PhysicsAssemblerBuoyancy buoyancy;
        private final IronFloatTestWater.Tracker water;
        private final PhysicsAssemblerSplitTracker splits = new PhysicsAssemblerSplitTracker();
        private final PhysicsAssemblerSplitTracker glueSplits = new PhysicsAssemblerSplitTracker();
        private SuperGlueData.Transfer glueSplit;
        private BlockPos glueAnchor;
        private final Map<UUID, Set<UUID>> notified = new HashMap<>();

        private Observer(final ServerSubLevelContainer container) {
            this.container = container;
            this.buoyancy = new PhysicsAssemblerBuoyancy(container.getLevel());
            this.water = new IronFloatTestWater.Tracker(container.getLevel());
        }

        @Override
        public void onSubLevelAdded(final SubLevel subLevel) {
            if (!(subLevel instanceof ServerSubLevel child)) {
                return;
            }
            final var position = child.logicalPose().position();
            if (this.glueSplit != null && this.glueSplits.matches(position.x(), position.y(), position.z())) {
                final SuperGlueData.Transfer transfer = this.glueSplit;
                final BlockPos anchor = this.glueAnchor;
                this.glueSplit = null;
                this.glueAnchor = null;
                final ServerLevel level = this.container.getLevel();
                final BlockPos center = child.getPlot().getCenterBlock();
                if (SuperGlueData.getOrLoad(level).commit(transfer, child.getUniqueId(),
                        pos -> SuperGlueData.translate(pos, anchor, center))) {
                    SuperGlueItem.syncNearby(level);
                }
            }
            if (this.splits.matches(position.x(), position.y(), position.z())) {
                markManaged(this.container, child);
            }
        }

        @Override
        public void onSubLevelRemoved(final SubLevel subLevel, final SubLevelRemovalReason reason) {
            if (subLevel instanceof ServerSubLevel serverSubLevel) {
                this.forget(serverSubLevel);
                if (reason == SubLevelRemovalReason.REMOVED) {
                    final ServerLevel level = this.container.getLevel();
                    if (SuperGlueData.getOrLoad(level).removeOwner(serverSubLevel.getUniqueId())) {
                        SuperGlueItem.syncNearby(level);
                    }
                }
            }
        }

        @Override
        public void tick(final SubLevelContainer subLevels) {
            // Sable normally ticks heatmaps itself. Honor AstroDock's splitting even when its global option is off.
            final boolean tickHeatmaps = !SableConfig.SUB_LEVEL_SPLITTING.getAsBoolean();
            for (final ServerSubLevel subLevel : new ArrayList<>(this.container.getAllSubLevels())) {
                if (isManaged(this.container, subLevel)) {
                    markManaged(this.container, subLevel);
                    this.water.tick(subLevel);
                    if (tickHeatmaps && !subLevel.isRemoved()) {
                        subLevel.getHeatMapManager().tick();
                    }
                }
            }
            this.splits.clear();
            this.glueSplits.clear();
            this.glueSplit = null;
            this.glueAnchor = null;
        }

        private void sync(final ServerSubLevel subLevel) {
            final Set<UUID> known = this.notified.computeIfAbsent(subLevel.getUniqueId(), ignored -> new HashSet<>());
            known.retainAll(subLevel.getTrackingPlayers());
            for (final UUID playerId : subLevel.getTrackingPlayers()) {
                if (!known.contains(playerId)) {
                    if (this.container.getLevel().getPlayerByUUID(playerId) instanceof ServerPlayer player) {
                        PacketDistributor.sendToPlayer(player, new AssemblerBodiesPayload(subLevel.getUniqueId(), true));
                        known.add(playerId);
                    }
                }
            }
        }

        private void forget(final ServerSubLevel subLevel) {
            this.buoyancy.forget(subLevel);
            this.water.forget(subLevel);
            final Set<UUID> known = this.notified.remove(subLevel.getUniqueId());
            if (known == null) {
                return;
            }
            known.addAll(subLevel.getTrackingPlayers());
            for (final UUID playerId : known) {
                if (this.container.getLevel().getPlayerByUUID(playerId) instanceof ServerPlayer player) {
                    PacketDistributor.sendToPlayer(player, new AssemblerBodiesPayload(subLevel.getUniqueId(), false));
                }
            }
        }
    }
}
