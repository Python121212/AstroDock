package com.python121212.astrodock.space;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * {@code /astrodock rescue}: relocates the loaded ships of the current dimension out of the low
 * plot region that Sable hands out.
 *
 * <p>This repairs saves where a transferred ship took the plot of a parked (unloaded) ship, which
 * makes Sable fail to load the parked ship with {@code Plot already exists}. Move the blocker away
 * and reload the world: the parked ship can be loaded again.</p>
 */
public final class SpaceCommands {
    private SpaceCommands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("astrodock")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("rescue")
                        .executes(context -> {
                            ServerLevel level = context.getSource().getLevel();
                            int moved = SubLevelTransition.rescueLowPlots(level);
                            context.getSource().sendSuccess(
                                    () -> Component.literal("[AstroDock] " + moved
                                            + " sub-level(s) moved to the high plot region in "
                                            + level.dimension().location()),
                                    true);
                            return moved;
                        })));
    }
}
