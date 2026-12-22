package com.python121212.astrodock.network;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.python121212.astrodock.AstroDock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import org.joml.Vector3d;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.index.SableAttributes;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client -> server packets for hitting a physicalized (sub-level) block.
 *
 * <p>A punch applies a physics impulse at the hit point and plays debris
 * particles plus the block's hit sound. A break request sounds the block's
 * break sound, spawns debris and removes the block from its plot (dropping
 * loot in survival). Both are validated server-side (the block must really
 * be inside a sub-level plot and within the player's reach).</p>
 */
public final class SubLevelHitPackets {
    private static final Map<java.util.UUID, Long> LAST_PUNCH_TICK = new ConcurrentHashMap<>();

    private SubLevelHitPackets() {
    }

    /** Sent when the player first taps (left-clicks) a physicalized block. */
    public record PunchPayload(BlockPos pos, Vec3 hitWorld, Vec3 direction) implements CustomPacketPayload {
        public static final Type<PunchPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "punch_sub_level_block"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PunchPayload> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBlockPos(payload.pos);
                    buf.writeDouble(payload.hitWorld.x);
                    buf.writeDouble(payload.hitWorld.y);
                    buf.writeDouble(payload.hitWorld.z);
                    buf.writeDouble(payload.direction.x);
                    buf.writeDouble(payload.direction.y);
                    buf.writeDouble(payload.direction.z);
                },
                buf -> new PunchPayload(
                        buf.readBlockPos(),
                        new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                        new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Sent when the player has held left-click long enough to break the block. */
    public record BreakPayload(BlockPos pos) implements CustomPacketPayload {
        public static final Type<BreakPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "break_sub_level_block"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BreakPayload> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeBlockPos(payload.pos),
                buf -> new BreakPayload(buf.readBlockPos()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(PunchPayload.TYPE, PunchPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handlePunch(payload, context)));
        registrar.playToServer(BreakPayload.TYPE, BreakPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleBreak(payload, context)));
    }

    /**
     * Server-side guard: vanilla block breaking must never apply to blocks
     * inside a sub-level plot. The client cancels left-clicks too, but in
     * creative the start-destroy packet still reaches the server, and
     * without this the server would instantly destroy the block on a
     * single tap. Our punch / hold-to-break packets are the only way a
     * physicalized block is hit or broken.
     */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity().isSpectator()) {
            return;
        }
        BlockPos pos = event.getPos();
        if (Sable.HELPER.getContaining(event.getLevel(), pos) == null) {
            return;
        }
        BlockState state = event.getLevel().getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(event.getLevel(), pos) < 0.0F) {
            return;
        }
        event.setCanceled(true);
    }

    private static void handlePunch(PunchPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();

        // Rate-limit punches per player.
        long now = level.getGameTime();
        Long last = LAST_PUNCH_TICK.get(player.getUUID());
        if (last != null && now - last < 5) {
            return;
        }
        LAST_PUNCH_TICK.put(player.getUUID(), now);

        SubLevel subLevel = Sable.HELPER.getContaining(level, payload.pos());
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) {
            return;
        }
        BlockState state = level.getBlockState(payload.pos());
        if (state.isAir()) {
            return;
        }

        Vec3 worldHit = payload.hitWorld();
        if (player.getEyePosition().distanceTo(worldHit) > player.blockInteractionRange() + 1.5) {
            return;
        }

        RigidBodyHandle handle = RigidBodyHandle.of(serverSubLevel);
        if (handle == null || !handle.isValid()) {
            return;
        }

        Vec3 direction = payload.direction().lengthSqr() > 1.0e-8
                ? payload.direction().normalize()
                : player.getLookAngle();
        Vec3 localDirection = serverSubLevel.logicalPose().transformNormalInverse(direction).normalize();

        double strength = 1.0;
        var attribute = player.getAttribute(SableAttributes.PUNCH_STRENGTH);
        if (attribute != null) {
            strength = attribute.getValue();
        }
        double mass = serverSubLevel.getMassTracker().getMass();
        if (!Double.isFinite(mass) || mass <= 0.0) {
            mass = 1.0;
        }
        // Match Sable's own punch tuning (its config multiplier defaults
        // to 2.1). In survival Sable's punch also fires, so only add a
        // small share there; in creative Sable suppresses its punch
        // (it expects the block to break), so apply the full impulse.
        double scale = player.isCreative() ? 1.0 : 0.25;
        double impulseMag = strength * punchCurve(mass) * 2.1 * scale;

        // Convert the world-space hit point into plot coordinates with the
        // authoritative server pose, then apply the impulse at that point.
        Vector3d localHit = serverSubLevel.logicalPose()
                .transformPositionInverse(JOMLConversion.toJOML(worldHit));
        handle.applyImpulseAtPoint(localHit, JOMLConversion.toJOML(localDirection.scale(impulseMag)));

        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, state),
                worldHit.x, worldHit.y, worldHit.z, 12, 0.15, 0.15, 0.15, 0.0);
        SoundType soundType = state.getSoundType(level, payload.pos(), player);
        level.playSound(null, worldHit.x, worldHit.y, worldHit.z,
                soundType.getHitSound(), SoundSource.BLOCKS, 1.0F, soundType.getPitch());
    }

    private static void handleBreak(BreakPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();

        SubLevel subLevel = Sable.HELPER.getContaining(level, payload.pos());
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) {
            return;
        }
        BlockState state = level.getBlockState(payload.pos());
        if (state.isAir() || state.getDestroySpeed(level, payload.pos()) < 0.0F) {
            return;
        }

        Vec3 worldCenter = serverSubLevel.logicalPose().transformPosition(Vec3.atCenterOf(payload.pos()));
        if (player.getEyePosition().distanceTo(worldCenter) > player.blockInteractionRange() + 1.5) {
            return;
        }

        SoundType soundType = state.getSoundType(level, payload.pos(), player);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, state),
                worldCenter.x, worldCenter.y, worldCenter.z, 40, 0.4, 0.4, 0.4, 0.05);
        level.playSound(null, worldCenter.x, worldCenter.y, worldCenter.z,
                soundType.getBreakSound(), SoundSource.BLOCKS, 1.0F, soundType.getPitch());

        level.destroyBlock(payload.pos(), !player.isCreative(), player);

        if (isPlotEmpty(level, serverSubLevel)) {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container != null) {
                try {
                    container.removeSubLevel(serverSubLevel, SubLevelRemovalReason.REMOVED);
                } catch (Exception ignored) {
                    // The sub-level may already have been removed; nothing else to do.
                }
            }
        }
    }

    private static boolean isPlotEmpty(ServerLevel level, ServerSubLevel subLevel) {
        LevelPlot plot = subLevel.getPlot();
        for (PlotChunkHolder chunk : plot.getLoadedChunks()) {
            BoundingBox3ic chunkBounds = chunk.getBoundingBox();
            if (chunkBounds == null || chunkBounds == BoundingBox3i.EMPTY) {
                continue;
            }
            for (int x = chunkBounds.minX(); x <= chunkBounds.maxX(); x++) {
                for (int y = chunkBounds.minY(); y <= chunkBounds.maxY(); y++) {
                    for (int z = chunkBounds.minZ(); z <= chunkBounds.maxZ(); z++) {
                        BlockPos plotPos = new BlockPos(
                                x + chunk.getPos().getMinBlockX(),
                                y,
                                z + chunk.getPos().getMinBlockZ());
                        if (!level.getBlockState(plotPos).isAir()) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    // Same tuning curve Sable uses for punching (mass -> velocity impulse).
    private static double punchCurve(double x) {
        final double s = 2;
        final double e = 0.5;
        final double k = 0.8;
        final double p = 1.75;

        final double u = x - 1;
        final double g = k / (s * e);

        if (x < 1) {
            return (((p + k - 2) * u + k - 1) * u + 1) * x;
        } else {
            final double inverseE = 1 / (e - 1);
            return s * (Math.pow(u + Math.pow(g, inverseE), e) - Math.pow(g, e * inverseE)) + 1;
        }
    }
}
