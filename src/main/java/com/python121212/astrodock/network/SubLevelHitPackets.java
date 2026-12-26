package com.python121212.astrodock.network;

import java.util.ArrayList;
import java.util.List;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.glue.GlueAreaCache;
import com.python121212.astrodock.glue.GlueData;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.index.SableAttributes;
import dev.ryanhcode.sable.network.packets.tcp.ServerboundPunchSubLevelPacket;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import org.joml.Vector3d;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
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
    private SubLevelHitPackets() {
    }

    /** Sent when the player first taps (left-clicks) a physicalized block. */
    public record PunchPayload(BlockPos pos, Vec3 localPosition, Vec3 direction) implements CustomPacketPayload {
        public static final Type<PunchPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "punch_sub_level_block"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PunchPayload> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBlockPos(payload.pos);
                    buf.writeDouble(payload.localPosition.x);
                    buf.writeDouble(payload.localPosition.y);
                    buf.writeDouble(payload.localPosition.z);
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

    /**
     * Sent while the player is holding left-click on a physicalized block,
     * with the current crack stage (0-9), or -1 to clear the crack overlay.
     * The position is the block's plot position; Sable transforms the
     * vanilla destruction-progress rendering into the sub-level's pose.
     */
    public record CrackPayload(BlockPos pos, int progress) implements CustomPacketPayload {
        public static final Type<CrackPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "crack_sub_level_block"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CrackPayload> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBlockPos(payload.pos);
                    buf.writeVarInt(payload.progress);
                },
                buf -> new CrackPayload(buf.readBlockPos(), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Sent when the player completes a Super Glue area selection (two corners). */
    public record GlueAreaPayload(BlockPos min, BlockPos max, int hand) implements CustomPacketPayload {
        public static final Type<GlueAreaPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "glue_area"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GlueAreaPayload> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBlockPos(payload.min);
                    buf.writeBlockPos(payload.max);
                    buf.writeVarInt(payload.hand);
                },
                buf -> new GlueAreaPayload(buf.readBlockPos(), buf.readBlockPos(), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Sent when the player punches a glued area while holding Super Glue. */
    public record GlueRemovePayload(BlockPos pos) implements CustomPacketPayload {
        public static final Type<GlueRemovePayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "glue_remove"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GlueRemovePayload> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeBlockPos(payload.pos),
                buf -> new GlueRemovePayload(buf.readBlockPos()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Sent periodically by a client holding Super Glue to refresh the area outlines. */
    public record GlueSyncRequestPayload() implements CustomPacketPayload {
        public static final Type<GlueSyncRequestPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "glue_sync_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GlueSyncRequestPayload> CODEC = StreamCodec.of(
                (buf, payload) -> {
                },
                buf -> new GlueSyncRequestPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: all glue areas of one dimension (for the green outlines). */
    public record GlueAreasPayload(ResourceLocation dimension, List<GlueData.Area> areas) implements CustomPacketPayload {
        public static final Type<GlueAreasPayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "glue_areas"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GlueAreasPayload> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeResourceLocation(payload.dimension);
                    buf.writeVarInt(payload.areas.size());
                    for (GlueData.Area area : payload.areas) {
                        buf.writeBlockPos(area.min());
                        buf.writeBlockPos(area.max());
                    }
                },
                buf -> {
                    ResourceLocation dimension = buf.readResourceLocation();
                    int count = buf.readVarInt();
                    List<GlueData.Area> areas = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        areas.add(new GlueData.Area(buf.readBlockPos(), buf.readBlockPos()));
                    }
                    return new GlueAreasPayload(dimension, areas);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("5");
        registrar.playToServer(PunchPayload.TYPE, PunchPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handlePunch(payload, context)));
        registrar.playToServer(BreakPayload.TYPE, BreakPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleBreak(payload, context)));
        registrar.playToServer(CrackPayload.TYPE, CrackPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleCrack(payload, context)));
        registrar.playToServer(GlueAreaPayload.TYPE, GlueAreaPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleGlueArea(payload, context)));
        registrar.playToServer(GlueRemovePayload.TYPE, GlueRemovePayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleGlueRemove(payload, context)));
        registrar.playToServer(GlueSyncRequestPayload.TYPE, GlueSyncRequestPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleGlueSyncRequest(payload, context)));
        registrar.playToClient(GlueAreasPayload.TYPE, GlueAreasPayload.CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> GlueAreaCache.set(payload.dimension(), payload.areas())));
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

    // Mirrors Sable's own ServerboundPunchSubLevelPacket handling, plus our
    // hit sound and diagnostic logging. In survival Sable's punch also
    // fires, so we only add a share there; in creative Sable suppresses
    // its punch, so we apply it in full.
    private static void handlePunch(PunchPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();

        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            AstroDock.LOGGER.warn("[astrodock-punch] rejected: no sub-level container");
            return;
        }
        if (!player.onGround() && !player.isInWater() && !player.getAbilities().flying && !player.onClimbable()) {
            AstroDock.LOGGER.info("[astrodock-punch] rejected: player not grounded");
            return;
        }

        final ServerSubLevel standingSubLevel = (ServerSubLevel) Sable.HELPER.getTrackingSubLevel(player);
        final SubLevelPhysicsSystem physicsSystem = container.physicsSystem();
        final SubLevel targetSubLevel = Sable.HELPER.getContaining(level, payload.pos());

        if (standingSubLevel == targetSubLevel) {
            AstroDock.LOGGER.info("[astrodock-punch] rejected: punching the sub-level being stood on");
            return;
        }

        // Reach check: the client sends the hit block, so verify server-side
        // that it is really within arm's length of the player.
        final Vec3 punchedCenter = targetSubLevel instanceof ServerSubLevel punched
                ? punched.logicalPose().transformPosition(Vec3.atCenterOf(payload.pos()))
                : Vec3.atCenterOf(payload.pos());
        if (player.getEyePosition().distanceTo(punchedCenter) > player.blockInteractionRange() + 2.0) {
            AstroDock.LOGGER.info("[astrodock-punch] rejected: out of reach pos={}", payload.pos());
            return;
        }

        final Vector3d localHitPosition = new Vector3d(
                payload.localPosition().x, payload.localPosition().y, payload.localPosition().z);
        final Vector3d globalDirection = new Vector3d(
                payload.direction().x, payload.direction().y, payload.direction().z).normalize();

        if (targetSubLevel != null) {
            localHitPosition.add(targetSubLevel.logicalPose().position());
            targetSubLevel.logicalPose().transformPositionInverse(localHitPosition);
        }
        if (standingSubLevel != null) {
            standingSubLevel.logicalPose().transformNormal(globalDirection);
        }

        final var attribute = player.getAttribute(SableAttributes.PUNCH_STRENGTH);
        final double attributeStrength = attribute != null ? attribute.getValue() : 1.0;
        final int customCooldown = SableAttributes.getPushCooldownTicks(player);
        if (!physicsSystem.tryPunch(player.getGameProfile().getId(), customCooldown)) {
            AstroDock.LOGGER.info("[astrodock-punch] rejected: punch cooldown");
            return;
        }
        player.getCooldowns().addCooldown(player.getMainHandItem().getItem(), customCooldown);

        final double downwardStrengthMultiplier =
                SableConfig.SUB_LEVEL_PUNCH_DOWNWARD_STRENGTH_MULTIPLIER.getAsDouble();
        if (globalDirection.y < 0.0) {
            globalDirection.mul(1.0, downwardStrengthMultiplier, 1.0);
        }
        final double scale = player.isCreative() ? 1.0 : 0.25;

        SubLevel hitSubLevel = null;
        if (!(targetSubLevel instanceof final ServerSubLevel punchedSubLevel)) {
            if (standingSubLevel != null) {
                final var pose = standingSubLevel.logicalPose();
                final Vector3d localPosition = pose.transformPositionInverse(
                        dev.ryanhcode.sable.companion.math.JOMLConversion.toJOML(player.position()));
                final Vector3d localDirection = pose.transformNormalInverse(globalDirection, new Vector3d());
                localDirection.negate();
                final double strengthScalar = computeStrengthScalar(standingSubLevel, localPosition, localDirection);
                physicsSystem.getPipeline().applyImpulse(standingSubLevel, localPosition,
                        localDirection.mul(attributeStrength * strengthScalar * scale, new Vector3d()));
                hitSubLevel = standingSubLevel;
            }
        } else {
            hitSubLevel = punchedSubLevel;
            final Vector3d localHitDirection = punchedSubLevel.logicalPose()
                    .transformNormalInverse(globalDirection, new Vector3d());
            final double strengthScalar;
            if (standingSubLevel == null) {
                strengthScalar = computeStrengthScalar(punchedSubLevel, localHitPosition, localHitDirection);
            } else {
                final var pose = standingSubLevel.logicalPose();
                final Vector3d localPosition = pose.transformPositionInverse(
                        dev.ryanhcode.sable.companion.math.JOMLConversion.toJOML(player.position()));
                final Vector3d localDirection = pose.transformNormalInverse(new Vector3d(globalDirection));
                final double standingStrength = computeStrengthScalar(standingSubLevel, localPosition, localDirection);
                final double punchedScale = computeStrengthScalar(punchedSubLevel, localHitPosition, localHitDirection);
                strengthScalar = Math.min(punchedScale, standingStrength);
                localDirection.negate();
                physicsSystem.getPipeline().applyImpulse(standingSubLevel, localPosition,
                        localDirection.mul(attributeStrength * strengthScalar * scale, new Vector3d()));
            }
            final Vector3d impulse = localHitDirection.mul(attributeStrength * strengthScalar * scale, new Vector3d());
            physicsSystem.getPipeline().applyImpulse(punchedSubLevel, localHitPosition, impulse);
            AstroDock.LOGGER.info("[astrodock-punch] applied pos={} scalar={} impulse={}",
                    payload.pos(), strengthScalar, impulse.length());
        }
        if (hitSubLevel == null) {
            AstroDock.LOGGER.info("[astrodock-punch] rejected: no target sub-level pos={}", payload.pos());
            return;
        }

        final BlockState blockState = level.getBlockState(payload.pos());
        if (blockState.getFluidState().isEmpty()) {
            final Vector3d particlePos = new Vector3d(localHitPosition).fma(-0.1, globalDirection);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, blockState),
                    particlePos.x(), particlePos.y(), particlePos.z(),
                    (int) (Math.random() * 3.0) + 6, 0.0, 0.0, 0.0, 0.0);
            // Hit sound at the world-space hit location.
            final Vec3 worldHit = hitSubLevel.logicalPose().transformPosition(
                    new Vec3(localHitPosition.x, localHitPosition.y, localHitPosition.z));
            SoundType soundType = blockState.getSoundType(level, payload.pos(), player);
            level.playSound(null, worldHit.x, worldHit.y, worldHit.z,
                    soundType.getHitSound(), SoundSource.BLOCKS, 1.0F, soundType.getPitch());
        }
    }

    private static void handleCrack(CrackPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        int progress = Math.max(-1, Math.min(9, payload.progress()));
        if (progress >= 0 && player.isCreative()) {
            return;
        }

        SubLevel subLevel = Sable.HELPER.getContaining(level, payload.pos());
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) {
            if (progress < 0) {
                level.destroyBlockProgress(player.getId(), payload.pos(), -1);
            }
            return;
        }

        if (progress >= 0) {
            BlockState state = level.getBlockState(payload.pos());
            if (state.isAir() || state.getDestroySpeed(level, payload.pos()) < 0.0F) {
                return;
            }
            Vec3 worldCenter = serverSubLevel.logicalPose().transformPosition(Vec3.atCenterOf(payload.pos()));
            if (player.getEyePosition().distanceTo(worldCenter) > player.blockInteractionRange() + 1.5) {
                return;
            }
        }

        // Sable removes the vanilla distance cap in ServerLevel#destroyBlockProgress
        // and transforms the crack rendering for sub-levels on the client.
        level.destroyBlockProgress(player.getId(), payload.pos(), progress);
    }

    private static void handleGlueArea(GlueAreaPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        InteractionHand hand = payload.hand() == 1 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var stack = player.getItemInHand(hand);
        if (!stack.is(AstroDock.SUPER_GLUE.get())) {
            return;
        }
        GlueData.Area area = GlueData.Area.of(payload.min(), payload.max());
        if (!GlueData.isValidSize(area)) {
            return;
        }
        double range = player.blockInteractionRange() + 1.5;
        if (player.getEyePosition().distanceTo(Vec3.atCenterOf(area.min())) > range
                || player.getEyePosition().distanceTo(Vec3.atCenterOf(area.max())) > range) {
            return;
        }
        GlueData.get(player.serverLevel()).addArea(area);
        stack.hurtAndBreak(1, player, hand == InteractionHand.MAIN_HAND
                ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
    }

    private static void handleGlueRemove(GlueRemovePayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        if (!player.getItemInHand(InteractionHand.MAIN_HAND).is(AstroDock.SUPER_GLUE.get())
                && !player.getItemInHand(InteractionHand.OFF_HAND).is(AstroDock.SUPER_GLUE.get())) {
            return;
        }
        double range = player.blockInteractionRange() + 1.5;
        if (player.getEyePosition().distanceTo(Vec3.atCenterOf(payload.pos())) > range) {
            return;
        }
        GlueData.get(player.serverLevel()).removeContaining(payload.pos());
    }

    private static void handleGlueSyncRequest(GlueSyncRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        PacketDistributor.sendToPlayer(player,
                new GlueAreasPayload(level.dimension().location(), GlueData.get(level).areas()));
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
        level.destroyBlockProgress(player.getId(), payload.pos(), -1);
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

        breakPlotBlock(level, serverSubLevel, payload.pos(), state, player, !player.isCreative());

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

    /**
     * Removes one block from a sub-level plot and, when {@code drop} is set,
     * pops its loot at the block's <b>world</b> position. Vanilla's
     * {@code Level#destroyBlock} would spawn the drops at the plot
     * coordinates (the hidden plot area), where nobody can pick them up and
     * where they disappear together with the sub-level on disassembly.
     */
    public static void breakPlotBlock(ServerLevel level, ServerSubLevel subLevel, BlockPos plotPos,
            BlockState state, Entity breaker, boolean drop) {
        BlockEntity blockEntity = level.getBlockEntity(plotPos);
        List<ItemStack> drops = drop
                ? Block.getDrops(state, level, plotPos, blockEntity,
                        breaker instanceof Player player ? player : null, ItemStack.EMPTY)
                : List.of();
        level.removeBlock(plotPos, false);
        if (drops.isEmpty()) {
            return;
        }
        Vec3 worldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(plotPos));
        BlockPos dropPos = BlockPos.containing(worldCenter);
        for (ItemStack stack : drops) {
            Block.popResource(level, dropPos, stack);
        }
    }

    private static boolean isPlotEmpty(ServerLevel level, ServerSubLevel subLevel) {
        LevelPlot plot = subLevel.getPlot();
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            BoundingBox3ic chunkBounds = holder.getBoundingBox();
            if (chunkBounds == null || chunkBounds == BoundingBox3i.EMPTY) {
                continue;
            }
            LevelChunk chunk = level.getChunk(holder.getPos().x, holder.getPos().z);
            int minSection = chunkBounds.minY() >> 4;
            int maxSection = chunkBounds.maxY() >> 4;
            for (int sectionY = minSection; sectionY <= maxSection; sectionY++) {
                int index = chunk.getSectionIndexFromSectionY(sectionY);
                if (index < 0 || index >= chunk.getSectionsCount()) {
                    continue;
                }
                if (chunk.getSection(index).hasOnlyAir()) {
                    // Nothing to find in an empty section: skip it instead of
                    // reading every block in it.
                    continue;
                }
                int baseY = sectionY << 4;
                int fromY = Math.max(chunkBounds.minY(), baseY);
                int toY = Math.min(chunkBounds.maxY(), baseY + 15);
                for (int y = fromY; y <= toY; y++) {
                    for (int x = chunkBounds.minX(); x <= chunkBounds.maxX(); x++) {
                        for (int z = chunkBounds.minZ(); z <= chunkBounds.maxZ(); z++) {
                            BlockPos plotPos = new BlockPos(
                                    x + holder.getPos().getMinBlockX(),
                                    y,
                                    z + holder.getPos().getMinBlockZ());
                            if (!level.getBlockState(plotPos).isAir()) {
                                return false;
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

    // Same strength tuning as Sable's own punch handling.
    private static double computeStrengthScalar(ServerSubLevel subLevel, Vector3d localPosition, Vector3d localDirection) {
        final MassData massTracker = subLevel.getMassTracker();
        final double generalizedInverseMass = massTracker.getInverseNormalMass(localPosition, localDirection);
        final double mass = 1.0 / generalizedInverseMass;
        final double strengthMultiplier = SableConfig.SUB_LEVEL_PUNCH_STRENGTH_MULTIPLIER.getAsDouble();
        return ServerboundPunchSubLevelPacket.punchCurve(mass) * strengthMultiplier;
    }
}
