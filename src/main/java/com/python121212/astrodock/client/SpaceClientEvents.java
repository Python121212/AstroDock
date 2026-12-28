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
import com.python121212.astrodock.space.AtmosphereZone;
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
 * <p>Uses procedural geometry with zero extra textures or particles so it
 * stays fast even on mobile/Zink GPUs. Both dimensions share the same sky,
 * starfield and large Earth sphere across the boundary, and
 * {@link ReceivingLevelScreen} is suppressed during space transitions.</p>
 */
public final class SpaceClientEvents {
    private static final int STAR_COUNT = 260;
    private static final float[] STAR_X = new float[STAR_COUNT];
    private static final float[] STAR_Y = new float[STAR_COUNT];
    private static final float[] STAR_Z = new float[STAR_COUNT];
    private static final float[] STAR_SIZE = new float[STAR_COUNT];
    private static final float[] STAR_BRIGHT = new float[STAR_COUNT];

    private static final int SPHERE_LAT = 22;
    private static final int SPHERE_LON = 32;

    // ~4x larger Earth than before for a dramatic orbital horizon.
    private static final float EARTH_SKY_DIST = 40.0F;
    private static final float EARTH_BOUNDARY_RADIUS = 31.0F;

    private static final double OVERWORLD_EARTH_FADE_START = 300.0;
    private static final double OVERWORLD_EARTH_OPAQUE_Y = 340.0;

    private static long suppressLoadingUntilMs = 0L;

    // Smoothly damped Earth sphere dimensions to eliminate transition-frame pops.
    private static boolean hasSmoothedEarth = false;
    private static float smoothedRadius = EARTH_BOUNDARY_RADIUS;
    private static float smoothedSkyDist = EARTH_SKY_DIST;
    private static String lastDimensionKey = "";
    private static long transitionCooldownUntilMs = 0L;

    // Cached real terrain grid sampled from Overworld surface blocks/map colors.
    private static final int GRID_SIZE = 16;
    private static final int GRID_STEP = 6;
    private static final float[] GRID_R = new float[GRID_SIZE * GRID_SIZE];
    private static final float[] GRID_G = new float[GRID_SIZE * GRID_SIZE];
    private static final float[] GRID_B = new float[GRID_SIZE * GRID_SIZE];
    private static boolean hasTerrainSample = false;
    private static long lastBiomeSampleMs = 0L;
    private static float cachedLandR = 0.25F;
    private static float cachedLandG = 0.62F;
    private static float cachedLandB = 0.24F;

