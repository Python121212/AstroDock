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
    private static final String CORNER_TIME_KEY = "GlueCornerTime";
    /** A corner that was clicked this long ago is forgotten, so an old selection never traps you. */
    private static final int SELECTION_TIMEOUT = 20 * 120;

    public SuperAdhesiveItem(final Properties properties) {
        super(properties);
    }

    /**
     * First corner of the selection, ignoring how old it is. Used for the outline so the marker is
     * drawn even when the server has already dropped an old selection.
     */
    @Nullable
    public static BlockPos selectedCorner(final ItemStack stack) {
        final CompoundTag tag = customTag(stack);
        return tag.contains(CORNER_KEY) ? BlockPos.of(tag.getLong(CORNER_KEY)) : null;
    }

    /**
     * First corner that is still valid: a corner left over from minutes ago, or one that ended up
     * somewhere far away, is thrown away so the next click simply starts a new selection.
     */
    @Nullable
    private static BlockPos pendingCorner(final ItemStack stack, final Level level, final BlockPos clicked) {
        final CompoundTag tag = customTag(stack);
        if (!tag.contains(CORNER_KEY)) {
            return null;
        }
        final BlockPos corner = BlockPos.of(tag.getLong(CORNER_KEY));
        final long stamp = tag.getLong(CORNER_TIME_KEY);
        final boolean expired = stamp != 0L && Math.abs(level.getGameTime() - stamp) > SELECTION_TIMEOUT;
        final boolean lost = corner.distSqr(clicked) > (MAX_DISTANCE * MAX_DISTANCE) * 4.0;
        if (expired || lost) {
            clearCorner(stack);
            return null;
        }
        return corner;
    }

    private static CompoundTag customTag(final ItemStack stack) {
        final CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    private static void setSelectedCorner(final ItemStack stack, @Nullable final BlockPos pos,
                                          final long gameTime) {
        final CompoundTag tag = customTag(stack);
        if (pos == null) {
            tag.remove(CORNER_KEY);
            tag.remove(CORNER_TIME_KEY);
        } else {
            tag.putLong(CORNER_KEY, pos.asLong());
            tag.putLong(CORNER_TIME_KEY, gameTime);
        }
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static void clearCorner(final ItemStack stack) {
        final CompoundTag tag = customTag(stack);
        tag.remove(CORNER_KEY);
        tag.remove(CORNER_TIME_KEY);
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
            // Sneak-click throws away a selection that was started by mistake, or peels the glue
            // off the block when nothing is selected.
            if (!level.isClientSide) {
                if (selectedCorner(stack) != null) {
                    clearCorner(stack);
                    message(player, "message.astrodock.glue_cancelled");
                } else if (level instanceof ServerLevel serverLevel) {
                    if (GlueData.get(serverLevel).removeContaining(clicked)) {
                        serverLevel.playSound(null, clicked, SoundEvents.SLIME_BLOCK_BREAK,
                                SoundSource.PLAYERS, 0.6F, 1.0F);
                        message(player, "message.astrodock.glue_removed");
                        GlueSync.broadcast(serverLevel);
                    } else {
                        message(player, "message.astrodock.glue_none");
                    }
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

        final BlockPos corner = pendingCorner(stack, level, clicked);
        if (corner == null) {
            setSelectedCorner(stack, clicked.immutable(), level.getGameTime());
            message(player, "message.astrodock.glue_corner");
            return InteractionResult.CONSUME;
        }

        if (corner.equals(clicked)) {
            // Clicking the same block twice throws the selection away instead of gluing one block.
            clearCorner(stack);
            message(player, "message.astrodock.glue_cancelled");
            return InteractionResult.CONSUME;
        }

        if (Math.sqrt(corner.distSqr(clicked)) > MAX_DISTANCE) {
            // Move the anchor here instead of leaving the player stuck on an unreachable corner.
            setSelectedCorner(stack, clicked.immutable(), level.getGameTime());
            message(player, "message.astrodock.glue_too_far",
                    String.format(Locale.ROOT, "%.0f", MAX_DISTANCE));
            return InteractionResult.CONSUME;
        }

        final GlueRegion box = GlueRegion.of(corner, clicked);
        if (box.volume() > MAX_VOLUME) {
            message(player, "message.astrodock.glue_too_big",
                    String.format(Locale.ROOT, "%d", MAX_VOLUME));
            return InteractionResult.CONSUME;
        }

        final GlueData glue = GlueData.get(serverLevel);
        final GlueRegion merged = glue.add(box);
        clearCorner(stack);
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
