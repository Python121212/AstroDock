package com.python121212.astrodock.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.block.AbstractThrusterBlock;
import com.python121212.astrodock.block.NozzleBlock;
import com.python121212.astrodock.block.entity.ThrusterBlockEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the jet flame as a small fixed mesh instead of particles:
 * six crossed translucent planes streaming out of the nozzle, each
 * split into a widening core, a held plume and a tapering tail, plus
 * a narrower, brighter hot core of four planes inside them. Twenty-six
 * quads per block, so a powered thruster costs a couple of trivial
 * draws no matter how strong the signal is, unlike the old particle
 * version that spawned dozens of live particles every tick.
 *
 * <p>The flame is drawn in block-local coordinates (origin at the
 * block corner). Sable applies the containing sub-level's pose to
 * this {@link PoseStack} before calling the renderer, so the flame
 * follows a physicalized structure exactly like the block model
 * does; for non-physicalized blocks the dispatcher translates by
 * the block position, the same convention.</p>
 *
 * <p>Only drawn while the block has a redstone signal. Length and
 * width grow with signal strength, and the nozzle's jet is longer
 * and wider than the thruster's. Every quad is emitted in both
 * windings because the translucent render type culls back faces;
 * a single winding would make the flame vanish whenever the
 * camera looks at it from the other side.</p>
 */
public class ThrusterFlameRenderer implements BlockEntityRenderer<ThrusterBlockEntity> {
    private static final ResourceLocation FLAME_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/flame_jet.png");
    private static final ResourceLocation FLAME_CORE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/flame_core.png");
    private static final ResourceLocation FLAME_DISC_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/flame_disc.png");
    private static final RenderType FLAME_TYPE = RenderType.entityTranslucent(FLAME_TEXTURE, true);
    private static final RenderType FLAME_CORE_TYPE = RenderType.entityTranslucent(FLAME_CORE_TEXTURE, true);
    private static final RenderType FLAME_DISC_TYPE = RenderType.entityTranslucent(FLAME_DISC_TEXTURE, false);
    // Flames are self-illuminating: ignore block light so the core
    // stays white-hot even in shadow.
    private static final int FULL_BRIGHT = 0xF000F0;

