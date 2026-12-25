package com.python121212.astrodock.client;

import com.python121212.astrodock.Config;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client-side sky/fog for the altitude-based space environment: as the
 * player climbs from {@code spaceHeight} to {@code vacuumHeight}, the fog
 * (and with it the sky, which is drawn through the FOG_SKY fog setup)
 * fades to black and the fog far plane pulls in, so the bright blue
 * atmosphere gives way to a dark space sky gradually instead of popping.
 */
public final class SpaceSkyClientEvents {
    private SpaceSkyClientEvents() {
    }

    /**
     * 0 at/below {@code spaceHeight}, 1 at/above {@code vacuumHeight},
     * smooth in between. Shared with the celestial renderer for its fade.
     */
    public static float spaceFactor() {
        if (!Config.SPACE_ENABLED.get()) {
            return 0.0F;
        }
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return 0.0F;
        }
        double y = player.getY();
        double space = Config.SPACE_HEIGHT.get();
        double vacuum = Config.VACUUM_HEIGHT.get();
        if (y < space) {
            return 0.0F;
        }
        if (vacuum <= space) {
            return 1.0F;
        }
        double t = (y - space) / (vacuum - space);
        if (t >= 1.0) {
            return 1.0F;
        }
        // Smoothstep so the darkening eases in at both ends of the climb.
        float f = (float) t;
        return f * f * (3.0F - 2.0F * f);
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        float f = spaceFactor();
        if (f <= 0.0F) {
            return;
        }
        float scale = 1.0F - f;
        event.setRed(event.getRed() * scale);
        event.setGreen(event.getGreen() * scale);
        event.setBlue(event.getBlue() * scale);
    }

    public static void onRenderFog(ViewportEvent.RenderFog event) {
        float f = spaceFactor();
        if (f <= 0.0F) {
            return;
        }
        // Pull the fog planes in (down to 5% at full vacuum) so even the
        // zenith, drawn through the sky fog, ends up at the fog color.
        float scale = 1.0F - f * 0.95F;
        event.setFarPlaneDistance(event.getFarPlaneDistance() * scale);
        event.setNearPlaneDistance(event.getNearPlaneDistance() * scale);
        event.setCanceled(true);
    }
}
