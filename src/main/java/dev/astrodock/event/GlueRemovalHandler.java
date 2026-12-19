package dev.astrodock.event;

import dev.astrodock.glue.GlueData;
import dev.astrodock.item.SuperAdhesiveItem;
import dev.astrodock.net.GlueSync;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Left-clicking a block while holding the super adhesive peels the glue off instead of mining it,
 * the same way the Create glue works.
 */
public class GlueRemovalHandler {
    @SubscribeEvent
    public void onLeftClick(final PlayerInteractEvent.LeftClickBlock event) {
        final Player player = event.getEntity();
        if (heldAdhesive(player).isEmpty()) {
            return;
        }

        // The swing targets the glue, so stop it from mining the block on both sides.
        event.setCanceled(true);

        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        final BlockPos pos = event.getPos();
        if (!GlueData.get(serverLevel).removeContaining(pos)) {
            player.displayClientMessage(Component.translatable("message.astrodock.glue_none"), true);
            return;
        }
        serverLevel.playSound(null, pos, SoundEvents.SLIME_BLOCK_BREAK, SoundSource.PLAYERS, 0.6F, 1.0F);
        player.displayClientMessage(Component.translatable("message.astrodock.glue_removed"), true);
        GlueSync.broadcast(serverLevel);
    }

    private static ItemStack heldAdhesive(final Player player) {
        final ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof SuperAdhesiveItem) {
            return main;
        }
        final ItemStack off = player.getOffhandItem();
        return off.getItem() instanceof SuperAdhesiveItem ? off : ItemStack.EMPTY;
    }
}
