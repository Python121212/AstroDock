package com.python121212.astrodock.client;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.network.SubLevelHitPackets;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.index.SableAttributes;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3d;

/**
 * Client-side hitting for physicalized (sub-level) blocks:
 *
 * <ul>
 *   <li>Vanilla block breaking is cancelled for blocks inside a sub-level
 *       (otherwise creative would break them instantly and survival would
 *       mine them with vanilla timing, which is not what we want).</li>
 *   <li>The first click on a block sends a punch to the server, computed
 *       exactly like Sable's own ClientSubLevelPunchHelper (minus its
 *       creative suppression): the block moves, debris flies and the
 *       block's hit sound plays.</li>
 *   <li>Holding left-click counts frames. Creative breaks after 5 frames;
 *       survival breaks after 5 frames plus the block's normal breaking
 *       time (with the held tool). While holding, the crack stage is shown
 *       on the block (locally and broadcast through the server).</li>
 *   <li>While holding a TaCZ gun in the main hand, none of the above
 *       fires: left-click is shooting, and bullets push/break blocks
 *       server-side via the TaCZ integration instead.</li>
 * </ul>
 */
public final class PhysicsHitClientEvents {
    private static BlockPos heldTarget;
    private static int heldTicks;
    private static BlockPos lastPunchPos;
    private static BlockPos lastCrackPos;
    private static int lastCrackStage = -1;

