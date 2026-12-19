package dev.astrodock.client;

import dev.astrodock.AstroDock;
import dev.astrodock.client.guide.GuideScene;
import dev.astrodock.client.guide.GuideScenes;
import dev.astrodock.client.guide.GuideScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Opens the AstroDock guide screen. Two ways in, so the guide is reachable both with a
 * mouse and on touch launchers that have no free cursor in the inventory:
 * <ul>
 *   <li>in a container screen: hover one of the mod's items and hold W for half a second</li>
 *   <li>in the world: sneak and use (right-click) while looking at one of the mod's blocks</li>
 * </ul>
 */
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public final class GuideOpener {
    private static final int HOLD_TICKS = 10;

    private static int heldTicks;

    private GuideOpener() {
    }

    @SubscribeEvent
    public static void onClientTick(final ClientTickEvent.Post event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !(minecraft.screen instanceof AbstractContainerScreen<?> container)) {
            heldTicks = 0;
            return;
        }

        // Never steal the key while a search box or rename field has focus.
        if (container.getFocused() instanceof EditBox) {
            heldTicks = 0;
            return;
        }

        final Slot slot = container.getSlotUnderMouse();
        final GuideScene scene = slot == null ? null : GuideScenes.forItem(slot.getItem());
        if (scene == null || !isForwardDown(minecraft)) {
            heldTicks = 0;
            return;
        }

        if (++heldTicks < HOLD_TICKS) {
            return;
        }
        heldTicks = 0;
        minecraft.setScreen(new GuideScreen(scene, container));
    }

    /**
     * Sneak + use on a block opens the guide instead of toggling the block, so the same
     * gesture works on touch controls where hovering an inventory slot is awkward.
     */
    @SubscribeEvent
    public static void onInteraction(final InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack() || !event.isUseItem()) {
            return;
        }

        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.screen != null) {
            return;
        }
        if (!minecraft.player.isShiftKeyDown()) {
            return;
        }

        final HitResult hit = minecraft.hitResult;
        if (!(hit instanceof BlockHitResult blockHit)) {
            return;
        }

        final GuideScene scene = GuideScenes.forBlock(minecraft.level.getBlockState(blockHit.getBlockPos()).getBlock());
        if (scene == null) {
            return;
        }

        event.setCanceled(true);
        minecraft.setScreen(new GuideScreen(scene, null));
    }

    /** True while the forward key is held, checked both through the mapping and the raw key. */
    private static boolean isForwardDown(final Minecraft minecraft) {
        if (minecraft.options.keyUp.isDown()) {
            return true;
        }
        return GLFW.glfwGetKey(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_W) == GLFW.GLFW_PRESS;
    }
}
