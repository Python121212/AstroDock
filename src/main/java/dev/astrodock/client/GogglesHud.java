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
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * While the Mechanical Goggles are worn, the block under the crosshair reports its numbers above
 * the hotbar. This replaces the old right-click readout on the coil.
 */
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public final class GogglesHud {
    private static final int TEXT_COLOR = 0xFF9BE7FF;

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

        final Component line = describe(minecraft.level, blockHit.getBlockPos());
        if (line == null) {
            return;
        }

        final GuiGraphics graphics = event.getGuiGraphics();
        graphics.drawCenteredString(minecraft.font, line, graphics.guiWidth() / 2, graphics.guiHeight() - 72,
                TEXT_COLOR);
    }

    @Nullable
    private static Component describe(final Level level, final BlockPos pos) {
        final BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof CoilBlockEntity coil) {
            return Component.translatable("hud.astrodock.coil",
                    coil.getTurns(),
                    coil.getField(),
                    String.format(Locale.ROOT, "%.2f", coil.getFlux()),
                    String.format(Locale.ROOT, "%.1f", coil.getEnergyUnits()),
                    coil.getCapacityUnits());
        }
        if (blockEntity instanceof MagnetBlockEntity magnet) {
            return Component.translatable("hud.astrodock.magnet", magnet.getStrength());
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
                return Component.translatable("hud.astrodock.handle_none");
            }
            return Component.translatable("hud.astrodock.handle",
                    String.format(Locale.ROOT, "%.1f", stored), capacity);
        }
        return null;
    }
}
