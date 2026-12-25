package com.python121212.astrodock.client;

import com.python121212.astrodock.Config;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer.FogMode;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client-side sky for the layered altitude-based atmosphere:
 *
 * <ul>
 *   <li>below {@code troposphereHeight}: normal sky</li>
 *   <li>{@code troposphereHeight} → {@code stratosphereHeight}: the sky
 *       deepens from normal blue to a rich blue</li>
 *   <li>→ {@code mesosphereHeight}: ultramarine to deep indigo</li>
 *   <li>→ {@code thermosphereHeight}: the sky blackens, stars appear</li>
 *   <li>→ {@code spaceHeight}: near-space, then pitch black at full space</li>
 * </ul>
 *
 * <p>The darkness is applied by scaling the fog color (the sky is drawn
 * through the fog), and - only for {@link FogMode#FOG_SKY} - by pulling
 * the sky fog planes in so even the zenith ends up at the fog color.
 * Terrain, entity and hand fog are deliberately left untouched so
 * nearby players, dropped items and the held item never disappear.</p>
 */
public final class SpaceSkyClientEvents {
    private SpaceSkyClientEvents() {
    }

    /**
     * Sky darkness factor: 0 below {@code troposphereHeight}, 1 at/above
     * {@code spaceHeight}, eased through each atmosphere layer.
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
        double h0 = Config.TROPOSPHERE_HEIGHT.get();
        double h1 = Config.STRATOSPHERE_HEIGHT.get();
        double h2 = Config.MESOSPHERE_HEIGHT.get();
        double h3 = Config.THERMOSPHERE_HEIGHT.get();
        double h4 = Config.SPACE_HEIGHT.get();
        if (y < h0) {
            return 0.0F;
        }
        if (y >= h4) {
            return 1.0F;
        }
        if (y < h1) {
            return segment(y, h0, h1, 0.00F, 0.30F);
        }
        if (y < h2) {
            return segment(y, h1, h2, 0.30F, 0.65F);
        }
        if (y < h3) {
            return segment(y, h2, h3, 0.65F, 0.90F);
        }
        return segment(y, h3, h4, 0.90F, 1.00F);
    }

    /**
     * Fade for celestial bodies (stars and the Earth): 0 at
     * {@code mesosphereHeight}, 1 at {@code spaceHeight}.
     */
    public static float celestialFactor() {
        if (!Config.SPACE_ENABLED.get()) {
            return 0.0F;
        }
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return 0.0F;
        }
        return segment(player.getY(),
                Config.MESOSPHERE_HEIGHT.get(), Config.SPACE_HEIGHT.get(), 0.0F, 1.0F);
    }

    /** Smoothstep from {@code valueFrom} to {@code valueTo} over [{@code from}, {@code to}]. */
    private static float segment(double y, double from, double to, float valueFrom, float valueTo) {
        if (to <= from) {
            return y >= to ? valueTo : valueFrom;
        }
        double t = (y - from) / (to - from);
        if (t <= 0.0) {
            return valueFrom;
        }
        if (t >= 1.0) {
            return valueTo;
        }
        float s = (float) (t * t * (3.0 - 2.0 * t));
        return valueFrom + (valueTo - valueFrom) * s;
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
        // Only the sky fog is pulled in. Terrain, entity and hand fog
        // stay vanilla: otherwise everything a few blocks away (other
        // players, dropped items, the held item, oneself in F5) would be
        // swallowed by the black fog in space.
        if (event.getMode() != FogMode.FOG_SKY) {
            return;
        }
        float f = spaceFactor();
        if (f <= 0.0F) {
            return;
        }
        // Pull the sky fog planes in (down to 5% at full space) so even
        // the zenith, drawn through the sky fog, ends up at the fog color.
        float scale = 1.0F - f * 0.95F;
        event.setFarPlaneDistance(event.getFarPlaneDistance() * scale);
        event.setNearPlaneDistance(event.getNearPlaneDistance() * scale);
        event.setCanceled(true);
    }
}
