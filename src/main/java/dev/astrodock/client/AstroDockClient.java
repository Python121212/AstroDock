package dev.astrodock.client;

import dev.astrodock.AssemblerPunchPayload;
import dev.astrodock.AssemblerSplitPayload;
import dev.astrodock.AssemblerTogglePayload;
import dev.astrodock.AstroDock;
import dev.astrodock.PhysicsAssemblerBlock;
import dev.astrodock.PhysicsAssemblerHold;
import dev.astrodock.PhysicsAssemblerLever;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@Mod(value = AstroDock.MOD_ID, dist = Dist.CLIENT)
public final class AstroDockClient {
    private static Interaction interaction;
    private static Attack attack;
    private static boolean splitUseDown;

    public AstroDockClient() {
        PhysicsAssemblerBlock.setClientInteraction(AstroDockClient::begin);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::onFrame);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::onTick);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::onMouseButton);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::onScroll);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::onAttack);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::onSplit);
        NeoForge.EVENT_BUS.addListener(AstroDockClient::render);
    }

    private static void begin(final BlockPos pos) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null) {
            return;
        }
        if (interaction != null && interaction.pos.equals(pos)) {
            return;
        }
        final var state = minecraft.level.getBlockState(pos);
        if (!(state.getBlock() instanceof PhysicsAssemblerBlock)) {
            return;
        }
        final boolean active = state.getValue(PhysicsAssemblerBlock.ACTIVE);
        interaction = new Interaction(pos.immutable(), active, minecraft.player.getXRot(), minecraft.player.getYRot());
    }

    private static void onFrame(final RenderFrameEvent.Pre event) {
        if (interaction == null) {
            return;
        }
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            interaction = null;
            return;
        }
        final double pitchDelta = minecraft.player.getXRot() - interaction.lockedPitch;
        if (Math.abs(pitchDelta) > 0.1 && Math.abs(pitchDelta) < 45.0) {
            interaction.position = PhysicsAssemblerLever.move(interaction.position,
                    PhysicsAssemblerLever.fromPitch(pitchDelta));
            interaction.moved = true;
        }
        minecraft.player.setXRot(interaction.lockedPitch);
        minecraft.player.setYRot(interaction.lockedYaw);
    }

    private static void onTick(final ClientTickEvent.Post event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null) {
            attack = null;
            splitUseDown = false;
        } else if (!minecraft.options.keyAttack.isDown()) {
            releaseAttack(minecraft);
        } else if (attack != null) {
            if (!(minecraft.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(attack.pos)
                    || minecraft.level.getBlockState(attack.pos).isAir()
                    || !PhysicsAssemblerBlock.isPhysicalAssembly(minecraft.level, attack.pos)) {
                attack = null;
            } else if (!attack.hold.started() && minecraft.gameMode != null
                    && (!minecraft.player.isCreative() || minecraft.player.getMainHandItem().getItem().canAttackBlock(
                            minecraft.level.getBlockState(attack.pos), minecraft.level, attack.pos, minecraft.player))
                    && attack.hold.tick()) {
                // Start vanilla mining only after the gesture is unambiguously a hold. Survival then uses block hardness.
                if (!minecraft.player.isCreative()) {
                    final var item = minecraft.player.getMainHandItem().getItem();
                    if (!minecraft.player.getCooldowns().isOnCooldown(item)) {
                        // Sable's startDestroyBlock mixin would otherwise punch again at the start of mining.
                        minecraft.player.getCooldowns().addCooldown(item, 1);
                    }
                }
                minecraft.gameMode.startDestroyBlock(attack.pos, hit.getDirection());
            }
        }
        if (minecraft.player != null && !minecraft.options.keyUse.isDown()) {
            splitUseDown = false;
        }
        if (interaction == null) {
            return;
        }
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || minecraft.player.distanceToSqr(PhysicsAssemblerBlock.worldPosition(minecraft.level, interaction.pos)) > 64.0) {
            interaction = null;
            return;
        }
        interaction.ticks++;
        if (!minecraft.options.keyUse.isDown()) {
            finish();
        }
    }

    private static void onMouseButton(final InputEvent.MouseButton.Post event) {
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && event.getAction() == GLFW.GLFW_RELEASE) {
            releaseAttack(Minecraft.getInstance());
        }
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && event.getAction() == GLFW.GLFW_RELEASE) {
            splitUseDown = false;
            if (interaction != null) {
                finish();
            }
        }
    }

    private static void onScroll(final InputEvent.MouseScrollingEvent event) {
        if (interaction == null) {
            return;
        }
        if (event.getScrollDeltaY() != 0.0) {
            interaction.position = PhysicsAssemblerLever.move(interaction.position, event.getScrollDeltaY() * 0.2);
            interaction.moved = true;
        }
        event.setCanceled(true);
    }

    private static void onAttack(final InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || !(minecraft.hitResult instanceof BlockHitResult hit)
                || minecraft.level.getBlockState(hit.getBlockPos()).isAir()
                || !PhysicsAssemblerBlock.isPhysicalAssembly(minecraft.level, hit.getBlockPos())) {
            return;
        }
        if (attack == null || !attack.pos.equals(hit.getBlockPos())) {
            attack = new Attack(hit.getBlockPos().immutable());
        }
        // Do not let vanilla break (or Sable punch) until the gesture is classified.
        if (minecraft.player.isCreative() || !attack.hold.started()) {
            event.setCanceled(true);
        }
    }

    private static void onSplit(final InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || !minecraft.player.isSecondaryUseActive()) {
            return;
        }
        if (splitUseDown) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (!(minecraft.hitResult instanceof BlockHitResult hit) || minecraft.level.getBlockState(hit.getBlockPos()).isAir()
                || !PhysicsAssemblerBlock.isAssemblerAssembly(minecraft.level, hit.getBlockPos())) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        interaction = null;
        if (minecraft.getConnection() != null) {
            splitUseDown = true;
            PacketDistributor.sendToServer(new AssemblerSplitPayload(hit.getBlockPos().immutable()));
        }
    }

    private static void releaseAttack(final Minecraft minecraft) {
        if (attack == null) {
            return;
        }
        final Attack current = attack;
        attack = null;
        if (!current.hold.isShortClick() || minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || !(minecraft.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(current.pos)
                || minecraft.level.getBlockState(current.pos).isAir()
                || !PhysicsAssemblerBlock.isPhysicalAssembly(minecraft.level, current.pos)
                || minecraft.getConnection() == null) {
            return;
        }
        PacketDistributor.sendToServer(new AssemblerPunchPayload(current.pos));
    }

    private static void finish() {
        if (interaction == null) {
            return;
        }
        final Interaction current = interaction;
        interaction = null;
        Boolean desired = PhysicsAssemblerLever.decision(current.position, current.initiallyActive);
        if (desired == null && !current.moved && current.ticks <= 6) {
            // A quick click is an accessible fallback; a long hold without movement does nothing.
            desired = !current.initiallyActive;
        }
        if (desired != null && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new AssemblerTogglePayload(current.pos, desired));
        }
    }

    private static void render(final RenderGuiEvent.Post event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options.hideGui || minecraft.font == null) {
            return;
        }
        final GuiGraphics graphics = event.getGuiGraphics();
        if (interaction == null && minecraft.player != null && minecraft.level != null
                && minecraft.player.isSecondaryUseActive() && minecraft.hitResult instanceof BlockHitResult hit
                && PhysicsAssemblerBlock.isAssemblerAssembly(minecraft.level, hit.getBlockPos())) {
            graphics.drawString(minecraft.font, Component.translatable("gui.astrodock.physics_assembler.split_hint"),
                    graphics.guiWidth() / 2 + 18, graphics.guiHeight() / 2 + 20, 0xFFFFFF, true);
            return;
        }
        if (interaction == null || (interaction.ticks < 4 && !interaction.moved)) {
            return;
        }
        final int x = graphics.guiWidth() / 2 + 24;
        final int y = graphics.guiHeight() / 2 - 34;
        graphics.fill(x, y, x + 14, y + 68, 0xC0121212);
        graphics.fill(x + 6, y + 7, x + 8, y + 61, 0xFF707070);
        final int handleY = y + 60 - (int) Math.round(interaction.position * 52.0);
        final int color = interaction.position >= 0.5 ? 0xFF75D67B : 0xFFE1AE57;
        graphics.fill(x + 2, handleY - 3, x + 12, handleY + 3, color);
        graphics.fill(x + 4, handleY - 2, x + 10, handleY + 2, 0xFFEBEBEB);
        graphics.drawString(minecraft.font, Component.translatable("gui.astrodock.physics_assembler"), x + 18, y + 7, 0xFFFFFF, true);
        graphics.drawString(minecraft.font, Component.translatable("gui.astrodock.physics_assembler.hint"), x + 18, y + 21, 0xC8C8C8, true);
    }

    private static final class Attack {
        private final BlockPos pos;
        private final PhysicsAssemblerHold hold = new PhysicsAssemblerHold();

        private Attack(final BlockPos pos) {
            this.pos = pos;
        }
    }

    private static final class Interaction {
        private final BlockPos pos;
        private final boolean initiallyActive;
        private final float lockedPitch;
        private final float lockedYaw;
        private double position;
        private boolean moved;
        private int ticks;

        private Interaction(final BlockPos pos, final boolean initiallyActive, final float pitch, final float yaw) {
            this.pos = pos;
            this.initiallyActive = initiallyActive;
            this.lockedPitch = pitch;
            this.lockedYaw = yaw;
            this.position = initiallyActive ? 1.0 : 0.0;
        }
    }
}
