package com.python121212.astrodock.client;

import org.joml.Vector3f;

import com.python121212.astrodock.Config;
import com.python121212.astrodock.space.SpaceZones;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client-side sky darkening for the layered atmosphere: as the
 * player climbs, the fog colour (which is also what the sky is
 * drawn through) is blended toward black - deep blue in the
 * stratosphere, black in space. Stars and the planets themselves
 * are drawn separately by {@link PlanetRenderer} without fog, so
 * they stay visible above the darkened sky.
 */
public final class SpaceSkyClientEvents {
    private SpaceSkyClientEvents() {
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (mc.level.dimension() != Level.OVERWORLD) {
            return;
        }
        double factor = SpaceZones.skyFactor(mc.player.getY());
        if (factor <= 0.0) {
            return;
        }
        Vector3f original = event.getFogColor();
        float keep = 1.0F - (float) factor;
        event.setFogColor(new Vector3f(
                original.x * keep,
                original.y * keep,
                original.z * keep));
    }
}
