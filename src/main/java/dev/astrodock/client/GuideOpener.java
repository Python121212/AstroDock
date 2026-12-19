package dev.astrodock.client;

import dev.astrodock.AstroDock;
import dev.astrodock.client.guide.GuideScene;
import dev.astrodock.client.guide.GuideScenes;
import dev.astrodock.client.guide.GuideScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Opens the AstroDock guide screen. Two ways in:
 * <ul>
 *   <li>in a container screen: hover one of the mod's items and press or hold W</li>
 *   <li>{@code /astrodock guide} while looking at a block or holding an item</li>
 * </ul>
 * The W check listens to raw key input instead of the key mapping, because touch launchers
 * inject key events without updating the vanilla key mapping state.
 */
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public final class GuideOpener {
    private static final int HOLD_TICKS = 10;

    private static int heldTicks;
    private static boolean forwardHeld;
    private static int pressCooldown;

    private GuideOpener() {
    }

    /** Raw key input: tapping W over an AstroDock item opens the guide right away. */
    @SubscribeEvent
    public static void onKeyInput(final InputEvent.Key event) {
        if (event.getKey() != GLFW.GLFW_KEY_W) {
            return;
        }
        if (event.getAction() == GLFW.GLFW_RELEASE) {
            forwardHeld = false;
            heldTicks = 0;
            return;
        }
        if (event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }

        forwardHeld = true;
        if (pressCooldown > 0) {
            return;
        }

        final GuideScene scene = hoveredScene();
        if (scene == null) {
            return;
        }
        pressCooldown = 2;
        heldTicks = 0;
        open(scene);
    }

    /** Holding W over an AstroDock item also works, using any key state the launcher updates. */
    @SubscribeEvent
    public static void onClientTick(final ClientTickEvent.Post event) {
        if (pressCooldown > 0) {
            pressCooldown--;
        }

        final GuideScene scene = hoveredScene();
        if (scene == null || !(forwardHeld || isForwardDown())) {
            heldTicks = 0;
            return;
        }

        if (++heldTicks < HOLD_TICKS) {
            return;
        }
        heldTicks = 0;
        open(scene);
    }

    /** The scene for the item under the cursor, when a container screen is open. */
    private static GuideScene hoveredScene() {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !(minecraft.screen instanceof AbstractContainerScreen<?> container)) {
            return null;
        }
        // Never steal the key while a search box or rename field has focus.
        if (container.getFocused() instanceof EditBox) {
            return null;
        }
        final Slot slot = container.getSlotUnderMouse();
        return slot == null ? null : GuideScenes.forItem(slot.getItem());
    }

    private static void open(final GuideScene scene) {
        final Minecraft minecraft = Minecraft.getInstance();
        AstroDock.LOGGER.debug("Opening guide scene {}", scene.id());
        minecraft.setScreen(new GuideScreen(scene, minecraft.screen));
    }

    private static boolean isForwardDown() {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options.keyUp.isDown()) {
            return true;
        }
        return GLFW.glfwGetKey(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_W) == GLFW.GLFW_PRESS;
    }
}
