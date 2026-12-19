package dev.astrodock.item;

import dev.astrodock.glue.GlueData;
import dev.astrodock.glue.GlueRegion;
import dev.astrodock.net.GlueSync;
import dev.astrodock.net.GlueSyncPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Super adhesive. Right-click one corner and then the opposite corner to glue a box of blocks;
 * every block inside that box is treated as one object when a physics assembler is pulled, so a
 * build does not fall apart into single blocks. Sneak-right-click cancels a half-made selection and
 * left-clicking a glued block peels the glue off again.
 */
public class SuperAdhesiveItem extends Item {
    /** Biggest box the adhesive accepts, so one selection cannot swallow a whole base. */
    public static final long MAX_VOLUME = 1024L;
    /** Both corners have to be within this many blocks of each other, like the Create glue. */
    public static final double MAX_DISTANCE = 24.0;
    /** Uses before the tube runs out. */
    public static final int USES = 64;

    private static final String CORNER_KEY = "GlueCorner";

    public SuperAdhesiveItem(final Properties properties) {
        super(properties);
    }

    /** First corner of the selection, or {@code null} while none is pending. */
    @Nullable
    public static BlockPos selectedCorner(final ItemStack stack) {
        final CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        final CompoundTag tag = data.copyTag();
        return tag.contains(CORNER_KEY) ? BlockPos.of(tag.getLong(CORNER_KEY)) : null;
    }

    private static void setSelectedCorner(final ItemStack stack, @Nullable final BlockPos pos) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (pos == null) {
            tag.remove(CORNER_KEY);
        } else {
            tag.putLong(CORNER_KEY, pos.asLong());
        }
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    @Override
    public InteractionResult useOn(final UseOnContext context) {
        final Player player = context.getPlayer();
        final Level level = context.getLevel();
        final ItemStack stack = context.getItemInHand();
        final BlockPos clicked = context.getClickedPos();

        if (player == null) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            // Sneak-click throws away a selection that was started by mistake.
            if (!level.isClientSide) {
                final boolean had = selectedCorner(stack) != null;
                setSelectedCorner(stack, null);
                if (had) {
                    message(player, "message.astrodock.glue_cancelled");
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }

        final BlockPos corner = selectedCorner(stack);
        if (corner == null) {
            setSelectedCorner(stack, clicked.immutable());
            message(player, "message.astrodock.glue_corner");
            return InteractionResult.CONSUME;
        }

        if (Math.sqrt(corner.distSqr(clicked)) > MAX_DISTANCE) {
            message(player, "message.astrodock.glue_too_far");
            return InteractionResult.CONSUME;
        }

        final GlueRegion box = GlueRegion.of(corner, clicked);
        if (box.volume() > MAX_VOLUME) {
            message(player, "message.astrodock.glue_too_big", String.valueOf(MAX_VOLUME));
            return InteractionResult.CONSUME;
        }

        if (box.max().getY() <= serverLevel.getMinBuildHeight()
                || box.min().getY() >= serverLevel.getMaxBuildHeight()) {
            message(player, "message.astrodock.glue_too_far");
            return InteractionResult.CONSUME;
        }

        final GlueData glue = GlueData.get(serverLevel);
        final GlueRegion merged = glue.add(box);
        setSelectedCorner(stack, null);
        damageTube(stack, player);
        serverLevel.playSound(null, clicked, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.7F, 1.1F);
        message(player, "message.astrodock.glue_done",
                String.format(Locale.ROOT, "%d", merged.volume()));
        GlueSync.broadcast(serverLevel);
        return InteractionResult.CONSUME;
    }

    @Override
    public void inventoryTick(final ItemStack stack, final Level level, final Entity entity,
                              final int slotId, final boolean isSelected) {
        if (!(level instanceof ServerLevel serverLevel) || !(entity instanceof ServerPlayer player)) {
            return;
        }
        if (!isSelected && slotId != Inventory.SLOT_OFFHAND) {
            return;
        }
        // Keep the outlines up to date while the tube is in a hand; no packets while it is in a bag.
        if (serverLevel.getGameTime() % 20L != 0L) {
            return;
        }
        PacketDistributor.sendToPlayer(player, new GlueSyncPayload(GlueData.get(serverLevel).regions()));
    }

    /** One tube of glue holds {@link #USES} selections. */
    private static void damageTube(final ItemStack stack, final Player player) {
        if (player.getAbilities().instabuild) {
            return;
        }
        if (stack.getDamageValue() + 1 >= stack.getMaxDamage()) {
            stack.shrink(1);
            player.playSound(SoundEvents.ITEM_BREAK, 0.8F, 1.0F);
            message(player, "message.astrodock.glue_empty");
            return;
        }
        stack.setDamageValue(stack.getDamageValue() + 1);
    }

    private static void message(final Player player, final String key, final Object... args) {
        player.displayClientMessage(Component.translatable(key, args), true);
    }

    @Override
    public void appendHoverText(final ItemStack stack, final TooltipContext context,
                                final List<Component> tooltipComponents, final TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.translatable("tooltip.astrodock.super_adhesive")
                .withStyle(ChatFormatting.GRAY));
        final BlockPos corner = selectedCorner(stack);
        if (corner != null) {
            tooltipComponents.add(Component.translatable("tooltip.astrodock.super_adhesive.corner",
                    corner.getX(), corner.getY(), corner.getZ()).withStyle(ChatFormatting.GREEN));
        }
    }
}
