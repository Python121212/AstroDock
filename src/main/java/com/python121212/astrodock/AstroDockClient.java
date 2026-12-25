package com.python121212.astrodock;

import com.python121212.astrodock.client.CelestialRenderer;
import com.python121212.astrodock.client.GlueClientEvents;
import com.python121212.astrodock.client.PhysicsHitClientEvents;
import com.python121212.astrodock.client.SpaceSkyClientEvents;
import com.python121212.astrodock.client.ThrusterFlameRenderer;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = AstroDock.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public class AstroDockClient {
    public AstroDockClient(ModContainer container) {
        // Allows NeoForge to create a config screen for this mod's configs.
        // The config screen is accessed by going to the Mods screen > clicking on your mod > clicking on config.
        // Do not forget to add translations for your config options to the en_us.json file.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        // Punching / hold-to-break handling for physicalized blocks
        NeoForge.EVENT_BUS.addListener(PhysicsHitClientEvents::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(PhysicsHitClientEvents::onClientTick);

        // Super Glue area selection, outlines and removal
        NeoForge.EVENT_BUS.addListener(GlueClientEvents::onMouseButtonPre);
        NeoForge.EVENT_BUS.addListener(GlueClientEvents::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(GlueClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(GlueClientEvents::onRenderLevel);

        // Space sky: the fog (and with it the sky) fades to black between
        // spaceHeight and vacuumHeight
        NeoForge.EVENT_BUS.addListener(SpaceSkyClientEvents::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(SpaceSkyClientEvents::onRenderFog);

        // Visual Earth below space, drawn in world space
        NeoForge.EVENT_BUS.addListener(CelestialRenderer::onRenderLevelStage);
    }

    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        // Jet flame mesh for both thrusters and nozzles (particle-free).
        event.registerBlockEntityRenderer(AstroDock.THRUSTER_TYPE.get(), ThrusterFlameRenderer::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        // Some client setup code
        AstroDock.LOGGER.info("AstroDock client setup");
        AstroDock.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
}
