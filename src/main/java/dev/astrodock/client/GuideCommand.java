package dev.astrodock.client;

import dev.astrodock.AstroDock;
import dev.astrodock.client.guide.GuideScene;
import dev.astrodock.client.guide.GuideScenes;
import dev.astrodock.client.guide.GuideScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Client side {@code /astrodock guide}: opens the guide for the AstroDock block the player is
 * looking at, or for an AstroDock item in hand. Works on every control scheme.
 */
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public final class GuideCommand {
    private GuideCommand() {
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(final RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("astrodock")
                .then(Commands.literal("guide").executes(context -> openGuide(context.getSource()))));
    }

    private static int openGuide(final CommandSourceStack source) {
        final Player player = source.getPlayer();
        if (player == null) {
            return 0;
        }

        GuideScene scene = null;
        final HitResult hit = player.pick(6.0D, 1.0F, false);
        if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult blockHit && player.level() != null) {
            scene = GuideScenes.forBlock(player.level().getBlockState(blockHit.getBlockPos()).getBlock());
        }
        if (scene == null) {
            scene = GuideScenes.forItem(player.getMainHandItem());
        }
        if (scene == null) {
            scene = GuideScenes.forItem(player.getOffhandItem());
        }
        if (scene == null) {
            source.sendFailure(Component.translatable("message.astrodock.guide_none"));
            return 0;
        }

        final Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new GuideScreen(scene, minecraft.screen));
        return 1;
    }
}
