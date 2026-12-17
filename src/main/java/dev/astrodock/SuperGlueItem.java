package dev.astrodock;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** AstroDock's standalone range glue; it does not require Create or a chassis. */
public final class SuperGlueItem extends Item {
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();
    private static final Map<UUID, Attack> ATTACKS = new HashMap<>();
    private static final Set<UUID> HELD = new HashSet<>();
    private static final Map<UUID, SuperGlueStatePayload> LAST = new HashMap<>();
    private static Consumer<SuperGlueStatePayload> clientState = payload -> {};

    public SuperGlueItem(final Properties properties) {
        super(properties.stacksTo(1).durability(99));
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onRightClick);
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onLeftClick);
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onLogout);
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onDimensionChange);
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onPlace);
        NeoForge.EVENT_BUS.addListener(SuperGlueItem::onBreak);
    }

    public static void setClientState(final Consumer<SuperGlueStatePayload> consumer) {
        clientState = consumer;
    }

    static void clientState(final SuperGlueStatePayload payload) {
        clientState.accept(payload);
    }

    public static boolean holdingMain(final Player player) {
        return player.getMainHandItem().getItem() instanceof SuperGlueItem;
    }

    public static InteractionHand activeHand(final Player player) {
        if (holdingMain(player)) {
            return InteractionHand.MAIN_HAND;
        }
        if (player.getMainHandItem().isEmpty() && player.getOffhandItem().getItem() instanceof SuperGlueItem) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    @Override
    public int getEnchantmentValue() {
        return 10;
    }

    @Override
    public void appendHoverText(final ItemStack stack, final TooltipContext context, final List<Component> tooltip,
                                final TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.astrodock.super_glue.select").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.super_glue.remove").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResult useOn(final UseOnContext context) {
        final Player player = context.getPlayer();
        if (player == null || activeHand(player) != context.getHand() || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            click(serverPlayer, context.getClickedPos(), context.getHand());
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(final Level level, final Player player, final InteractionHand hand) {
        final ItemStack stack = player.getItemInHand(hand);
        if (activeHand(player) != hand || !player.isSecondaryUseActive() || player.isSpectator()) {
            return InteractionResultHolder.pass(stack);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            cancel(serverPlayer);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void onRightClick(final PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getEntity().isSpectator()) {
            return;
        }
        final Player player = event.getEntity();
        final InteractionHand hand = activeHand(player);
        if (hand == null) {
            return;
        }
        if (event.getHand() == hand) {
            // Prevent interactive blocks (including the assembler lever) from consuming the glue click.
            event.setUseBlock(TriState.FALSE);
            event.setUseItem(TriState.TRUE);
        } else if (event.getHand() == InteractionHand.MAIN_HAND && hand == InteractionHand.OFF_HAND) {
            // An empty main hand must pass through to the glue in the offhand, even on a chest or assembler.
            event.setUseBlock(TriState.FALSE);
            event.setUseItem(TriState.FALSE);
        }
    }

    private static void click(final ServerPlayer player, final BlockPos clicked, final InteractionHand hand) {
        if (!canReach(player, clicked)) {
            return;
        }
        final ServerLevel level = player.serverLevel();
        final BlockPos pos = clicked.immutable();
        final UUID owner = SuperGlueData.owner(level, pos);
        if (player.isSecondaryUseActive()) {
            cancel(player);
            return;
        }
        final BlockState state = level.getBlockState(pos);
        if (state.isAir() || (!(state.getBlock() instanceof PhysicsAssemblerBlock)
                && !PhysicsAssemblerBlockEntity.isGlueable(level, pos, state))) {
            message(player, "invalid");
            return;
        }
        final Selection selection = selection(player);
        if (selection == null) {
            SELECTIONS.put(player.getUUID(), new Selection(level.dimension(), owner, pos));
            message(player, "first");
            sync(player);
            return;
        }
        if (!selection.owner().equals(owner)) {
            message(player, "different_body");
            sync(player);
            return;
        }
        if (!level.isLoaded(selection.pos()) || level.getBlockState(selection.pos()).isAir()) {
            SELECTIONS.remove(player.getUUID());
            message(player, "missing");
            sync(player);
            return;
        }
        final SuperGlueRegions.Point first = SuperGlueData.point(selection.pos());
        final SuperGlueRegions.Point second = SuperGlueData.point(pos);
        final SuperGlueRegions.Status status = SuperGlueRegions.status(first, second);
        if (status != SuperGlueRegions.Status.VALID) {
            message(player, status == SuperGlueRegions.Status.TOO_FAR ? "too_far" : "too_large");
            sync(player);
            return;
        }
        final SuperGlueRegions.Box box = SuperGlueRegions.Box.between(first, second);
        if (!hasGlueableBlock(level, box)) {
            message(player, "no_blocks");
            sync(player);
            return;
        }
        final SuperGlueData data = SuperGlueData.getOrLoad(level);
        final boolean changed = data.add(owner, box);
        SELECTIONS.remove(player.getUUID());
        if (changed) {
            damage(player, hand);
            sound(level, pos, true);
            message(player, "applied");
            syncNearby(level);
        } else {
            message(player, "already");
        }
        sync(player);
    }

    private static boolean hasGlueableBlock(final ServerLevel level, final SuperGlueRegions.Box box) {
        for (long x = box.minX(); x <= box.maxX(); x++) {
            for (long y = box.minY(); y <= box.maxY(); y++) {
                for (long z = box.minZ(); z <= box.maxZ(); z++) {
                    final BlockPos pos = new BlockPos((int) x, (int) y, (int) z);
                    if (PhysicsAssemblerBlockEntity.isGlueable(level, pos, level.getBlockState(pos))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void cancel(final ServerPlayer player) {
        if (SELECTIONS.remove(player.getUUID()) != null) {
            message(player, "cancelled");
        }
        sync(player);
    }

    static boolean remove(final ServerPlayer player, final BlockPos clicked) {
        if (player.isSpectator() || !player.isAlive() || !canReach(player, clicked)) {
            return false;
        }
        final ServerLevel level = player.serverLevel();
        final BlockPos pos = clicked.immutable();
        if (level.getBlockState(pos).isAir()) {
            return false;
        }
        final UUID owner = SuperGlueData.owner(level, pos);
        if (!SuperGlueData.getOrLoad(level).remove(owner, pos)) {
            return false;
        }
        sound(level, pos, false);
        message(player, "removed");
        syncNearby(level);
        return true;
    }

    private static void onLeftClick(final PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !holdingMain(player)) {
            return;
        }
        final BlockPos pos = event.getPos().immutable();
        final UUID owner = SuperGlueData.owner(player.serverLevel(), pos);
        final Attack previous = ATTACKS.get(player.getUUID());
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.STOP
                || event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.ABORT) {
            if (previous != null && previous.owner().equals(owner) && previous.pos().equals(pos)) {
                ATTACKS.remove(player.getUUID());
                event.setCanceled(true);
            }
            return;
        }
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) {
            return;
        }
        if (previous != null && previous.owner().equals(owner) && previous.pos().equals(pos)) {
            event.setCanceled(true);
            return;
        }
        if (canReach(player, pos) && SuperGlueData.getOrLoad(player.serverLevel()).contains(owner, pos)) {
            event.setCanceled(true);
            ATTACKS.put(player.getUUID(), new Attack(owner, pos));
            remove(player, pos);
        }
    }

    private static void onPlace(final BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getLevel() instanceof ServerLevel level)
                || !(player.getOffhandItem().getItem() instanceof SuperGlueItem) || holdingMain(player)) {
            return;
        }
        final BlockPos pos = event.getPos().immutable();
        final BlockState placed = event.getPlacedBlock();
        final BlockState against = event.getPlacedAgainst();
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> {
            if (event.isCanceled() || !player.isAlive() || !(player.getOffhandItem().getItem() instanceof SuperGlueItem)
                    || !level.getBlockState(pos).equals(placed) || !PhysicsAssemblerBlockEntity.isGlueable(level, pos, placed)) {
                return;
            }
            final UUID owner = SuperGlueData.owner(level, pos);
            final SuperGlueData data = SuperGlueData.getOrLoad(level);
            BlockPos neighbor = null;
            BlockPos matching = null;
            for (final Direction direction : Direction.values()) {
                final BlockPos candidate = pos.relative(direction);
                final BlockState state = level.getBlockState(candidate);
                if (!owner.equals(SuperGlueData.owner(level, candidate))
                        || !PhysicsAssemblerBlockEntity.isGlueable(level, candidate, state)) {
                    continue;
                }
                if (data.contains(owner, candidate)) {
                    neighbor = candidate;
                    break;
                }
                if (matching == null && state.equals(against)) {
                    matching = candidate;
                }
                if (neighbor == null) {
                    neighbor = candidate;
                }
            }
            if (neighbor == null || !data.contains(owner, neighbor)) {
                if (matching != null) {
                    neighbor = matching;
                }
            }
            final SuperGlueRegions.Point point = SuperGlueData.point(pos);
            final SuperGlueRegions.Box box = neighbor == null ? SuperGlueRegions.Box.single(point)
                    : SuperGlueRegions.Box.between(point, SuperGlueData.point(neighbor));
            if (data.add(owner, box)) {
                damage(player, InteractionHand.OFF_HAND);
                syncNearby(level);
            }
        }));
    }

    private static void onBreak(final BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        final BlockPos pos = event.getPos().immutable();
        final UUID owner = SuperGlueData.owner(level, pos);
        if (!SuperGlueData.getOrLoad(level).contains(owner, pos)) {
            return;
        }
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> {
            if (event.isCanceled() || PhysicsAssemblerBlockEntity.isGlueable(level, pos, level.getBlockState(pos))) {
                return;
            }
            if (SuperGlueData.getOrLoad(level).prune(owner, pos,
                    candidate -> PhysicsAssemblerBlockEntity.isGlueable(level, candidate, level.getBlockState(candidate)))) {
                syncNearby(level);
            }
        }));
    }

    private static void onPlayerTick(final PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        final UUID id = player.getUUID();
        final boolean holding = activeHand(player) != null;
        if (holding) {
            if (HELD.add(id)) {
                LAST.remove(id);
                sync(player);
            } else if (player.tickCount % 10 == 0) {
                sync(player);
            }
        } else if (HELD.remove(id)) {
            sync(player);
        }
        if (!holdingMain(player)) {
            ATTACKS.remove(id);
        }
    }

    private static void onLogout(final PlayerEvent.PlayerLoggedOutEvent event) {
        final UUID id = event.getEntity().getUUID();
        SELECTIONS.remove(id);
        ATTACKS.remove(id);
        HELD.remove(id);
        LAST.remove(id);
    }

    private static void onDimensionChange(final PlayerEvent.PlayerChangedDimensionEvent event) {
        final UUID id = event.getEntity().getUUID();
        SELECTIONS.remove(id);
        ATTACKS.remove(id);
        HELD.remove(id);
        LAST.remove(id);
    }

    private static Selection selection(final ServerPlayer player) {
        final Selection selection = SELECTIONS.get(player.getUUID());
        if (selection != null && !selection.dimension().equals(player.serverLevel().dimension())) {
            SELECTIONS.remove(player.getUUID());
            return null;
        }
        return selection;
    }

    static void syncNearby(final ServerLevel level) {
        for (final ServerPlayer player : level.players()) {
            if (activeHand(player) != null) {
                sync(player);
            }
        }
    }

    private static void sync(final ServerPlayer player) {
        final Selection selection = selection(player);
        final List<SuperGlueStatePayload.Outline> outlines = activeHand(player) == null ? List.of()
                : SuperGlueData.getOrLoad(player.serverLevel()).outlines(player);
        final SuperGlueStatePayload payload = new SuperGlueStatePayload(selection == null ? SuperGlueData.WORLD : selection.owner(),
                selection == null ? null : selection.pos(), outlines);
        if (!payload.equals(LAST.put(player.getUUID(), payload))) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    private static void damage(final ServerPlayer player, final InteractionHand hand) {
        final ItemStack stack = player.getItemInHand(hand);
        if (stack.getItem() instanceof SuperGlueItem) {
            final EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
            stack.hurtAndBreak(1, player.serverLevel(), player, item -> player.onEquippedItemBroken(item, slot));
        }
    }

    private static boolean canReach(final ServerPlayer player, final BlockPos pos) {
        if (player.isSpectator() || !player.isAlive()) {
            return false;
        }
        final ServerLevel level = player.serverLevel();
        if (!level.isLoaded(pos)) {
            return false;
        }
        final Vec3 world = PhysicsAssemblerBlock.worldPosition(level, pos);
        final BlockPos worldPos = BlockPos.containing(world);
        return level.getWorldBorder().isWithinBounds(worldPos) && level.mayInteract(player, worldPos)
                && player.distanceToSqr(world) <= 64.0;
    }

    private static void message(final ServerPlayer player, final String suffix) {
        player.displayClientMessage(Component.translatable("message.astrodock.super_glue." + suffix), true);
    }

    private static void sound(final ServerLevel level, final BlockPos pos, final boolean apply) {
        final Vec3 world = PhysicsAssemblerBlock.worldPosition(level, pos);
        level.playSound(null, world.x, world.y, world.z, apply ? SoundEvents.SLIME_BLOCK_PLACE : SoundEvents.SLIME_BLOCK_BREAK,
                SoundSource.PLAYERS, 0.55F, apply ? 1.2F : 0.8F);
    }

    private record Selection(ResourceKey<Level> dimension, UUID owner, BlockPos pos) {}

    private record Attack(UUID owner, BlockPos pos) {}
}
