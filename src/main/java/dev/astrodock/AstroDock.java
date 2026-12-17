package dev.astrodock;

import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Unit;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(AstroDock.MOD_ID)
public final class AstroDock {
    public static final String MOD_ID = "astrodock";

    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final DeferredHolder<Block, PhysicsAssemblerBlock> PHYSICS_ASSEMBLER = BLOCKS.register(
            "physics_assembler", () -> new PhysicsAssemblerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()));

    public static final DeferredHolder<Item, BlockItem> PHYSICS_ASSEMBLER_ITEM = ITEMS.register(
            "physics_assembler", () -> new BlockItem(PHYSICS_ASSEMBLER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, SuperGlueItem> SUPER_GLUE = ITEMS.register(
            "super_glue", () -> new SuperGlueItem(new Item.Properties()));

    public static final DeferredHolder<Item, IronFloatTestItem> IRON_FLOAT_TEST = ITEMS.register(
            "iron_float_test", () -> new IronFloatTestItem(new Item.Properties()));

    public static final DeferredHolder<Block, Block> IRON_FLOAT_TEST_BLOCK = BLOCKS.register(
            "iron_float_test_block", () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).noLootTable()));

    public static final DeferredHolder<Block, IronHandleBlock> IRON_HANDLE = BLOCKS.register(
            "iron_handle", () -> new IronHandleBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(2.0F, 6.0F).sound(SoundType.COPPER).noOcclusion().forceSolidOn()));

    public static final DeferredHolder<Item, IronHandleItem> IRON_HANDLE_ITEM = ITEMS.register(
            "iron_handle", () -> new IronHandleItem(IRON_HANDLE.get(), new Item.Properties()));

    public static final DeferredHolder<Block, MechanicalBearingBlock> MECHANICAL_BEARING = BLOCKS.register(
            "mechanical_bearing", () -> new MechanicalBearingBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.METAL)));

    public static final DeferredHolder<Item, MechanicalBearingItem> MECHANICAL_BEARING_ITEM = ITEMS.register(
            "mechanical_bearing", () -> new MechanicalBearingItem(MECHANICAL_BEARING.get(), new Item.Properties()));

    public static final DeferredHolder<Block, RedstoneAccumulatorBlock> REDSTONE_ACCUMULATOR = BLOCKS.register(
            "redstone_accumulator", () -> new RedstoneAccumulatorBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.REPEATER)));

    public static final DeferredHolder<Item, BlockItem> REDSTONE_ACCUMULATOR_ITEM = ITEMS.register(
            "redstone_accumulator", () -> new BlockItem(REDSTONE_ACCUMULATOR.get(), new Item.Properties()));

    public static final DeferredHolder<Block, RedstoneInductorBlock> REDSTONE_INDUCTOR = BLOCKS.register(
            "redstone_inductor", () -> new RedstoneInductorBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.REPEATER)));

    public static final DeferredHolder<Item, BlockItem> REDSTONE_INDUCTOR_ITEM = ITEMS.register(
            "redstone_inductor", () -> new BlockItem(REDSTONE_INDUCTOR.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PhysicsAssemblerBlockEntity>> PHYSICS_ASSEMBLER_ENTITY =
            BLOCK_ENTITY_TYPES.register("physics_assembler", () -> BlockEntityType.Builder.of(
                    PhysicsAssemblerBlockEntity::new, PHYSICS_ASSEMBLER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MechanicalBearingBlockEntity>> MECHANICAL_BEARING_ENTITY =
            BLOCK_ENTITY_TYPES.register("mechanical_bearing", () -> BlockEntityType.Builder.of(
                    MechanicalBearingBlockEntity::new, MECHANICAL_BEARING.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RedstoneAccumulatorBlockEntity>> REDSTONE_ACCUMULATOR_ENTITY =
            BLOCK_ENTITY_TYPES.register("redstone_accumulator", () -> BlockEntityType.Builder.of(
                    RedstoneAccumulatorBlockEntity::new, REDSTONE_ACCUMULATOR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RedstoneInductorBlockEntity>> REDSTONE_INDUCTOR_ENTITY =
            BLOCK_ENTITY_TYPES.register("redstone_inductor", () -> BlockEntityType.Builder.of(
                    RedstoneInductorBlockEntity::new, REDSTONE_INDUCTOR.get()).build(null));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ASTRODOCK_TAB = CREATIVE_TABS.register(
            "astrodock", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.astrodock"))
                    .icon(() -> new ItemStack(PHYSICS_ASSEMBLER_ITEM.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(PHYSICS_ASSEMBLER_ITEM.get());
                        output.accept(SUPER_GLUE.get());
                        output.accept(IRON_HANDLE_ITEM.get());
                        output.accept(MECHANICAL_BEARING_ITEM.get());
                        output.accept(REDSTONE_ACCUMULATOR_ITEM.get());
                        output.accept(REDSTONE_INDUCTOR_ITEM.get());
                        output.accept(IRON_FLOAT_TEST.get());
                    })
                    .build());

    public static final SubLevelLoadingTicketType<Unit> ASSEMBLER_TICKET =
            SubLevelLoadingTicketType.create(id("physics_assembler"), Unit.CODEC);

    public AstroDock(final IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITY_TYPES.register(modBus);
        CREATIVE_TABS.register(modBus);
        modBus.addListener(this::addCreativeTabItems);
        modBus.addListener(AssemblerTogglePayload::register);
        PhysicsAssemblerBodies.register();
        SuperGlueItem.register();
        IronHandleInteraction.register();
        MechanicalBearing.register();
        if (ModList.get().isLoaded("tacz")) {
            TaczImpact.register();
        }
    }

    public static ResourceLocation id(final String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private void addCreativeTabItems(final BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
            event.accept(PHYSICS_ASSEMBLER_ITEM.get());
            event.accept(IRON_HANDLE_ITEM.get());
            event.accept(MECHANICAL_BEARING_ITEM.get());
        }
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(IRON_HANDLE_ITEM.get());
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(SUPER_GLUE.get());
            event.accept(IRON_FLOAT_TEST.get());
        }
    }
}
