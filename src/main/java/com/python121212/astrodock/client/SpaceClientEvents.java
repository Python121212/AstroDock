package com.python121212.astrodock.client;

import java.util.Random;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.space.SpaceDimension;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Lightweight, seamless Overworld &lt;-&gt; Space visual bridge.
 *
 * <p>Instead of rendering two full worlds at once (which is heavy on GPU and
 * mobile/Zink devices), both dimensions share the exact same sky, starfield
 * and Earth-sphere projection formula across the boundary, and
 * {@link ReceivingLevelScreen} is suppressed during space transitions.</p>
 */
public final class SpaceClientEvents {
    private static final int STAR_COUNT = 260;
    private static final float[] STAR_X = new float[STAR_COUNT];
    private static final float[] STAR_Y = new float[STAR_COUNT];
    private static final float[] STAR_Z = new float[STAR_COUNT];
    private static final float[] STAR_SIZE = new float[STAR_COUNT];
    private static final float[] STAR_BRIGHT = new float[STAR_COUNT];

    private static final int SPHERE_LAT = 18;
    private static final int SPHERE_LON = 28;

    private static final float EARTH_SKY_DIST = 85.0F;
    private static final float EARTH_BOUNDARY_RADIUS = 32.0F;

    private static long suppressLoadingUntilMs = 0L;

