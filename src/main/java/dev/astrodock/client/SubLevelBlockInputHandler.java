package dev.astrodock.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.network.client.ClientSubLevelPunchHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

/** Separates a quick Sable punch from the deliberate hold used to mine a moving block. */
@EventBusSubscriber(modid = "astrodock", value = Dist.CLIENT)
public final class SubLevelBlockInputHandler {
    private static final int HOLD_TO_MINE_TICKS = 5;
    private static final int PUNCH_SUPPRESSION_TICKS = 1;

    private enum Phase {
        IDLE,
        WAITING_FOR_HOLD,
        MINING
    }

    private static Phase phase = Phase.IDLE;
    private static BlockPos targetPos;
    private static Direction targetFace;
    private static BlockHitResult initialHit;
    private static int heldTicks;
    private static boolean attackHeld;

    private SubLevelBlockInputHandler() {}

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_1) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_PRESS) {
            if (phase != Phase.IDLE) {
                event.setCanceled(true);
                attackHeld = true;
                return;
            }

            if (minecraft.screen != null || minecraft.level == null
                    || !(minecraft.hitResult instanceof BlockHitResult hit)
                    || Sable.HELPER.getContaining(minecraft.level, hit.getBlockPos()) == null) {
                return;
            }

            event.setCanceled(true);
            phase = Phase.WAITING_FOR_HOLD;
            attackHeld = true;
            heldTicks = 0;
            targetPos = hit.getBlockPos().immutable();
            targetFace = hit.getDirection();
            initialHit = hit;
            if (minecraft.player != null) {
                minecraft.player.swing(InteractionHand.MAIN_HAND);
            }
        } else if (event.getAction() == GLFW.GLFW_RELEASE && phase != Phase.IDLE) {
            event.setCanceled(true);
            attackHeld = false;

            if (phase == Phase.WAITING_FOR_HOLD) {
                punchTarget(minecraft);
            } else if (minecraft.gameMode != null) {
                minecraft.gameMode.stopDestroyBlock();
            }

            reset();
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (phase == Phase.IDLE) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (!attackHeld || minecraft.player == null || minecraft.level == null
                || minecraft.gameMode == null || minecraft.screen != null) {
            stopMining(minecraft);
            reset();
            return;
        }

        if (!isStillTargeting(minecraft)) {
            stopMining(minecraft);
            reset();
            return;
        }

        if (phase == Phase.WAITING_FOR_HOLD) {
            if (++heldTicks < HOLD_TO_MINE_TICKS) {
                return;
            }

            // Sable's normal attack hook also punches when mining starts. Suppress that one
            // impulse so a deliberate hold mines instead of both punching and breaking.
            minecraft.player.getCooldowns().addCooldown(
                    minecraft.player.getMainHandItem().getItem(), PUNCH_SUPPRESSION_TICKS);
            phase = Phase.MINING;
            if (!minecraft.gameMode.startDestroyBlock(targetPos, targetFace)) {
                reset();
            }
            return;
        }

        if (minecraft.level.getBlockState(targetPos).isAir()) {
            stopMining(minecraft);
            reset();
            return;
        }
        minecraft.gameMode.continueDestroyBlock(targetPos, targetFace);
    }

    private static boolean isStillTargeting(Minecraft minecraft) {
        return minecraft.hitResult instanceof BlockHitResult hit
                && hit.getBlockPos().equals(targetPos)
                && Sable.HELPER.getContaining(minecraft.level, hit.getBlockPos()) != null;
    }

    private static void punchTarget(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null || initialHit == null) {
            return;
        }

        SubLevel subLevel = Sable.HELPER.getContaining(minecraft.level, targetPos);
        BlockState state = minecraft.level.getBlockState(targetPos);
        if (subLevel != null && !state.isAir()) {
            Vector3d soundPos = new Vector3d(targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5);
            subLevel.lastPose().transformPosition(soundPos);
            var sound = state.getSoundType();
            minecraft.level.playLocalSound(soundPos.x, soundPos.y, soundPos.z, sound.getHitSound(),
                    SoundSource.BLOCKS, sound.getVolume() * 0.5F, sound.getPitch() * 0.8F, false);
        }

        // This is the same Sable impulse used for a normal sub-level punch, but only after a tap.
        ClientSubLevelPunchHelper.clientTryPunch(initialHit, minecraft.level, false);
    }

    private static void stopMining(Minecraft minecraft) {
        if (phase == Phase.MINING && minecraft.gameMode != null) {
            minecraft.gameMode.stopDestroyBlock();
        }
    }

    private static void reset() {
        phase = Phase.IDLE;
        targetPos = null;
        targetFace = null;
        initialHit = null;
        heldTicks = 0;
        attackHeld = false;
    }
}
