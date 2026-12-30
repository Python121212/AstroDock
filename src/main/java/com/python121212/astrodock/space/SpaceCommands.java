package com.python121212.astrodock.space;

import java.util.Set;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
                .then(Commands.literal("rescue")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> {
                            ServerLevel level = context.getSource().getLevel();
                            int moved = SubLevelTransition.rescueLowPlots(level);
                            context.getSource().sendSuccess(
                                    () -> Component.literal("[AstroDock] " + moved
                                            + " sub-level(s) moved to the high plot region in "
                                            + level.dimension().location()),
                                    true);
                            return moved;
                        }))
                // TEMPORARY debug command: destination link of the dimension-transfer
                // announcement (see SubLevelTransition.announceTransfer). Teleports the
                // executor to arbitrary coordinates in another dimension so a transferred
                // ship can be inspected right after a crossing. Remove together with the
                // announcement once dimension transfers are reliable.
                .then(Commands.literal("goto")
                        .then(Commands.argument("dimension", StringArgumentType.word())
                                .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                                        .then(Commands.argument("y", DoubleArgumentType.doubleArg())
                                                .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                                        .executes(context -> {
                                                            ServerPlayer player = context.getSource().getPlayer();
                                                            ResourceLocation dimensionId = ResourceLocation.tryParse(
                                                                    StringArgumentType.getString(context, "dimension"));
                                                            if (dimensionId == null) {
                                                                context.getSource().sendFailure(
                                                                        Component.literal("[AstroDock] invalid dimension"));
                                                                return 0;
                                                            }
                                                            ServerLevel target = context.getSource().getServer()
                                                                    .getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
                                                            if (target == null) {
                                                                context.getSource().sendFailure(Component.literal(
                                                                        "[AstroDock] unknown dimension: " + dimensionId));
                                                                return 0;
                                                            }
                                                            double x = DoubleArgumentType.getDouble(context, "x");
                                                            double y = DoubleArgumentType.getDouble(context, "y");
                                                            double z = DoubleArgumentType.getDouble(context, "z");
                                                            player.teleportTo(target, x, y, z, Set.of(),
                                                                    player.getYRot(), player.getXRot());
                                                            return 1;
                                                        })))))));
    }
}
