package dev.astrodock;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import dev.astrodock.block.CoilBlock;
import dev.astrodock.block.CoilBlockEntity;
import dev.astrodock.block.HandleBlock;
import dev.astrodock.block.MagnetBlock;
import dev.astrodock.block.MagnetBlockEntity;
import dev.astrodock.block.MechanicalBearingBlock;
import dev.astrodock.block.MechanicalBearingBlockEntity;
import dev.astrodock.block.PhysicsAssemblerBlock;
import dev.astrodock.commands.GlueCommand;
import dev.astrodock.event.GlueRemovalHandler;
import dev.astrodock.event.PhysicalBlockInteractionSounds;
import dev.astrodock.item.SuperAdhesiveItem;
import dev.astrodock.net.GlueSyncPayload;
import dev.astrodock.item.TooltipArmorItem;
import dev.astrodock.item.TooltipBlockItem;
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
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    // Armor material for the Mechanical Goggles.
    public static final DeferredRegister<ArmorMaterial> ARMOR_MATERIALS =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, MODID);
    // Create a Deferred Register to hold CreativeModeTabs which will all be registered under the "astrodock" namespace
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    // The assembler's lever physicalizes one attached block through Sable.
    public static final DeferredBlock<PhysicsAssemblerBlock> PHYSICS_ASSEMBLER = BLOCKS.register(
            "physics_assembler",
            () -> new PhysicsAssemblerBlock(BlockBehaviour.Properties.of().strength(3.0F).noOcclusion()));
    public static final DeferredItem<BlockItem> PHYSICS_ASSEMBLER_ITEM =
            ITEMS.registerItem("physics_assembler", properties -> new TooltipBlockItem(PHYSICS_ASSEMBLER.get(),
                    properties, "tooltip.astrodock.physics_assembler"));

    public static final DeferredBlock<MechanicalBearingBlock> MECHANICAL_BEARING = BLOCKS.register(
            "mechanical_bearing",
            () -> new MechanicalBearingBlock(BlockBehaviour.Properties.of().strength(3.0F)));
    public static final DeferredItem<BlockItem> MECHANICAL_BEARING_ITEM =
            ITEMS.registerItem("mechanical_bearing", properties -> new TooltipBlockItem(MECHANICAL_BEARING.get(),
                    properties, "tooltip.astrodock.mechanical_bearing"));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MechanicalBearingBlockEntity>>
            MECHANICAL_BEARING_BLOCK_ENTITY = BLOCK_ENTITY_TYPES.register("mechanical_bearing",
                    () -> BlockEntityType.Builder.of(MechanicalBearingBlockEntity::new, MECHANICAL_BEARING.get()).build(null));

    // Permanent magnet; attracts dropped iron items and can be physicalized like the other blocks.
    public static final DeferredBlock<MagnetBlock> MAGNET = BLOCKS.register(
            "magnet",
            () -> new MagnetBlock(BlockBehaviour.Properties.of().strength(3.0F).noOcclusion()));
    public static final DeferredItem<BlockItem> MAGNET_ITEM =
            ITEMS.registerItem("magnet", properties -> new TooltipBlockItem(MAGNET.get(),
                    properties, "tooltip.astrodock.magnet"));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MagnetBlockEntity>>
            MAGNET_BLOCK_ENTITY = BLOCK_ENTITY_TYPES.register("magnet",
                    () -> BlockEntityType.Builder.of(MagnetBlockEntity::new, MAGNET.get()).build(null));

    // Coil; collects charge from nearby magnets and gets stronger with connected coils.
    public static final DeferredBlock<CoilBlock> COIL = BLOCKS.register(
            "coil",
            () -> new CoilBlock(BlockBehaviour.Properties.of().strength(3.0F).noOcclusion()));
    public static final DeferredItem<BlockItem> COIL_ITEM =
            ITEMS.registerItem("coil", properties -> new TooltipBlockItem(COIL.get(),
                    properties, "tooltip.astrodock.coil"));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CoilBlockEntity>>
            COIL_BLOCK_ENTITY = BLOCK_ENTITY_TYPES.register("coil",
                    () -> BlockEntityType.Builder.of(CoilBlockEntity::new, COIL.get()).build(null));

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> MECHANICAL_GOGGLES_MATERIAL =
            ARMOR_MATERIALS.register("mechanical_goggles", () -> new ArmorMaterial(
                    java.util.Map.of(ArmorItem.Type.HELMET, 1),
                    15,
                    SoundEvents.ARMOR_EQUIP_LEATHER,
                    () -> Ingredient.of(Items.COPPER_INGOT),
                    java.util.List.of(new ArmorMaterial.Layer(
                            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "mechanical_goggles"))),
                    0.0F,
                    0.0F));

    // Goggles that read AstroDock blocks in the HUD while worn.
    public static final DeferredItem<ArmorItem> MECHANICAL_GOGGLES_ITEM =
            ITEMS.registerItem("mechanical_goggles", properties -> new TooltipArmorItem(
                    MECHANICAL_GOGGLES_MATERIAL, ArmorItem.Type.HELMET,
                    properties.durability(ArmorItem.Type.HELMET.getDurability(11)),
                    "tooltip.astrodock.mechanical_goggles"));

    // Hand crank; every turn pushes one unit of electricity into the coils that touch it.
    public static final DeferredBlock<HandleBlock> HANDLE = BLOCKS.register(
            "handle",
            () -> new HandleBlock(BlockBehaviour.Properties.of().strength(2.0F)));
    public static final DeferredItem<BlockItem> HANDLE_ITEM =
            ITEMS.registerItem("handle", properties -> new TooltipBlockItem(HANDLE.get(),
                    properties, "tooltip.astrodock.handle"));

    // Super adhesive; glues a box of blocks so the assembler moves them as one body.
    public static final DeferredItem<SuperAdhesiveItem> SUPER_ADHESIVE_ITEM = ITEMS.registerItem(
            "super_adhesive",
            properties -> new SuperAdhesiveItem(properties.durability(SuperAdhesiveItem.USES)));

    // Creates a creative tab with the id "astrodock:astrodock_tab" for the example item, that is placed after the combat tab
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ASTRODOCK_TAB = CREATIVE_MODE_TABS.register("astrodock_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.astrodock")) //The language key for the title of your CreativeModeTab
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> PHYSICS_ASSEMBLER_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(PHYSICS_ASSEMBLER_ITEM.get());
                output.accept(MECHANICAL_BEARING_ITEM.get());
                output.accept(MAGNET_ITEM.get());
                output.accept(COIL_ITEM.get());
                output.accept(HANDLE_ITEM.get());
                output.accept(MECHANICAL_GOGGLES_ITEM.get());
                output.accept(SUPER_ADHESIVE_ITEM.get());
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public AstroDock(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::registerPayloads);

        // Register the Deferred Register to the mod event bus so blocks get registered
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        BLOCK_ENTITY_TYPES.register(modEventBus);
        ARMOR_MATERIALS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so tabs get registered
        CREATIVE_MODE_TABS.register(modEventBus);

        // Register ourselves for server and other game events we are interested in.
        // Note that this is necessary if and only if we want *this* class (AstroDock) to respond directly to events.
        // Do not add this line if there are no @SubscribeEvent-annotated functions in this class, like onServerStarting() below.
        NeoForge.EVENT_BUS.register(this);
        NeoForge.EVENT_BUS.register(new PhysicalBlockInteractionSounds());
        NeoForge.EVENT_BUS.register(new GlueRemovalHandler());
        NeoForge.EVENT_BUS.register(new GlueCommand());

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void registerPayloads(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(GlueSyncPayload.TYPE, GlueSyncPayload.STREAM_CODEC, GlueSyncPayload::handle);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Some common setup code
        LOGGER.info("HELLO FROM COMMON SETUP");

        if (Config.LOG_DIRT_BLOCK.getAsBoolean()) {
            LOGGER.info("DIRT BLOCK >> {}", BuiltInRegistries.BLOCK.getKey(Blocks.DIRT));
        }

        LOGGER.info("{}{}", Config.MAGIC_NUMBER_INTRODUCTION.get(), Config.MAGIC_NUMBER.getAsInt());

        Config.ITEM_STRINGS.get().forEach((item) -> LOGGER.info("ITEM >> {}", item));
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Do something when the server starts
        LOGGER.info("HELLO from server starting");
    }
}
