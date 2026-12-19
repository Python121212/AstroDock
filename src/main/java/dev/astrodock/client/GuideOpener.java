package dev.astrodock.client;

import dev.astrodock.AstroDock;
import dev.astrodock.client.guide.GuideScene;
import dev.astrodock.client.guide.GuideScenes;
import dev.astrodock.client.guide.GuideScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Opens the AstroDock guide when W is held while hovering one of the mod's items in any inventory. */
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
        if (container.getFocused() != null) {
            heldTicks = 0;
            return;
        }

        final Slot slot = container.getSlotUnderMouse();
        final GuideScene scene = slot == null ? null : GuideScenes.forItem(slot.getItem());
        if (scene == null || !minecraft.options.keyUp.isDown()) {
            heldTicks = 0;
            return;
        }

        if (++heldTicks < HOLD_TICKS) {
            return;
        }
        heldTicks = 0;
        minecraft.setScreen(new GuideScreen(scene, container));
    }
}
