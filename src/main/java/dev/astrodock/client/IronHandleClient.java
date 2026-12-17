package dev.astrodock.client;

import dev.astrodock.IronHandleBlock;
import dev.astrodock.IronHandlePayload;
import dev.astrodock.IronHandlePhysics;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keeps a held handle active even when the crosshair leaves it, and reserves scrolling for distance. */
public final class IronHandleClient {
    private static final Set<UUID> HOLDING = new HashSet<>();
    private static Interaction interaction;
    private static Level level;

    private IronHandleClient() {
    }

    public static void state(final UUID player, final boolean holding) {
        if (holding) {
            HOLDING.add(player);
        } else {
            HOLDING.remove(player);
        }
    }

    public static boolean holding(final UUID player) {
        return HOLDING.contains(player) || interaction != null && Minecraft.getInstance().player != null
                && player.equals(Minecraft.getInstance().player.getUUID());
    }

    public static void begin(final BlockPos pos, final boolean moving) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || !IronHandleBlock.canInteract(minecraft.player) || interaction != null && interaction.pos.equals(pos)) {
            return;
        }
        final BlockState state = minecraft.level.getBlockState(pos);
        if (!(state.getBlock() instanceof IronHandleBlock)) {
            return;
        }
        if (interaction != null) {
            release();
        }
        final LocalPlayer player = minecraft.player;
        final Vec3 world = IronHandleBlock.worldGrabCenter(minecraft.level, pos, state);
        final double actual = Math.sqrt(IronHandleBlock.worldEye(player).distanceToSqr(world));
        interaction = new Interaction(pos.immutable(), moving,
                IronHandlePhysics.clampRange(actual, player.blockInteractionRange()));
        player.swing(InteractionHand.MAIN_HAND);
        send(false);
    }

    public static void tick(final Minecraft minecraft) {
        if (level != minecraft.level) {
            level = minecraft.level;
            if (interaction != null) {
                release();
            }
            HOLDING.clear();
        }
        if (interaction == null) {
            return;
        }
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || !minecraft.options.keyUse.isDown() || !IronHandleBlock.canInteract(minecraft.player)
                || !minecraft.level.isLoaded(interaction.pos)) {
            release();
            return;
        }
        final BlockState state = minecraft.level.getBlockState(interaction.pos);
        if (!(state.getBlock() instanceof IronHandleBlock)) {
            release();
            return;
        }
        final LocalPlayer player = minecraft.player;
        final Vec3 handle = IronHandleBlock.worldGrabCenter(minecraft.level, interaction.pos, state);
        final Vec3 eye = IronHandleBlock.worldEye(player);
        if (!IronHandlePhysics.withinReach(eye.distanceToSqr(handle), player.blockInteractionRange(), IronHandlePhysics.HOLD_SLOP)) {
            release();
            return;
        }
        if (!minecraft.gameRenderer.getMainCamera().isDetached()) {
            player.swingTime = 0;
            player.swinging = true;
            player.swingingArm = InteractionHand.MAIN_HAND;
        }
        if (player.isFallFlying()) {
            player.stopFallFlying();
        }
        if (!IronHandlePhysics.movesBody(interaction.moving, player.getAbilities().flying)) {
            final double before = interaction.distance;
            if (minecraft.options.keyUp.isDown()) {
                interaction.distance = IronHandlePhysics.scroll(interaction.distance, -0.15, player.blockInteractionRange());
            }
            if (minecraft.options.keyDown.isDown()) {
                interaction.distance = IronHandlePhysics.scroll(interaction.distance, 0.15, player.blockInteractionRange());
            }
            if (before != interaction.distance) {
                send(false);
            }
            final Vec3 look = player.getLookAngle();
            final Vec3 target = handle.subtract(look.scale(IronHandlePhysics.playerOffset(interaction.distance, look.y)));
            Vec3 difference = target.subtract(eye);
            final double length = difference.length();
            if (length > 2.0) {
                difference = difference.scale(2.0 / length);
            }
            player.setDeltaMovement(player.getDeltaMovement().scale(0.25).add(difference.scale(0.3)));
            player.resetFallDistance();
        }
        interaction.ticks++;
        if (interaction.ticks % IronHandlePhysics.HEARTBEAT_TICKS == 0) {
            send(false);
        }
    }

    public static void release() {
        if (interaction == null) {
            return;
        }
        send(true);
        interaction = null;
    }

    public static boolean scroll(final InputEvent.MouseScrollingEvent event) {
        if (interaction == null) {
            return false;
        }
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) {
            // A screen opened during the hold; let it scroll and release on the next tick.
            return false;
        }
        if (minecraft.player == null || event.getScrollDeltaY() == 0.0) {
            return true;
        }
        interaction.distance = IronHandlePhysics.scroll(interaction.distance, event.getScrollDeltaY(),
                minecraft.player.blockInteractionRange());
        send(false);
        return true;
    }

    private static void send(final boolean release) {
        if (interaction != null && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new IronHandlePayload(interaction.pos, interaction.moving, release,
                    interaction.distance));
        }
    }

    private static final class Interaction {
        private final BlockPos pos;
        private final boolean moving;
        private double distance;
        private int ticks;

        private Interaction(final BlockPos pos, final boolean moving, final double distance) {
            this.pos = pos;
            this.moving = moving;
            this.distance = distance;
        }
    }
}
