package dev.astrodock.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.astrodock.glue.GlueData;
import dev.astrodock.glue.GlueRegion;
import dev.astrodock.net.GlueSync;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * {@code /astrodock glue list|clear}: shows how many boxes are glued in this dimension and can
 * throw them all away again, which is the quickest way to clean up a selection that went wrong.
 */
public class GlueCommand {
    @SubscribeEvent
    public void onRegisterCommands(final RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("astrodock")
                .then(Commands.literal("glue")
                        .then(Commands.literal("list").executes(context -> list(context.getSource())))
                        .then(Commands.literal("clear")
                                .requires(source -> source.hasPermission(2))
                                .executes(context -> clear(context.getSource()))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 256))
                                        .executes(context -> clearNear(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "radius")))))));
    }

    private static int list(final CommandSourceStack source) {
        final ServerLevel level = source.getLevel();
        final int count = GlueData.get(level).regions().size();
        source.sendSuccess(() -> Component.translatable("command.astrodock.glue_list", count), false);
        final var player = source.getPlayer();
        final GlueRegion near = player == null ? null
                : GlueData.get(level).regionContaining(player.blockPosition());
        if (near != null) {
            source.sendSuccess(() -> Component.translatable("command.astrodock.glue_here",
                    near.min().toShortString(), near.max().toShortString(), near.volume()), false);
        }
        return count;
    }

    private static int clear(final CommandSourceStack source) {
        final ServerLevel level = source.getLevel();
        final int count = GlueData.get(level).regions().size();
        GlueData.get(level).clear();
        GlueSync.broadcast(level);
        source.sendSuccess(() -> Component.translatable("command.astrodock.glue_cleared", count), true);
        return count;
    }

    private static int clearNear(final CommandSourceStack source, final int radius) {
        final ServerLevel level = source.getLevel();
        final var player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        final var origin = player.blockPosition();
        final int removed = GlueData.get(level).removeWithin(origin, radius);
        GlueSync.broadcast(level);
        source.sendSuccess(() -> Component.translatable("command.astrodock.glue_cleared_near", removed, radius),
                true);
        return removed;
    }
}