    static {
        Random rng = new Random(0xA5720D0CL);
        for (int i = 0; i < STAR_COUNT; i++) {
            double u = rng.nextDouble() * 2.0 - 1.0;
            double theta = rng.nextDouble() * Math.PI * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - u * u));
            STAR_X[i] = (float) (r * Math.cos(theta) * 115.0);
            STAR_Y[i] = (float) (u * 115.0);
            STAR_Z[i] = (float) (r * Math.sin(theta) * 115.0);
            STAR_SIZE[i] = 0.35F + rng.nextFloat() * 0.45F;
            STAR_BRIGHT[i] = 0.70F + rng.nextFloat() * 0.30F;
        }
    }

    private SpaceClientEvents() {
    }

    /**
     * Suppresses vanilla's {@link ReceivingLevelScreen} when transitioning
     * seamlessly between the Overworld upper atmosphere and {@code astrodock:space}.
     */
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        if (!(event.getNewScreen() instanceof ReceivingLevelScreen)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean nearBoundary = false;
        if (mc.player != null) {
            if (SpaceDimension.isSpace(mc.level)) {
                nearBoundary = true;
            } else if (SpaceDimension.isOverworld(mc.level)
                    && mc.player.getY() >= SpaceDimension.OVERWORLD_ATMO_START_Y) {
                nearBoundary = true;
            }
        }
        if (nearBoundary || now < suppressLoadingUntilMs) {
            suppressLoadingUntilMs = now + 2000L;
            event.setCanceled(true);
        }
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (SpaceDimension.isSpace(mc.level)) {
            event.setRed(0.0F);
            event.setGreen(0.0F);
            event.setBlue(0.0F);
            return;
        }
        if (!SpaceDimension.isOverworld(mc.level)) {
            return;
        }
        double y = event.getCamera().getPosition().y;
        float spaceFactor = SpaceDimension.getOverworldSpaceFactor(y);
        if (spaceFactor <= 0.001F) {
            return;
        }
        event.setRed(Mth.lerp(spaceFactor, event.getRed(), 0.0F));
        event.setGreen(Mth.lerp(spaceFactor, event.getGreen(), 0.0F));
        event.setBlue(Mth.lerp(spaceFactor, event.getBlue(), 0.0F));
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        boolean inSpace = SpaceDimension.isSpace(mc.level);
        if (!inSpace && !SpaceDimension.isOverworld(mc.level)) {
            return;
        }

        Vec3 camPos = event.getCamera().getPosition();
        float skyDarkness = inSpace ? 1.0F : SpaceDimension.getOverworldSpaceFactor(camPos.y);
        float starAlpha = inSpace ? 1.0F : Mth.clamp((skyDarkness - 0.25F) / 0.75F, 0.0F, 1.0F);
        // Fade Earth sphere in on the Overworld side so it matches Space seamlessly at the boundary.
        float earthAlpha = inSpace ? 1.0F : Mth.clamp((skyDarkness - 0.35F) / 0.65F, 0.0F, 1.0F);
        if (skyDarkness <= 0.005F && starAlpha <= 0.005F && earthAlpha <= 0.005F) {
            return;
        }

        Matrix4f baseMat = new Matrix4f(event.getModelViewMatrix());

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        renderSkyBackdrop(baseMat, skyDarkness);

        if (starAlpha > 0.005F) {
            renderStars(baseMat, starAlpha);
        }

        if (earthAlpha > 0.005F) {
            float radius;
            if (inSpace) {
                float altitude = (float) Math.max(0.0, camPos.y - SpaceDimension.SPACE_ENTRY_Y);
                radius = Mth.clamp(EARTH_BOUNDARY_RADIUS - altitude * 0.06F, 12.0F, EARTH_BOUNDARY_RADIUS);
            } else {
                // Smoothly grow into EARTH_BOUNDARY_RADIUS right as we cross into space.
                radius = Mth.lerp(earthAlpha, EARTH_BOUNDARY_RADIUS * 1.15F, EARTH_BOUNDARY_RADIUS);
            }
            renderEarthSphere(baseMat, radius, earthAlpha);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    private static void renderSkyBackdrop(Matrix4f mat, float alpha) {
        float s = 150.0F;
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        // -Y (bottom)
        buffer.addVertex(mat, -s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // +Y (top)
        buffer.addVertex(mat, -s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // -Z
        buffer.addVertex(mat, -s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // +Z
        buffer.addVertex(mat, s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // -X
        buffer.addVertex(mat, -s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // +X
        buffer.addVertex(mat, s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);

        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void renderStars(Matrix4f mat, float alpha) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < STAR_COUNT; i++) {
            float x = STAR_X[i];
            float y = STAR_Y[i];
            float z = STAR_Z[i];
            float s = STAR_SIZE[i];
            float b = STAR_BRIGHT[i];
            float a = alpha * b;
            buffer.addVertex(mat, x - s, y - s, z).setColor(b, b, 1.0F, a);
            buffer.addVertex(mat, x + s, y - s, z).setColor(b, b, 1.0F, a);
            buffer.addVertex(mat, x + s, y + s, z).setColor(b, b, 1.0F, a);
            buffer.addVertex(mat, x - s, y + s, z).setColor(b, b, 1.0F, a);
        }
        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void renderEarthSphere(Matrix4f baseMat, float radius, float alpha) {
        Matrix4f earthMat = new Matrix4f(baseMat).translate(0.0F, -EARTH_SKY_DIST, 0.0F);
        // Soft atmospheric outer glow
        drawAtmosphereHalo(earthMat, radius * 1.14F, alpha * 0.24F);
        // Earth surface with simple procedural ocean / land / cloud variation
        drawEarthSurface(earthMat, radius, alpha);
    }

    private static void drawAtmosphereHalo(Matrix4f mat, float radius, float a) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < SPHERE_LAT; i++) {
            double theta0 = Math.PI * ((double) i / SPHERE_LAT - 0.5);
            double theta1 = Math.PI * ((double) (i + 1) / SPHERE_LAT - 0.5);
            float y0 = (float) Math.sin(theta0) * radius;
            float y1 = (float) Math.sin(theta1) * radius;
            float r0 = (float) Math.cos(theta0) * radius;
            float r1 = (float) Math.cos(theta1) * radius;

            for (int j = 0; j < SPHERE_LON; j++) {
                double phi0 = 2.0 * Math.PI * ((double) j / SPHERE_LON);
                double phi1 = 2.0 * Math.PI * ((double) (j + 1) / SPHERE_LON);
                float c0 = (float) Math.cos(phi0);
                float s0 = (float) Math.sin(phi0);
                float c1 = (float) Math.cos(phi1);
                float s1 = (float) Math.sin(phi1);

                buffer.addVertex(mat, r0 * c0, y0, r0 * s0).setColor(0.38F, 0.72F, 1.0F, a);
                buffer.addVertex(mat, r0 * c1, y0, r0 * s1).setColor(0.38F, 0.72F, 1.0F, a);
                buffer.addVertex(mat, r1 * c1, y1, r1 * s1).setColor(0.38F, 0.72F, 1.0F, a);
                buffer.addVertex(mat, r1 * c0, y1, r1 * s0).setColor(0.38F, 0.72F, 1.0F, a);
            }
        }
        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void drawEarthSurface(Matrix4f mat, float radius, float a) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < SPHERE_LAT; i++) {
            double theta0 = Math.PI * ((double) i / SPHERE_LAT - 0.5);
            double theta1 = Math.PI * ((double) (i + 1) / SPHERE_LAT - 0.5);
            float y0 = (float) Math.sin(theta0) * radius;
            float y1 = (float) Math.sin(theta1) * radius;
            float r0 = (float) Math.cos(theta0) * radius;
            float r1 = (float) Math.cos(theta1) * radius;

            float shade0 = 0.65F + 0.35F * (float) Math.sin(theta0);
            float shade1 = 0.65F + 0.35F * (float) Math.sin(theta1);

            for (int j = 0; j < SPHERE_LON; j++) {
                double phi0 = 2.0 * Math.PI * ((double) j / SPHERE_LON);
                double phi1 = 2.0 * Math.PI * ((double) (j + 1) / SPHERE_LON);
                float c0 = (float) Math.cos(phi0);
                float s0 = (float) Math.sin(phi0);
                float c1 = (float) Math.cos(phi1);
                float s1 = (float) Math.sin(phi1);

                // Simple deterministic land/ocean/cloud pattern (zero textures needed).
                double n = Math.sin(theta0 * 4.5 + phi0 * 3.0) * Math.cos(phi0 * 2.0 - theta0 * 2.5);
                float cr;
                float cg;
                float cb;
                if (n > 0.55) {
                    // Clouds
                    cr = 0.90F;
                    cg = 0.93F;
                    cb = 0.98F;
                } else if (n > 0.15) {
                    // Land
                    cr = 0.18F;
                    cg = 0.56F;
                    cb = 0.28F;
                } else {
                    // Deep ocean
                    cr = 0.08F;
                    cg = 0.34F;
                    cb = 0.80F;
                }

                buffer.addVertex(mat, r0 * c0, y0, r0 * s0).setColor(cr * shade0, cg * shade0, cb * shade0, a);
                buffer.addVertex(mat, r0 * c1, y0, r0 * s1).setColor(cr * shade0, cg * shade0, cb * shade0, a);
                buffer.addVertex(mat, r1 * c1, y1, r1 * s1).setColor(cr * shade1, cg * shade1, cb * shade1, a);
                buffer.addVertex(mat, r1 * c0, y1, r1 * s0).setColor(cr * shade1, cg * shade1, cb * shade1, a);
            }
        }
        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }
}