    private PhysicsHitClientEvents() {
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity().isSpectator()) {
            return;
        }
        BlockPos pos = event.getPos();
        if (Sable.HELPER.getContainingClient(pos) == null) {
            return;
        }
        BlockState state = event.getLevel().getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(event.getLevel(), pos) < 0.0F) {
            return;
        }
        event.setCanceled(true);

        // Punch right on the press. While the button stays held, START
        // keeps refiring (destruction never starts), so lastPunchPos
        // guards against sending a punch every tick for the same block.
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(pos)) {
                maybeSendPunch(mc, hit);
            }
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator()
                || mc.hitResult == null || !mc.options.keyAttack.isDown()
                || !(mc.hitResult instanceof BlockHitResult hit)) {
            reset(mc);
            return;
        }

        // Holding a TaCZ gun: shooting must not count as punching/holding.
        // Bullet push/break is handled server-side by the TaCZ integration;
        // the punch and hold-break paths stay out of the way entirely.
        if (isHoldingTaczGun(mc.player)) {
            reset(mc);
            return;
        }

        BlockPos pos = hit.getBlockPos();
        ClientSubLevel subLevel = Sable.HELPER.getContainingClient(pos);
        if (subLevel == null) {
            reset(mc);
            return;
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(mc.level, pos) < 0.0F) {
            reset(mc);
            return;
        }

        if (pos.equals(heldTarget)) {
            heldTicks++;
        } else {
            clearCrack(mc);
            heldTarget = pos.immutable();
            heldTicks = 1;
            maybeSendPunch(mc, hit);
        }

        // Small debris while holding, as mining feedback.
        if (heldTicks % 3 == 0) {
            Vec3 loc = hit.getLocation();
            mc.level.addParticle(
                    new BlockParticleOption(ParticleTypes.BLOCK, state),
                    loc.x, loc.y, loc.z,
                    (mc.level.random.nextDouble() - 0.5) * 0.05,
                    0.02,
                    (mc.level.random.nextDouble() - 0.5) * 0.05);
        }

        int threshold = breakThreshold(mc.player, state, pos);
        if (threshold != Integer.MAX_VALUE && heldTicks >= threshold) {
            PacketDistributor.sendToServer(new SubLevelHitPackets.BreakPayload(pos.immutable()));
            mc.player.swing(InteractionHand.MAIN_HAND);
            clearCrack(mc);
            heldTicks = 0;
        } else if (threshold != Integer.MAX_VALUE && !mc.player.isCreative()) {
            int stage = (int) Math.floor(heldTicks * 10.0 / threshold);
            updateCrack(mc, pos, Math.max(0, Math.min(9, stage)));
        } else {
            // Creative keeps the pre-crack behaviour (fast hold-to-break,
            // no crack overlay); cracks are survival-only.
            clearCrack(mc);
        }
    }

    private static void maybeSendPunch(Minecraft mc, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos().immutable();
        if (pos.equals(lastPunchPos)) {
            return;
        }
        LocalPlayer player = mc.player;
        if (isHoldingTaczGun(player)) {
            return;
        }
        Level level = mc.level;
        if (player.blockActionRestricted(level, pos, mc.gameMode.getPlayerMode())
                || player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem())) {
            return;
        }
        lastPunchPos = pos;

        // Mirrors Sable's ClientSubLevelPunchHelper (without its creative
        // suppression: we always want the punch; breaking is separate).
        final Vector3d hitPosition = JOMLConversion.toJOML(hit.getLocation());
        final Vector3d hitDirection = JOMLConversion.toJOML(player.getLookAngle());
        final SubLevel targetSubLevel = Sable.HELPER.getContaining(level, hitPosition);
        final SubLevel trackingSubLevel = ((EntityMovementExtension) player).sable$getTrackingSubLevel();
        if (targetSubLevel == trackingSubLevel) {
            AstroDock.LOGGER.info("[astrodock-punch] client skipped: punching own sub-level");
            return;
        }
        if (targetSubLevel != null) {
            targetSubLevel.lastPose().transformPosition(hitPosition);
            hitPosition.sub(targetSubLevel.lastPose().position());
        }
        if (trackingSubLevel != null) {
            trackingSubLevel.lastPose().transformNormalInverse(hitDirection);
        }
        final int customCooldown = SableAttributes.getPushCooldownTicks(player);
        if (customCooldown > 0) {
            player.getCooldowns().addCooldown(player.getMainHandItem().getItem(), customCooldown);
        }
        PacketDistributor.sendToServer(new SubLevelHitPackets.PunchPayload(pos,
                new Vec3(hitPosition.x, hitPosition.y, hitPosition.z),
                new Vec3(hitDirection.x, hitDirection.y, hitDirection.z)));
        AstroDock.LOGGER.info("[astrodock-punch] client send pos={} target={} tracking={}",
                pos, targetSubLevel != null, trackingSubLevel != null);
        player.swing(InteractionHand.MAIN_HAND);
    }

    /**
     * Whether the player holds a TaCZ gun in the main hand. Detected
     * without a compile-time TaCZ dependency: TaCZ items live in the
     * {@code tacz} namespace and its item classes under
     * {@code com.tacz.guns.item}. While a gun is held, left-click belongs
     * to shooting, so punch/hold-break (including their crack/debris
     * feedback) must not fire at all.
     */
    private static boolean isHoldingTaczGun(LocalPlayer player) {
        var stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return false;
        }
        var item = stack.getItem();
        var id = BuiltInRegistries.ITEM.getKey(item);
        if (id != null && "tacz".equals(id.getNamespace())) {
            return true;
        }
        return item.getClass().getName().startsWith("com.tacz.guns.item.");
    }

    private static int breakThreshold(LocalPlayer player, BlockState state, BlockPos pos) {
        if (player.isCreative()) {
            return 5;
        }
        float progress = state.getDestroyProgress(player, player.level(), pos);
        if (progress <= 0.0F) {
            return Integer.MAX_VALUE;
        }
        // 5 frames + the block's normal breaking time (ticks) with the held tool.
        return 5 + (int) Math.ceil(1.0F / progress);
    }

    // Shows the crack overlay for the held block: locally for the breaking
    // player (the server broadcast excludes them) and via the server so
    // other players see it too. Sable transforms the rendering of the
    // vanilla destruction progress for sub-level blocks.
    private static void updateCrack(Minecraft mc, BlockPos pos, int stage) {
        if (mc.player != null && mc.player.isCreative()) {
            clearCrack(mc);
            return;
        }
        if (pos.equals(lastCrackPos) && stage == lastCrackStage) {
            return;
        }
        if (lastCrackPos != null && !pos.equals(lastCrackPos)) {
            clearCrack(mc);
        }
        lastCrackPos = pos.immutable();
        lastCrackStage = stage;
        if (mc.levelRenderer != null && mc.player != null) {
            mc.levelRenderer.destroyBlockProgress(mc.player.getId(), lastCrackPos, stage);
        }
        if (mc.getConnection() != null) {
            PacketDistributor.sendToServer(new SubLevelHitPackets.CrackPayload(lastCrackPos, stage));
        }
    }

    private static void clearCrack(Minecraft mc) {
        if (lastCrackPos == null) {
            return;
        }
        BlockPos oldPos = lastCrackPos;
        lastCrackPos = null;
        lastCrackStage = -1;
        if (mc != null && mc.levelRenderer != null && mc.player != null) {
            mc.levelRenderer.destroyBlockProgress(mc.player.getId(), oldPos, -1);
        }
        if (mc != null && mc.getConnection() != null) {
            PacketDistributor.sendToServer(new SubLevelHitPackets.CrackPayload(oldPos, -1));
        }
    }

    private static void reset(Minecraft mc) {
        clearCrack(mc);
        heldTarget = null;
        heldTicks = 0;
        lastPunchPos = null;
    }
}
