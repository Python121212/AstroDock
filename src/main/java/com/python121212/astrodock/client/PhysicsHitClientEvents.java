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
 *       time (with the held tool).</li>
 * </ul>
 */
public final class PhysicsHitClientEvents {
    private static BlockPos heldTarget;
    private static int heldTicks;
    private static BlockPos lastPunchPos;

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
            reset();
            return;
        }

        BlockPos pos = hit.getBlockPos();
        ClientSubLevel subLevel = Sable.HELPER.getContainingClient(pos);
        if (subLevel == null) {
            reset();
            return;
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(mc.level, pos) < 0.0F) {
            reset();
            return;
        }

        if (pos.equals(heldTarget)) {
            heldTicks++;
        } else {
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

        if (heldTicks >= breakThreshold(mc.player, state, pos)) {
            PacketDistributor.sendToServer(new SubLevelHitPackets.BreakPayload(pos.immutable()));
            mc.player.swing(InteractionHand.MAIN_HAND);
            heldTicks = 0;
        }
    }

    private static void maybeSendPunch(Minecraft mc, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos().immutable();
        if (pos.equals(lastPunchPos)) {
            return;
        }
        LocalPlayer player = mc.player;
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

    private static void reset() {
        heldTarget = null;
        heldTicks = 0;
        lastPunchPos = null;
    }
}
