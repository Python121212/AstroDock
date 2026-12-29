package com.python121212.astrodock;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import com.python121212.astrodock.block.NozzleBlock;
import com.python121212.astrodock.block.PhysicsAssemblerBlock;
import com.python121212.astrodock.block.ThrusterBlock;
import com.python121212.astrodock.block.entity.PhysicsAssemblerBlockEntity;
import com.python121212.astrodock.block.entity.ThrusterBlockEntity;
import com.python121212.astrodock.glue.GlueData;
import com.python121212.astrodock.integration.TaczBulletIntegration;
import com.python121212.astrodock.item.SuperGlueItem;
import com.python121212.astrodock.network.SubLevelHitPackets;
import com.python121212.astrodock.physics.FallSoundEvents;
import com.python121212.astrodock.space.SpaceCommands;
import com.python121212.astrodock.space.SpacePhysicsEvents;
import com.python121212.astrodock.space.SubLevelTransition;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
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

    // Physics Assembler (the only block/item of this mod): right-click to physicalize the single block
    // placed at its suction face into a Sable sub-level, right-click again to put it back
    public static final DeferredBlock<PhysicsAssemblerBlock> PHYSICS_ASSEMBLER = BLOCKS.registerBlock("physics_assembler",
            properties -> new PhysicsAssemblerBlock(properties.mapColor(MapColor.METAL).strength(2.0F, 4.0F).sound(SoundType.METAL)));
    public static final DeferredItem<BlockItem> PHYSICS_ASSEMBLER_ITEM = ITEMS.registerSimpleBlockItem("physics_assembler", PHYSICS_ASSEMBLER);
    // Super Glue: 99-use tube that glues an area of blocks into one piece
    public static final DeferredItem<SuperGlueItem> SUPER_GLUE = ITEMS.registerItem("super_glue",
            SuperGlueItem::new, new Item.Properties().durability(99));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PhysicsAssemblerBlockEntity>> PHYSICS_ASSEMBLER_TYPE = BLOCK_ENTITY_TYPES.register("physics_assembler",
            () -> BlockEntityType.Builder.of(PhysicsAssemblerBlockEntity::new, PHYSICS_ASSEMBLER.get()).build(null));
    // Thruster (normal) and Nozzle (big high-output): redstone-powered blocks that push
    // the physicalized structure they belong to along their FACING direction.
    public static final DeferredBlock<ThrusterBlock> THRUSTER = BLOCKS.registerBlock("thruster",
            properties -> new ThrusterBlock(properties.mapColor(MapColor.METAL).strength(3.0F, 6.0F).sound(SoundType.METAL), 6.0));
    public static final DeferredItem<BlockItem> THRUSTER_ITEM = ITEMS.registerSimpleBlockItem("thruster", THRUSTER);
    public static final DeferredBlock<NozzleBlock> NOZZLE = BLOCKS.registerBlock("nozzle",
            properties -> new NozzleBlock(properties.mapColor(MapColor.METAL).strength(4.0F, 8.0F).sound(SoundType.METAL), 24.0));
    public static final DeferredItem<BlockItem> NOZZLE_ITEM = ITEMS.registerSimpleBlockItem("nozzle", NOZZLE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ThrusterBlockEntity>> THRUSTER_TYPE = BLOCK_ENTITY_TYPES.register("thruster",
            () -> BlockEntityType.Builder.of(ThrusterBlockEntity::new, THRUSTER.get(), NOZZLE.get()).build(null));

    // Creates a creative tab with the id "astrodock:astrodock_tab" for the example item, that is placed after the combat tab
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ASTRODOCK_TAB = CREATIVE_MODE_TABS.register("astrodock_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.astrodock")) //The language key for the title of your CreativeModeTab
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> PHYSICS_ASSEMBLER_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(PHYSICS_ASSEMBLER_ITEM.get());
                output.accept(SUPER_GLUE.get());
                output.accept(THRUSTER_ITEM.get());
                output.accept(NOZZLE_ITEM.get());
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public AstroDock(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Punch / hold-break packets for physicalized blocks
        modEventBus.addListener(SubLevelHitPackets::register);

        // Server-side: stop vanilla from instantly breaking physicalized
        // blocks in creative (the packet still reaches the server even
        // when the client cancels the click)
        NeoForge.EVENT_BUS.addListener(SubLevelHitPackets::onLeftClickBlock);

        // Landing/thud sounds whose volume follows speed, tumbling and mass
        NeoForge.EVENT_BUS.addListener(FallSoundEvents::onServerTick);

        // Seamless high-altitude / space gravity reduction (Y = 1,600 .. 10,000+)
        NeoForge.EVENT_BUS.addListener(SpacePhysicsEvents::onLevelTick);

        // Ships queued for a dimension transfer are spawned a few ticks later, once the
        // clients on the other side have finished switching dimensions.
        NeoForge.EVENT_BUS.addListener(SubLevelTransition::onServerTick);

        // /astrodock rescue: repairs plots stolen from parked (unloaded) ships
        NeoForge.EVENT_BUS.addListener(SpaceCommands::onRegisterCommands);

        // Super Glue areas are cached per dimension; drop that cache when
        // the server stops, otherwise a different save opened in the same
        // JVM would inherit the previous world's glue areas.
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> GlueData.clearAll());
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> SubLevelTransition.clearPending());

        // Optional TaCZ integration (official NeoForge 1.21.1). The
        // integration class is only loaded when TaCZ is present, so
        // environments without it pay nothing for the feature.
        if (net.neoforged.fml.ModList.get().isLoaded("tacz")) {
            NeoForge.EVENT_BUS.register(new TaczBulletIntegration());
            LOGGER.info("TaCZ detected: bullet vs physicalized blocks integration enabled");
        }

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

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("AstroDock common setup");
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Do something when the server starts
        LOGGER.info("AstroDock server starting");
    }
}
