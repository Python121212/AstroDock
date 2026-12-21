package com.python121212.astrodock;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import com.python121212.astrodock.block.PhysicsAssemblerBlock;
import com.python121212.astrodock.block.entity.PhysicsAssemblerBlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(AstroDock.MODID)
public class AstroDock {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "astrodock";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    // Create a Deferred Register to hold Blocks which will all be registered under the "astrodock" namespace
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    // Create a Deferred Register to hold Items which will all be registered under the "astrodock" namespace
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    // Create a Deferred Register to hold CreativeModeTabs which will all be registered under the "astrodock" namespace
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);

    // Creates a new Block with the id "astrodock:astrodock_block", combining the namespace and path
    public static final DeferredBlock<Block> ASTRODOCK_BLOCK = BLOCKS.registerSimpleBlock("astrodock_block", BlockBehaviour.Properties.of().mapColor(MapColor.STONE));
    // Creates a new BlockItem with the id "astrodock:astrodock_block", combining the namespace and path
    public static final DeferredItem<BlockItem> ASTRODOCK_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("astrodock_block", ASTRODOCK_BLOCK);

    // Physics Assembler: right-click to assemble the connected blocks in front into a Sable sub-level, right-click again to disassemble
    public static final DeferredBlock<PhysicsAssemblerBlock> PHYSICS_ASSEMBLER = BLOCKS.registerBlock("physics_assembler",
            () -> new PhysicsAssemblerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0F, 4.0F).sound(SoundType.METAL)));
    public static final DeferredItem<BlockItem> PHYSICS_ASSEMBLER_ITEM = ITEMS.registerSimpleBlockItem("physics_assembler", PHYSICS_ASSEMBLER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PhysicsAssemblerBlockEntity>> PHYSICS_ASSEMBLER_TYPE = BLOCK_ENTITY_TYPES.register("physics_assembler",
            () -> BlockEntityType.Builder.of(PhysicsAssemblerBlockEntity::new, PHYSICS_ASSEMBLER.get()).build(null));

    // Creates a new food item with the id "astrodock:astrodock_item", nutrition 1 and saturation 2
    public static final DeferredItem<Item> ASTRODOCK_ITEM = ITEMS.registerSimpleItem("astrodock_item", new Item.Properties().food(new FoodProperties.Builder()
            .alwaysEdible().nutrition(1).saturationModifier(2f).build()));

    // Creates a creative tab with the id "astrodock:astrodock_tab" for the example item, that is placed after the combat tab
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ASTRODOCK_TAB = CREATIVE_MODE_TABS.register("astrodock_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.astrodock")) //The language key for the title of your CreativeModeTab
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> PHYSICS_ASSEMBLER_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(PHYSICS_ASSEMBLER_ITEM.get());
                output.accept(ASTRODOCK_BLOCK_ITEM.get());
                output.accept(ASTRODOCK_ITEM.get());
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public AstroDock(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Register the Deferred Register to the mod event bus so blocks get registered
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so tabs get registered
        CREATIVE_MODE_TABS.register(modEventBus);
        BLOCK_ENTITY_TYPES.register(modEventBus);

        // Register ourselves for server and other game events we are interested in.
        // Note that this is necessary if and only if we want *this* class (AstroDock) to respond directly to events.
        // Do not add this line if there are no @SubscribeEvent-annotated functions in this class, like onServerStarting() below.
        NeoForge.EVENT_BUS.register(this);

        // Register the item to a creative tab
        modEventBus.addListener(this::addCreative);

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Some common setup code
        LOGGER.info("AstroDock common setup");

        if (Config.LOG_DIRT_BLOCK.getAsBoolean()) {
            LOGGER.info("DIRT BLOCK >> {}", BuiltInRegistries.BLOCK.getKey(Blocks.DIRT));
        }

        LOGGER.info("{}{}", Config.MAGIC_NUMBER_INTRODUCTION.get(), Config.MAGIC_NUMBER.getAsInt());

        Config.ITEM_STRINGS.get().forEach((item) -> LOGGER.info("ITEM >> {}", item));
    }

    // Add the AstroDock block item to the building blocks tab
    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(ASTRODOCK_BLOCK_ITEM);
        }
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Do something when the server starts
        LOGGER.info("AstroDock server starting");
    }
}