    static {
        Random rng = new Random(0xA5720D0CL);
        for (int i = 0; i < STAR_COUNT; i++) {
            double u = rng.nextDouble() * 2.0 - 1.0;
            double theta = rng.nextDouble() * Math.PI * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - u * u));
            STAR_X[i] = (float) (r * Math.cos(theta) * 50.0);
            STAR_Y[i] = (float) (u * 50.0);
            STAR_Z[i] = (float) (r * Math.sin(theta) * 50.0);
            STAR_SIZE[i] = 0.16F + rng.nextFloat() * 0.22F;
            STAR_BRIGHT[i] = 0.70F + rng.nextFloat() * 0.30F;
        }
    }

    private SpaceClientEvents() {
    }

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
        String dimKey = mc.level.dimension().location().toString();
        long now = System.currentTimeMillis();
        if (!dimKey.equals(lastDimensionKey)) {
            lastDimensionKey = dimKey;
            transitionCooldownUntilMs = now + 1500L;
        }

        float skyDarkness = inSpace ? 1.0F : SpaceDimension.getOverworldSpaceFactor(camPos.y);
        float starAlpha = inSpace ? 1.0F : Mth.clamp((skyDarkness - 0.30F) / 0.70F, 0.0F, 1.0F);
        // Continuous virtual altitude: 0.0 on BOTH sides of the transition boundary!
        double virtualAlt = inSpace
                ? (camPos.y - SpaceDimension.SPACE_ARRIVAL_Y)
                : (camPos.y - SpaceDimension.OVERWORLD_EXIT_Y);

        if (!inSpace && camPos.y <= SpaceDimension.OVERWORLD_EXIT_Y && now >= transitionCooldownUntilMs) {
            sampleOverworldLandColor(mc, camPos);
        }

        float earthAlpha = inSpace ? 1.0F : (float) AtmosphereZone.smooth01(
                camPos.y, OVERWORLD_EARTH_FADE_START, SpaceDimension.OVERWORLD_EXIT_Y - 12.0);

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

        // Darken sky slightly faster once Earth begins appearing so the vanilla moon won't bleed through.
        float backdropAlpha = Mth.clamp(Math.max(skyDarkness, earthAlpha * 0.95F), 0.0F, 1.0F);
        renderSkyBackdrop(baseMat, backdropAlpha);

        if (starAlpha > 0.005F) {
            renderStars(baseMat, starAlpha);
        }

        if (earthAlpha > 0.005F) {
            // Single smooth curve across both dimensions with per-frame damping:
            float targetRadius = Mth.clamp(EARTH_BOUNDARY_RADIUS - (float) virtualAlt * 0.06F, 12.0F, 39.0F);
            float targetSkyDist = Mth.clamp(EARTH_SKY_DIST + (float) virtualAlt * 0.02F, 33.0F, 44.0F);
            if (!hasSmoothedEarth) {
                smoothedRadius = targetRadius;
                smoothedSkyDist = targetSkyDist;
                hasSmoothedEarth = true;
            } else {
                smoothedRadius = Mth.lerp(0.18F, smoothedRadius, targetRadius);
                smoothedSkyDist = Mth.lerp(0.18F, smoothedSkyDist, targetSkyDist);
            }
            renderEarthSphere(baseMat, smoothedSkyDist, smoothedRadius, earthAlpha);
        } else {
            hasSmoothedEarth = false;
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    private static void sampleOverworldLandColor(Minecraft mc, Vec3 camPos) {
        long now = System.currentTimeMillis();
        if (now - lastBiomeSampleMs < 1500L || mc.level == null) {
            return;
        }
        lastBiomeSampleMs = now;
        var level = mc.level;
        int centerX = Mth.floor(camPos.x);
        int centerZ = Mth.floor(camPos.z);
        int half = GRID_SIZE / 2;

        float sumR = 0.0F;
        float sumG = 0.0F;
        float sumB = 0.0F;
        int count = 0;

        for (int gz = 0; gz < GRID_SIZE; gz++) {
            int wz = centerZ + (gz - half) * GRID_STEP;
            for (int gx = 0; gx < GRID_SIZE; gx++) {
                int wx = centerX + (gx - half) * GRID_STEP;
                if (!level.hasChunkAt(new net.minecraft.core.BlockPos(wx, 64, wz))) {
                    continue;
                }
                int wy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
                if (wy < level.getMinBuildHeight()) {
                    continue;
                }
                var pos = new net.minecraft.core.BlockPos(wx, wy, wz);
                var state = level.getBlockState(pos);
                int rgb = state.getMapColor(level, pos).col;
                if (rgb == 0) {
                    continue;
                }
                float r = ((rgb >> 16) & 0xFF) / 255.0F;
                float g = ((rgb >> 8) & 0xFF) / 255.0F;
                float b = (rgb & 0xFF) / 255.0F;
                int idx = gz * GRID_SIZE + gx;
                GRID_R[idx] = r;
                GRID_G[idx] = g;
                GRID_B[idx] = b;
                sumR += r;
                sumG += g;
                sumB += b;
                count++;
            }
        }
        if (count > 0) {
            cachedLandR = sumR / count;
            cachedLandG = sumG / count;
            cachedLandB = sumB / count;
            hasTerrainSample = true;
        }
    }

    private static void renderSkyBackdrop(Matrix4f mat, float alpha) {
        float s = 40.0F;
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

    private static void renderEarthSphere(Matrix4f baseMat, float skyDist, float radius, float alpha) {
        // Tilt the sphere so poles are never directly centered below the player.
        Matrix4f earthMat = new Matrix4f(baseMat)
                .translate(0.0F, -skyDist, 0.0F)
                .rotateX((float) Math.toRadians(68.0))
                .rotateZ((float) Math.toRadians(22.0));

        drawAtmosphereHalo(earthMat, radius * 1.08F, alpha * 0.24F);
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
            float ny0 = (float) Math.sin(theta0);
            float ny1 = (float) Math.sin(theta1);
            float cr0 = (float) Math.cos(theta0);
            float cr1 = (float) Math.cos(theta1);

            float shade0 = 0.68F + 0.32F * ny0;
            float shade1 = 0.68F + 0.32F * ny1;

            for (int j = 0; j < SPHERE_LON; j++) {
                double phi0 = 2.0 * Math.PI * ((double) j / SPHERE_LON);
                double phi1 = 2.0 * Math.PI * ((double) (j + 1) / SPHERE_LON);
                float c0 = (float) Math.cos(phi0);
                float s0 = (float) Math.sin(phi0);
                float c1 = (float) Math.cos(phi1);
                float s1 = (float) Math.sin(phi1);

                // Unit-sphere 3D coordinates (no radial pole pinching).
                float nx = cr0 * c0;
                float nz = cr0 * s0;
                double n = Math.sin(nx * 3.8 + ny0 * 2.1) * Math.cos(nz * 3.4 - ny0 * 2.9)
                        + 0.35 * Math.sin((nx + nz) * 6.0 + ny0 * 4.0);

                float cr;
                float cg;
                float cb;
                if (n > 0.62) {
                    // Clouds
                    cr = 0.90F;
                    cg = 0.93F;
                    cb = 0.98F;
                } else if (n > 0.12) {
                    // Land tinted by the sampled Overworld biome color below the player.
                    cr = cachedLandR;
                    cg = cachedLandG;
                    cb = cachedLandB;
                } else {
                    // Deep ocean
                    cr = 0.08F;
                    cg = 0.34F;
                    cb = 0.80F;
                }

                float r0 = cr0 * radius;
                float r1 = cr1 * radius;
                float y0 = ny0 * radius;
                float y1 = ny1 * radius;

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
