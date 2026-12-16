package dev.astrodock;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

public final class IronHandleItem extends BlockItem {
    public IronHandleItem(final Block block, final Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(final ItemStack stack, final TooltipContext context, final List<Component> tooltip,
                                final TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.astrodock.iron_handle.hold").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.iron_handle.move").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.iron_handle.release").withStyle(ChatFormatting.GRAY));
    }
}
