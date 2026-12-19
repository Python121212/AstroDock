package dev.astrodock.client;

import dev.astrodock.AstroDock;
import dev.astrodock.block.CoilBlockEntity;
import dev.astrodock.block.HandleBlock;
import dev.astrodock.block.MagnetBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.List;
import java.util.Locale;

/**
 * While the Mechanical Goggles are worn, the block under the crosshair reports its numbers above
 * the hotbar. This replaces the old right-click readout on the coil.
 */
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public final class GogglesHud {
    private static final int TEXT_COLOR = 0xFF9BE7FF;
    private static final int LINE_HEIGHT = 11;
    /** Ticks per second, used to turn FE/t into the watts shown to the player. */
    private static final double TICKS_PER_SECOND = 20.0;

    private GogglesHud() {
    }

    @SubscribeEvent
    public static void onRenderGui(final RenderGuiEvent.Post event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (!minecraft.player.getItemBySlot(EquipmentSlot.HEAD).is(AstroDock.MECHANICAL_GOGGLES_ITEM.get())) {
            return;
        }
        if (!(minecraft.hitResult instanceof BlockHitResult blockHit)
                || minecraft.hitResult.getType() != HitResult.Type.BLOCK) {
            return;
        }

        final List<Component> lines = describe(minecraft.level, blockHit.getBlockPos());
        if (lines.isEmpty()) {
            return;
        }

        final GuiGraphics graphics = event.getGuiGraphics();
        int y = graphics.guiHeight() - 72 - (lines.size() - 1) * LINE_HEIGHT;
        for (final Component line : lines) {
            graphics.drawCenteredString(minecraft.font, line, graphics.guiWidth() / 2, y, TEXT_COLOR);
            y += LINE_HEIGHT;
        }
    }

    private static List<Component> describe(final Level level, final BlockPos pos) {
        final BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof CoilBlockEntity coil) {
            return List.of(
                    Component.translatable("hud.astrodock.coil",
                            coil.getTurns(), coil.getField(),
                            String.format(Locale.ROOT, "%.2f", coil.getFlux())),
                    Component.translatable("hud.astrodock.coil_charge",
                            String.format(Locale.ROOT, "%.1f", coil.getEnergyUnits()),
                            coil.getCapacityUnits(),
                            String.format(Locale.ROOT, "%.1f", coil.getGenerationRate()),
                            watts(coil.getGenerationRate())));
        }
        if (blockEntity instanceof MagnetBlockEntity magnet) {
            return List.of(Component.translatable("hud.astrodock.magnet", magnet.getStrength()));
        }
        if (level.getBlockState(pos).getBlock() instanceof HandleBlock) {
            float stored = 0.0F;
            int capacity = 0;
            boolean coilFound = false;
            for (final Direction direction : Direction.values()) {
                if (level.getBlockEntity(pos.relative(direction)) instanceof CoilBlockEntity coil) {
                    coilFound = true;
                    stored += coil.getEnergyUnits();
                    capacity += coil.getCapacityUnits();
                }
            }
            if (!coilFound) {
                return List.of(Component.translatable("hud.astrodock.handle_none"));
            }
            return List.of(
                    Component.translatable("hud.astrodock.handle",
                            String.format(Locale.ROOT, "%.1f", stored), capacity),
                    Component.translatable("hud.astrodock.handle_turn",
                            String.format(Locale.ROOT, "%.0f", HandleBlock.UNITS_PER_CLICK),
                            String.format(Locale.ROOT, "%.0f", HandleBlock.UNITS_PER_ROTATION),
                            String.format(Locale.ROOT, "%.0f",
                                    HandleBlock.UNITS_PER_ROTATION * CoilBlockEntity.CHARGE_PER_UNIT)));
        }
        return List.of();
    }

    /** FE per tick expressed as watts, which is simply FE per second. */
    private static String watts(final double ratePerTick) {
        return String.format(Locale.ROOT, "%,.0f", ratePerTick * TICKS_PER_SECOND);
    }
}
