package dev.astrodock.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Armor item that lists its usage in the tooltip. */
public class TooltipArmorItem extends ArmorItem {
    private final String[] tooltipKeys;

    public TooltipArmorItem(final Holder<ArmorMaterial> material, final ArmorItem.Type type,
                            final Properties properties, final String... tooltipKeys) {
        super(material, type, properties);
        this.tooltipKeys = tooltipKeys;
    }

    @Override
    public void appendHoverText(final ItemStack stack, final TooltipContext context,
                                final List<Component> tooltipComponents, final TooltipFlag tooltipFlag) {
        for (final String key : this.tooltipKeys) {
            tooltipComponents.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        }
    }
}
