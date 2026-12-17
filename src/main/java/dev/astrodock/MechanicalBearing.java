package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintConfiguration;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * Redstone-driven rotation: the block against the bearing's face (plus its super-glue region) is
 * assembled into a Sable body and spun around the face normal while the bearing is powered. The
 * bearing itself may live inside another physical body; its axis then follows that carrier.
 */
final class MechanicalBearing {
    private static final Map<ServerLevel, Map<BlockPos, Spin>> ACTIVE = new WeakHashMap<>();
    /**
     * Every bearing that currently exists, whether or not it is spinning. Plot-storage chunks are
     * loaded but not ticking, so block entity tickers never fire there; idle bearings are instead
     * polled from the physics tick until a payload appears.
     */
    private static final Map<ServerLevel, Set<BlockPos>> TRACKED = new WeakHashMap<>();
    /** Failed starts back off so a permanently invalid face does not re-gather glue every tick. */
    private static final long START_COOLDOWN = 20L;

    private MechanicalBearing() {
    }

    static void register() {
        SableEventPlatform.INSTANCE.onPhysicsTick(MechanicalBearing::physicsTick);
    }

    /** Assembly must not run inside Sable's block moves or block-update callbacks, so starts defer a tick. */
    static void requestStart(final ServerLevel level, final BlockPos pos) {
        final BlockPos target = pos.immutable();
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> start(level, target)));
    }

    static void onLoad(final ServerLevel level, final BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof MechanicalBearingBlockEntity bearing)) {
            return;
        }
        track(level, pos);
        // A bearing inside a physical body keeps its saved power; a placed or reloaded one follows redstone.
        if (Sable.HELPER.getContaining(level, pos) == null) {
            bearing.setPowered(level.hasNeighborSignal(pos));
        }
        if (bearing.isPowered()) {
            requestStart(level, pos);
        }
    }

    private static void track(final ServerLevel level, final BlockPos pos) {
        TRACKED.computeIfAbsent(level, ignored -> new LinkedHashSet<>()).add(pos.immutable());
    }

    static void untrack(final ServerLevel level, final BlockPos pos) {
        final Set<BlockPos> tracked = TRACKED.get(level);
        if (tracked != null) {
            tracked.remove(pos);
            if (tracked.isEmpty()) {
                TRACKED.remove(level);
            }
        }
    }

    static void unpower(final ServerLevel level, final BlockPos pos) {
        final Map<BlockPos, Spin> spins = ACTIVE.get(level);
        final Spin spin = spins == null ? null : spins.get(pos);
        if (spin != null) {
            spin.powered = false;
            spin.settled = false;
        }
    }

    static void stop(final ServerLevel level, final BlockPos pos) {
        final Map<BlockPos, Spin> spins = ACTIVE.get(level);
        if (spins == null) {
            return;
        }
        final Spin spin = spins.get(pos);
        if (spin != null) {
            release(level, spins, pos, spin);
        }
    }

    /** Re-homes a spinning bearing when Sable moves it between the world and a plot. */
    static void retarget(final ServerLevel originLevel, final BlockPos oldPos,
                         final ServerLevel resultingLevel, final BlockPos newPos) {
        untrack(originLevel, oldPos);
        stop(originLevel, oldPos);
        if (resultingLevel.getBlockEntity(newPos) instanceof MechanicalBearingBlockEntity bearing) {
            track(resultingLevel, newPos);
            if (bearing.isPowered()) {
                requestStart(resultingLevel, newPos);
            }
        }
    }

    private static void start(final ServerLevel level, final BlockPos pos) {
        if (!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof MechanicalBearingBlock)) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof MechanicalBearingBlockEntity bearing) {
            if (level.getGameTime() - bearing.lastStartAttempt < START_COOLDOWN) {
                return;
            }
            bearing.lastStartAttempt = level.getGameTime();
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        final Direction facing = level.getBlockState(pos).getValue(MechanicalBearingBlock.FACING);
        Map<BlockPos, Spin> spins = ACTIVE.get(level);
        Spin spin = spins == null ? null : spins.get(pos);
        ServerSubLevel payload = resolvePayload(level, container, spin, pos, facing);
        if (payload == null) {
            payload = assemblePayload(level, container, pos, facing);
        }
        final ServerSubLevel carrier = Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel containing
                && !containing.isRemoved() ? containing : null;
        if (payload == null || payload == carrier) {
            if (spin != null) {
                release(level, spins, pos, spin);
            }
            return;
        }
        if (spin == null) {
            spin = new Spin();
            spins = ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>());
            spins.put(pos, spin);
        }
        spin.powered = true;
        if (!payload.getUniqueId().equals(spin.payloadId)) {
            capture(level, pos, facing, spin, payload);
        }
    }

    private static void release(final ServerLevel level, final Map<BlockPos, Spin> spins,
                                final BlockPos pos, final Spin spin) {
        releaseJoint(spin);
        spins.remove(pos);
        if (spins.isEmpty()) {
            ACTIVE.remove(level);
        }
    }

    private static void releaseJoint(final Spin spin) {
        if (spin.joint != null) {
            if (spin.joint.isValid()) {
                spin.joint.remove();
            }
            spin.joint = null;
        }
    }

    private static void physicsTick(final SubLevelPhysicsSystem physics, final double timeStep) {
        final ServerLevel level = physics.getLevel();
        pollIdle(level);
        final Map<BlockPos, Spin> spins = ACTIVE.get(level);
        if (spins == null || spins.isEmpty()) {
            return;
        }
        for (final BlockPos pos : List.copyOf(spins.keySet())) {
            final Spin spin = spins.get(pos);
            if (spin != null) {
                tickOne(level, physics, pos, spin, timeStep);
            }
        }
    }

    /**
     * Retries the start of every bearing that exists but has no spin yet. Runs on the physics tick
     * because plot-storage chunks never tick their block entities, so a ticker-based poll would
     * never fire for a physicalized bearing.
     */
    private static void pollIdle(final ServerLevel level) {
        final Set<BlockPos> tracked = TRACKED.get(level);
        if (tracked == null || tracked.isEmpty()) {
            return;
        }
        for (final BlockPos pos : List.copyOf(tracked)) {
            if (!level.isLoaded(pos)) {
                // Re-tracked by onLoad when the chunk loads again.
                tracked.remove(pos);
                continue;
            }
            if (isSpinning(level, pos)) {
                continue;
            }
            if (level.getBlockEntity(pos) instanceof MechanicalBearingBlockEntity bearing) {
                poll(level, pos, bearing);
            } else {
                // The bearing disappeared without an onRemove callback.
                tracked.remove(pos);
            }
        }
    }

    private static void tickOne(final ServerLevel level, final SubLevelPhysicsSystem physics,
                                final BlockPos pos, final Spin spin, final double timeStep) {
        if (!level.isLoaded(pos)) {
            return;
        }
        final BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof MechanicalBearingBlock)) {
            stop(level, pos);
            return;
        }
        final Direction facing = state.getValue(MechanicalBearingBlock.FACING);
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            stop(level, pos);
            return;
        }
        final ServerSubLevel carrier = Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel containing
                && !containing.isRemoved() ? containing : null;
        final ServerSubLevel payload = resolvePayload(level, container, spin, pos, facing);
        if (payload == null || payload == carrier || payload.isRemoved()) {
            stop(level, pos);
            return;
        }
        if (!payload.getUniqueId().equals(spin.payloadId)) {
            capture(level, pos, facing, spin, payload);
        }
        final Vec3 anchor = faceWorld(level, pos, facing);
        final Vector3d axis = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        if (carrier != null) {
            carrier.logicalPose().orientation().transform(axis);
            axis.normalize();
        }
        final double actual = MechanicalBearingPhysics.unwrap(spin.lastAngle,
                phase(new Quaterniond(payload.logicalPose().orientation()), axis));
        spin.lastAngle = actual;
        if (spin.powered) {
            spin.settled = false;
        } else if (!spin.settled) {
            spin.desired = MechanicalBearingPhysics.settleTarget(actual);
            spin.settled = MechanicalBearingPhysics.settled(actual, spin.desired);
        }
        // A punch injects a linear impulse into the payload, and the soft revolute joint only
        // springs that back slowly - the load visibly slides off the face. Hold it directly:
        // keep the material point captured at start exactly on the hinge anchor (teleport moves
        // the body without touching velocities, so the spin survives) and cancel any linear
        // push; the orbit of the body origin is position-driven, so no linear velocity is needed.
        if (spin.localContact != null) {
            final Quaterniond orientation = new Quaterniond(payload.logicalPose().orientation());
            final Vector3d contact = new Vector3d(spin.localContact);
            orientation.transform(contact);
            final Vector3d held = JOMLConversion.toJOML(anchor).sub(contact);
            physics.getPipeline().teleport(payload, held, orientation);
            physics.getPipeline().addLinearAndAngularVelocity(payload,
                    physics.getPipeline().getLinearVelocity(payload, new Vector3d()).negate(), new Vector3d());
        }
        // Recreated every physics tick so a moving carrier keeps the hinge on the current face point.
        releaseJoint(spin);
        final Vector3d localAnchor = JOMLConversion.toJOML(payload.logicalPose().transformPositionInverse(anchor));
        try {
            spin.joint = physics.getPipeline().addConstraint(null, payload,
                    new RotaryConstraintConfiguration(JOMLConversion.toJOML(anchor), localAnchor, axis, spin.localAxis));
        } catch (final IllegalArgumentException rejected) {
            // A sable anchor-validation complaint must never take the server down: drop the spin
            // instead and let the next power edge or poll start a fresh capture.
            stop(level, pos);
            return;
        }
        if (spin.joint == null) {
            return;
        }
        if (spin.powered) {
            // Drive the spin by pinning the hinge-axis angular velocity: a position motor cannot track
            // a target that keeps growing past ±pi (its half-sine error folds and whips the payload).
            final Vector3d omega = physics.getPipeline().getAngularVelocity(payload, new Vector3d());
            final double correction = MechanicalBearingPhysics.SPIN_SPEED - omega.dot(axis);
            physics.getPipeline().addLinearAndAngularVelocity(payload, new Vector3d(),
                    new Vector3d(axis).mul(correction));
        } else {
            // The position motor only runs while settling/holding: its target always stays inside the
            // principal ±pi range, where the half-sine error is unambiguous.
            spin.joint.setMotor(ConstraintJointAxis.ANGULAR_X, MechanicalBearingPhysics.principal(spin.desired),
                    MechanicalBearingPhysics.STIFFNESS, MechanicalBearingPhysics.DAMPING, true,
                    MechanicalBearingPhysics.MAX_FORCE);
        }
    }

    private static ServerSubLevel resolvePayload(final ServerLevel level, final ServerSubLevelContainer container,
                                                 final Spin spin, final BlockPos pos, final Direction facing) {
        final Vec3 faceWorld = faceWorld(level, pos, facing);
        if (spin != null && spin.payloadId != null
                && container.getSubLevel(spin.payloadId) instanceof ServerSubLevel known
                && !known.isRemoved() && !known.getSelfMassTracker().isInvalid()) {
            return known;
        }
        final SubLevel carrier = Sable.HELPER.getContaining(level, pos);
        for (final ServerSubLevel candidate : container.getAllSubLevels()) {
            if (candidate.isRemoved() || candidate.getSelfMassTracker().isInvalid() || candidate == carrier) {
                continue;
            }
            final Vec3 local = candidate.logicalPose().transformPositionInverse(faceWorld);
            final BlockPos localPos = BlockPos.containing(local);
            // Match with the plot's own contains() - the exact predicate anchor validation
            // applies to this same inverse point - so discovery can never disagree with what
            // constraint add accepts, in either coordinate space. The isAir probe only runs
            // against registered plot storage; an unregistered chunk is accepted outright
            // rather than falling back to a distant world-gen query.
            if (candidate.getPlot().contains(JOMLConversion.toJOML(local))
                    && (!PhysicsAssemblerBlockEntity.plotReadable(candidate, localPos)
                            || !level.getBlockState(localPos).isAir())) {
                return candidate;
            }
        }
        return null;
    }

    private static Vec3 faceWorld(final ServerLevel level, final BlockPos pos, final Direction facing) {
        final Vec3 face = Vec3.atCenterOf(pos.relative(facing));
        if (Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel carrier && !carrier.isRemoved()) {
            return carrier.logicalPose().transformPosition(face);
        }
        return face;
    }

    private static void capture(final ServerLevel level, final BlockPos pos, final Direction facing,
                                final Spin spin, final ServerSubLevel payload) {
        final Vector3d axis = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        if (Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel carrier && !carrier.isRemoved()) {
            carrier.logicalPose().orientation().transform(axis);
            axis.normalize();
        }
        final Quaterniond orientation = new Quaterniond(payload.logicalPose().orientation());
        // Sync the ramp to the payload's current spin phase so a capture never snaps it.
        final double phase = phase(orientation, axis);
        spin.payloadId = payload.getUniqueId();
        spin.localAxis = orientation.invert().transform(axis);
        // Anchor on the payload-local point of the face. The raw inverse point is accepted
        // only when the plot's own contains() - the predicate anchor validation uses - agrees
        // it is in-plot; a drifted payload whose raw point falls outside is snapped to the
        // centre of the payload block under the face (inside the plot by construction), so
        // capture never pins a location constraint add would reject (the server-down crash).
        final Vec3 raw = payload.logicalPose().transformPositionInverse(faceWorld(level, pos, facing));
        final Vector3d rawJoml = JOMLConversion.toJOML(raw);
        if (payload.getPlot().contains(rawJoml)) {
            spin.localContact = rawJoml;
        } else {
            spin.localContact = JOMLConversion.toJOML(Vec3.atCenterOf(BlockPos.containing(raw)));
        }
        spin.lastAngle = phase;
        spin.desired = phase;
        spin.settled = false;
    }

    /** Spin phase of the payload around the axis, in radians, canonicalised against quaternion sign. */
    private static double phase(final Quaterniond orientation, final Vector3d axis) {
        double sinHalf = orientation.x * axis.x + orientation.y * axis.y + orientation.z * axis.z;
        double w = orientation.w;
        if (w < 0.0) {
            sinHalf = -sinHalf;
            w = -w;
        }
        return 2.0 * Math.atan2(sinHalf, w);
    }

    /**
     * Starts the spin when a payload appears while the bearing is powered. World-side changes never
     * reach a bearing that lives inside a body (its block sits in plot storage), so the block entity
     * polls instead of relying on neighborChanged.
     */
    static void poll(final ServerLevel level, final BlockPos pos, final MechanicalBearingBlockEntity bearing) {
        if (isSpinning(level, pos)) {
            return;
        }
        final boolean inBody = Sable.HELPER.getContaining(level, pos) != null;
        final boolean signal = inBody ? bearing.isPowered() : level.hasNeighborSignal(pos);
        if (!inBody && bearing.isPowered() != signal) {
            bearing.setPowered(signal);
        }
        if (!signal) {
            return;
        }
        if (level.getGameTime() - bearing.lastStartAttempt < START_COOLDOWN) {
            return;
        }
        requestStart(level, pos);
    }

    static boolean isSpinning(final ServerLevel level, final BlockPos pos) {
        final Map<BlockPos, Spin> spins = ACTIVE.get(level);
        return spins != null && spins.containsKey(pos);
    }

    private static ServerSubLevel assemblePayload(final ServerLevel level, final ServerSubLevelContainer container,
                                                  final BlockPos pos, final Direction facing) {
        // Assembly only ever starts from world blocks: the anchor is the face position in world space,
        // which for a bearing inside a body goes through the carrier pose (storage coordinates would
        // point at an unrelated storage neighbour instead of the block sitting on the rendered face).
        final BlockPos anchor = BlockPos.containing(faceWorld(level, pos, facing));
        final BlockState anchorState = level.getBlockState(anchor);
        if (anchorState.isAir() || Sable.HELPER.getContaining(level, anchor) != null
                || !PhysicsAssemblerBlockEntity.isValidTarget(level, anchor, anchorState)) {
            return null;
        }
        final UUID owner = SuperGlueData.owner(level, anchor);
        final SuperGlueData glue = SuperGlueData.getOrLoad(level);
        final SuperGlueRegions regions = glue.regions(owner);
        final SuperGlueRegions.Gather gathered = regions == null
                ? new SuperGlueRegions.Gather(List.of(SuperGlueData.point(anchor)), false)
                : regions.gather(SuperGlueData.point(anchor), point -> {
                    final BlockPos blockPos = SuperGlueData.pos(point);
                    return PhysicsAssemblerBlockEntity.isGlueable(level, blockPos, level.getBlockState(blockPos))
                            && Sable.HELPER.getContaining(level, blockPos) == null;
                }, SuperGlueRegions.MAX_ASSEMBLY_BLOCKS - 1);
        if (gathered.tooLarge()) {
            return null;
        }
        final LinkedHashSet<BlockPos> selected = new LinkedHashSet<>();
        selected.add(anchor);
        for (final SuperGlueRegions.Point point : gathered.blocks()) {
            final BlockPos blockPos = SuperGlueData.pos(point);
            if (!blockPos.equals(pos)) {
                selected.add(blockPos);
            }
        }
        final List<BlockPos> blocks = new ArrayList<>(selected);
        final BoundingBox3i assemblyBounds = PhysicsAssemblerBlockEntity.bounds(blocks);
        if (PhysicsAssemblerBlockEntity.volume(assemblyBounds) > SuperGlueRegions.MAX_ASSEMBLY_BLOCKS) {
            return null;
        }
        final List<PhysicsAssemblerBlockEntity.Snapshot> snapshots = new ArrayList<>(blocks.size());
        for (final BlockPos blockPos : blocks) {
            final PhysicsAssemblerBlockEntity.Snapshot snapshot = PhysicsAssemblerBlockEntity.snapshot(level, blockPos);
            if (snapshot == null) {
                return null;
            }
            snapshots.add(snapshot);
        }
        final SuperGlueData.Transfer transfer = glue.prepare(owner, blocks,
                blockPos -> PhysicsAssemblerBlockEntity.isGlueable(level, blockPos, level.getBlockState(blockPos)));
        final ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, anchor, blocks, assemblyBounds);
        final BlockPos center = subLevel.getPlot().getCenterBlock();
        // The centre/destination positions are plot-grid coordinates: querying the world there
        // without a registered plot chunk forces terrain generation far outside the world and
        // crashes worldgen (sable aquifer overflow). When the plot can serve the read it is
        // verified as always; when it cannot, verification is skipped best-effort instead of
        // failing (a false failure restores and discards an assembly that actually succeeded,
        // which dropped the placed block).
        boolean complete = !subLevel.isRemoved() && !subLevel.getSelfMassTracker().isInvalid()
                && (!PhysicsAssemblerBlockEntity.plotReadable(subLevel, center)
                        || level.getBlockState(center).equals(anchorState));
        if (complete && anchorState.hasBlockEntity()
                && PhysicsAssemblerBlockEntity.plotReadable(subLevel, center)) {
            complete = level.getBlockEntity(center) != null;
        }
        if (complete) {
            for (final PhysicsAssemblerBlockEntity.Snapshot snapshot : snapshots) {
                final BlockPos destination = SuperGlueData.translate(snapshot.source(), anchor, center);
                if (PhysicsAssemblerBlockEntity.plotReadable(subLevel, destination)
                        && !level.getBlockState(destination).equals(snapshot.state())) {
                    complete = false;
                    break;
                }
            }
        }
        if (!complete) {
            for (final PhysicsAssemblerBlockEntity.Snapshot snapshot : snapshots) {
                PhysicsAssemblerBlockEntity.restoreSnapshot(level, snapshot.source(), snapshot);
            }
            if (container.getSubLevel(subLevel.getUniqueId()) == subLevel) {
                PhysicsAssemblerBodies.release(container, subLevel);
                container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            }
            return null;
        }
        PhysicsAssemblerBodies.markManaged(container, subLevel);
        if (glue.commit(transfer, subLevel.getUniqueId(),
                blockPos -> SuperGlueData.translate(blockPos, anchor, center))) {
            SuperGlueItem.syncNearby(level);
        }
        level.playSound(null, anchor, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 0.6F);
        return subLevel;
    }

    private static final class Spin {
        private boolean powered = true;
        private boolean settled = false;
        private double desired;
        private double lastAngle;
        private UUID payloadId;
        private Vector3d localAxis = new Vector3d(0.0, 1.0, 0.0);
        /** Payload-frame point that must stay on the hinge anchor; captures the rigid offset so a punch cannot slide the load off the face. */
        private Vector3d localContact;
        private PhysicsConstraintHandle joint;
    }
}