    public ThrusterFlameRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(ThrusterBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Level level = blockEntity.getLevel();
        if (level == null) {
            return;
        }
        BlockState state = blockEntity.getBlockState();
        if (!(state.getBlock() instanceof AbstractThrusterBlock)) {
            return;
        }
        int signal = level.getBestNeighborSignal(blockEntity.getBlockPos());
        if (signal <= 0) {
            return;
        }

        boolean nozzle = state.getBlock() instanceof NozzleBlock;
        Direction facing = state.getValue(AbstractThrusterBlock.FACING);
        double signalFactor = signal / 15.0;

        // Nozzle: 2.1 -> 5.2 blocks. Thruster: 1.3 -> 3.2 blocks.
        double length = (nozzle ? 2.1 : 1.3) + (nozzle ? 3.1 : 1.9) * signalFactor;
        // Base width matches the nozzle tip opening (tip element is
        // 7.8/16 for the nozzle, 5.1/16 for the thruster). A wider
        // base stuck out through the nozzle walls and read as a flat
        // lid floating above the tip.
        double baseWidth = nozzle ? 0.48 : 0.32;

        // Gentle flicker so the jet feels alive (no per-particle work).
        double phase = level.getGameTime() * 0.35 + partialTick * 0.35
                + blockEntity.getBlockPos().getX() * 0.7
                + blockEntity.getBlockPos().getZ() * 1.3;
        length *= 1.0 + 0.06 * Math.sin(phase);
        baseWidth *= 1.0 + 0.06 * Math.sin(phase * 1.7);

        // Start the flame just inside the nozzle tip opening (the
        // tip is at 20/16 past the block centre along the exhaust
        // axis -FACING) so it visibly emerges from the opening,
        // centered on the nozzle instead of starting in mid-air.
        // The local origin is the block corner, so the axis must run
        // through the block centre (0.5, 0.5, 0.5), not the corner.
        var normal = facing.getNormal();
        Vec3 axis = new Vec3(-normal.getX(), -normal.getY(), -normal.getZ());
        Vec3 mouth = new Vec3(0.5, 0.5, 0.5).add(axis.scale(1.22));
        Vec3 ref = Math.abs(axis.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 u = axis.cross(ref).normalize();
        Vec3 v = axis.cross(u).normalize();

        Matrix4f matrix = poseStack.last().pose();
        // Outer plume: six planes, three segments each. The base
        // matches the nozzle opening, then the plume flares out
        // quickly, holds and tapers smoothly.
        VertexConsumer outer = bufferSource.getBuffer(FLAME_TYPE);
        for (int plane = 0; plane < 6; plane++) {
            double angle = plane * Math.PI / 3.0 + 0.05 * Math.sin(phase + plane * 1.3);
            Vec3 dir = u.scale(Math.cos(angle)).add(v.scale(Math.sin(angle))).normalize();
            emitSegment(outer, matrix, mouth, axis, dir, 0.0, 0.25 * length, baseWidth, baseWidth * 1.90, length);
            emitSegment(outer, matrix, mouth, axis, dir, 0.25 * length, 0.60 * length, baseWidth * 1.90, baseWidth * 1.45, length);
            emitSegment(outer, matrix, mouth, axis, dir, 0.60 * length, length, baseWidth * 1.45, baseWidth * 0.30, length);
        }
        // Hot core: four narrower planes, offset by half a step from
        // the outer ones, in a whiter texture. It fills the middle
        // so the jet reads as one solid flame, not a hollow ring.
        double coreWidth = baseWidth * 0.62;
        double coreLength = 0.60 * length;
        VertexConsumer core = bufferSource.getBuffer(FLAME_CORE_TYPE);
        for (int plane = 0; plane < 4; plane++) {
            double angle = plane * Math.PI / 2.0 + Math.PI / 12.0 + 0.05 * Math.sin(phase + plane * 1.3);
            Vec3 dir = u.scale(Math.cos(angle)).add(v.scale(Math.sin(angle))).normalize();
            emitSegment(core, matrix, mouth, axis, dir, 0.0, 0.50 * coreLength, coreWidth, coreWidth * 1.50, coreLength);
            emitSegment(core, matrix, mouth, axis, dir, 0.50 * coreLength, coreLength, coreWidth * 1.50, coreWidth * 0.50, coreLength);
        }
        // Cross-section fins: quads perpendicular to the axis. Every
        // plane above contains the axis, so looking along it (e.g.
        // straight down at a vertical flame) makes them edge-on and
        // the flame vanishes. The fins fill that view with a glowing
        // disc; from the side they are only thin lines.
        VertexConsumer discs = bufferSource.getBuffer(FLAME_DISC_TYPE);
        emitDisc(discs, matrix, mouth, axis, u, v, 0.30 * length, baseWidth * 1.85);
        emitDisc(discs, matrix, mouth, axis, u, v, 0.55 * length, baseWidth * 1.52);
    }

    private static void emitDisc(VertexConsumer consumer, Matrix4f matrix, Vec3 mouth,
                                  Vec3 axis, Vec3 u, Vec3 v, double distance, double halfWidth) {
        Vec3 center = mouth.add(axis.scale(distance));
        Vec3 a = center.add(u.scale(-halfWidth)).add(v.scale(-halfWidth));
        Vec3 b = center.add(u.scale(halfWidth)).add(v.scale(-halfWidth));
        Vec3 c = center.add(u.scale(halfWidth)).add(v.scale(halfWidth));
        Vec3 d = center.add(u.scale(-halfWidth)).add(v.scale(halfWidth));
        // Both windings (back-face culling), radial texture.
        emit(consumer, matrix, a, 0.0F, 0.0F, axis);
        emit(consumer, matrix, b, 1.0F, 0.0F, axis);
        emit(consumer, matrix, c, 1.0F, 1.0F, axis);
        emit(consumer, matrix, d, 0.0F, 1.0F, axis);
        emit(consumer, matrix, a, 0.0F, 0.0F, axis.scale(-1.0));
        emit(consumer, matrix, d, 0.0F, 1.0F, axis.scale(-1.0));
        emit(consumer, matrix, c, 1.0F, 1.0F, axis.scale(-1.0));
        emit(consumer, matrix, b, 1.0F, 0.0F, axis.scale(-1.0));
    }

    private static void emitSegment(VertexConsumer consumer, Matrix4f matrix, Vec3 mouth,
                                     Vec3 axis, Vec3 dir, double from, double to,
                                     double widthFrom, double widthTo, double totalLength) {
        Vec3 aMinus = mouth.add(axis.scale(from)).add(dir.scale(-widthFrom));
        Vec3 aPlus = mouth.add(axis.scale(from)).add(dir.scale(widthFrom));
        Vec3 bPlus = mouth.add(axis.scale(to)).add(dir.scale(widthTo));
        Vec3 bMinus = mouth.add(axis.scale(to)).add(dir.scale(-widthTo));
        Vec3 planeNormal = axis.cross(dir).normalize();
        float vFrom = (float) (from / totalLength);
        float vTo = (float) (to / totalLength);
        // Texture: v=0 (top of image) is the white-hot nozzle end,
        // v=1 (bottom) the transparent tail; u runs across the plane.
        // Emit both windings: the translucent render type culls
        // back faces, so a single winding would vanish whenever the
        // camera looks at the flame from the other side.
        emit(consumer, matrix, aMinus, 0.0F, vFrom, planeNormal);
        emit(consumer, matrix, aPlus, 1.0F, vFrom, planeNormal);
        emit(consumer, matrix, bPlus, 1.0F, vTo, planeNormal);
        emit(consumer, matrix, bMinus, 0.0F, vTo, planeNormal);
        emit(consumer, matrix, aMinus, 0.0F, vFrom, planeNormal.scale(-1.0));
        emit(consumer, matrix, bMinus, 0.0F, vTo, planeNormal.scale(-1.0));
        emit(consumer, matrix, bPlus, 1.0F, vTo, planeNormal.scale(-1.0));
        emit(consumer, matrix, aPlus, 1.0F, vFrom, planeNormal.scale(-1.0));
    }

    private static void emit(VertexConsumer consumer, Matrix4f matrix, Vec3 position,
                             float u, float v, Vec3 normal) {
        consumer.addVertex(matrix, (float) position.x, (float) position.y, (float) position.z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setLight(FULL_BRIGHT)
                .setOverlay(0)
                .setNormal((float) normal.x, (float) normal.y, (float) normal.z);
    }
}
