package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.FreeConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Tracks held handles across player ticks and Sable physics substeps. */
public final class IronHandleInteraction {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private IronHandleInteraction() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(IronHandleInteraction::playerTick);
        NeoForge.EVENT_BUS.addListener(IronHandleInteraction::logout);
        NeoForge.EVENT_BUS.addListener(IronHandleInteraction::login);
        NeoForge.EVENT_BUS.addListener(IronHandleInteraction::dimensionChanged);
        NeoForge.EVENT_BUS.addListener(IronHandleInteraction::incomingDamage);
        SableEventPlatform.INSTANCE.onPhysicsTick(IronHandleInteraction::physicsTick);
    }

    /** Getting hurt while hanging on or carrying through a handle lets go, so gunshots knock players off. */
    private static void incomingDamage(final LivingIncomingDamageEvent event) {
        if (event.getAmount() > 0.0F && event.getEntity() instanceof ServerPlayer player) {
            release(player.getUUID());
        }
    }

    public static boolean isHeld(final Level level, final BlockPos pos) {
        for (final Session session : SESSIONS.values()) {
            if (session.level == level && session.pos.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    public static void releaseAt(final Level level, final BlockPos pos) {
        final Iterator<Session> sessions = SESSIONS.values().iterator();
        while (sessions.hasNext()) {
            final Session session = sessions.next();
            if (session.level == level && session.pos.equals(pos)) {
                sessions.remove();
                session.releaseJoint();
                sync(session.level, session.player, false);
                notifyComparator(session);
            }
        }
    }

    static void update(final ServerPlayer player, final IronHandlePayload payload) {
        if (payload.release()) {
            final Session session = SESSIONS.get(player.getUUID());
            if (session != null && session.pos.equals(payload.pos())) {
                release(player.getUUID());
            }
            return;
        }
        if (!IronHandleBlock.canInteract(player) || !Double.isFinite(payload.distance())) {
            release(player.getUUID());
            return;
        }
        final ServerLevel level = player.serverLevel();
        final BlockPos pos = payload.pos().immutable();
        if (!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof IronHandleBlock)) {
            return;
        }
        final BlockState state = level.getBlockState(pos);
        final Vec3 world = IronHandleBlock.worldGrabCenter(level, pos, state);
        final BlockPos worldPos = BlockPos.containing(world);
        if (!level.getWorldBorder().isWithinBounds(worldPos) || !level.mayInteract(player, worldPos)) {
            return;
        }
        final double reach = player.blockInteractionRange();
        final double distanceSquared = IronHandleBlock.worldEye(player).distanceToSqr(world);
        final Session existing = SESSIONS.get(player.getUUID());
        if (existing != null && existing.level == level && existing.pos.equals(pos)) {
            if (!IronHandlePhysics.withinReach(distanceSquared, reach, IronHandlePhysics.HOLD_SLOP)) {
                release(player.getUUID());
                return;
            }
            existing.distance = IronHandlePhysics.clampRange(payload.distance(), reach);
            existing.lastSeen = level.getGameTime();
            return;
        }
        if (!IronHandlePhysics.withinReach(distanceSquared, reach, IronHandlePhysics.INITIAL_SLOP)) {
            return;
        }
        release(player.getUUID());
        final ServerSubLevel body = Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel serverBody
                && !serverBody.isRemoved() ? serverBody : null;
        final Session session = new Session(level, player.getUUID(), pos, body == null ? null : body.getUniqueId(),
                payload.moving(), IronHandlePhysics.clampRange(payload.distance(), reach), level.getGameTime());
        SESSIONS.put(player.getUUID(), session);
        sync(level, player.getUUID(), true);
        notifyComparator(session);
    }

    private static void playerTick(final PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        final Session session = SESSIONS.get(player.getUUID());
        if (session == null) {
            return;
        }
        if (session.level != player.serverLevel() || !valid(player, session)) {
            release(player.getUUID());
            return;
        }
        if (IronHandlePhysics.movesBody(session.moving, player.getAbilities().flying)) {
            return;
        }
        final BlockState state = session.level.getBlockState(session.pos);
        final Vec3 handle = IronHandleBlock.worldGrabCenter(session.level, session.pos, state);
        final Vec3 look = player.getLookAngle();
        final double offset = IronHandlePhysics.playerOffset(session.distance, look.y);
        final Vec3 target = handle.subtract(look.scale(offset));
        Vec3 difference = target.subtract(IronHandleBlock.worldEye(player));
        final double length = difference.length();
        if (length > 2.0) {
            difference = difference.scale(2.0 / length);
        }
        player.setDeltaMovement(player.getDeltaMovement().scale(0.25).add(difference.scale(0.3)));
        player.resetFallDistance();
        if (length > 0.025) {
            player.hurtMarked = true;
        }
    }

    private static void physicsTick(final SubLevelPhysicsSystem physics, final double timeStep) {
        final ServerLevel level = physics.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        for (final Session session : SESSIONS.values()) {
            if (session.level != level) {
                continue;
            }
            session.releaseJoint();
            if (!(level.getPlayerByUUID(session.player) instanceof ServerPlayer player) || !valid(player, session)) {
                continue;
            }
            if (!IronHandlePhysics.movesBody(session.moving, player.getAbilities().flying)
                    || !(Sable.HELPER.getContaining(level, session.pos) instanceof ServerSubLevel body)
                    || body.isRemoved() || session.body != null && !session.body.equals(body.getUniqueId())
                    || !IronHandlePhysics.canCarry(player.onGround(), player.isInWater(), player.getAbilities().flying,
                            player.onClimbable(), Sable.HELPER.getTrackingSubLevel(player) == body)) {
                continue;
            }
            if (session.body == null) {
                session.body = body.getUniqueId();
            }
            final BlockState state = level.getBlockState(session.pos);
            final Vec3 center = IronHandleBlock.grabCenter(session.pos, state);
            final Vec3 eye = IronHandleBlock.worldEye(player);
            final Vec3 goal = eye.add(player.getLookAngle().scale(IronHandlePhysics.carryDistance(session.distance)));
            if (!IronHandlePhysics.withinReach(IronHandleBlock.worldGrabCenter(level, session.pos, state).distanceToSqr(goal),
                    player.blockInteractionRange(), IronHandlePhysics.CARRY_SLOP)) {
                continue;
            }
            final Vector3d anchor = JOMLConversion.toJOML(goal);
            if (container.inBounds(anchor)) {
                continue;
            }
            session.joint = physics.getPipeline().addConstraint(null, body,
                    new FreeConstraintConfiguration(anchor, JOMLConversion.toJOML(center), new Quaterniond()));
            if (session.joint == null) {
                continue;
            }
            for (final ConstraintJointAxis axis : ConstraintJointAxis.LINEAR) {
                session.joint.setMotor(axis, 0.0, IronHandlePhysics.STIFFNESS, IronHandlePhysics.DAMPING, true,
                        IronHandlePhysics.MAX_FORCE);
            }
            for (final ConstraintJointAxis axis : ConstraintJointAxis.ANGULAR) {
                session.joint.setMotor(axis, 0.0, 0.0, IronHandlePhysics.ANGULAR_DAMPING, true,
                        IronHandlePhysics.MAX_FORCE);
            }
        }
    }

    private static boolean valid(final ServerPlayer player, final Session session) {
        if (!IronHandleBlock.canInteract(player) || player.serverLevel() != session.level
                || IronHandlePhysics.timedOut(session.level.getGameTime(), session.lastSeen)
                || !session.level.isLoaded(session.pos)) {
            return false;
        }
        final BlockState state = session.level.getBlockState(session.pos);
        if (!(state.getBlock() instanceof IronHandleBlock)) {
            return false;
        }
        final Vec3 world = IronHandleBlock.worldGrabCenter(session.level, session.pos, state);
        final BlockPos worldPos = BlockPos.containing(world);
        return session.level.getWorldBorder().isWithinBounds(worldPos) && session.level.mayInteract(player, worldPos)
                && IronHandlePhysics.withinReach(IronHandleBlock.worldEye(player).distanceToSqr(world),
                        player.blockInteractionRange(), IronHandlePhysics.HOLD_SLOP);
    }

    private static void release(final UUID player) {
        final Session session = SESSIONS.remove(player);
        if (session == null) {
            return;
        }
        session.releaseJoint();
        sync(session.level, player, false);
        notifyComparator(session);
    }

    private static void notifyComparator(final Session session) {
        if (session.level.isLoaded(session.pos) && session.level.getBlockState(session.pos).getBlock() instanceof IronHandleBlock) {
            session.level.updateNeighbourForOutputSignal(session.pos, session.level.getBlockState(session.pos).getBlock());
        }
    }

    private static void sync(final ServerLevel level, final UUID player, final boolean holding) {
        final IronHandleStatePayload payload = new IronHandleStatePayload(player, holding);
        for (final ServerPlayer recipient : level.players()) {
            PacketDistributor.sendToPlayer(recipient, payload);
        }
    }

    private static void login(final PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        for (final Session session : SESSIONS.values()) {
            if (session.level == player.serverLevel()) {
                PacketDistributor.sendToPlayer(player, new IronHandleStatePayload(session.player, true));
            }
        }
    }

    private static void logout(final PlayerEvent.PlayerLoggedOutEvent event) {
        release(event.getEntity().getUUID());
    }

    private static void dimensionChanged(final PlayerEvent.PlayerChangedDimensionEvent event) {
        release(event.getEntity().getUUID());
    }

    private static final class Session {
        private final ServerLevel level;
        private final UUID player;
        private final BlockPos pos;
        private UUID body;
        private final boolean moving;
        private double distance;
        private long lastSeen;
        private PhysicsConstraintHandle joint;

        private Session(final ServerLevel level, final UUID player, final BlockPos pos, final UUID body,
                        final boolean moving, final double distance, final long lastSeen) {
            this.level = level;
            this.player = player;
            this.pos = pos;
            this.body = body;
            this.moving = moving;
            this.distance = distance;
            this.lastSeen = lastSeen;
        }

        private void releaseJoint() {
            if (this.joint != null) {
                if (this.joint.isValid()) {
                    this.joint.remove();
                }
                this.joint = null;
            }
        }
    }
}
