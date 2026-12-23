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
 * four crossed, translucent planes streaming out of the nozzle, each
 * split into a bright widening core and a tapering tail. Eight quads
 * per block, so a powered thruster costs a single trivial draw no
 * matter how strong the signal is, unlike the old particle version
 * that spawned dozens of live particles every tick.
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
 * and wider than the thruster's.</p>
 */
public class ThrusterFlameRenderer implements BlockEntityRenderer<ThrusterBlockEntity> {
    private static final ResourceLocation FLAME_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/flame_jet.png");
    private static final RenderType FLAME_TYPE = RenderType.entityTranslucent(FLAME_TEXTURE, true);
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
        double width = nozzle ? 0.85 : 0.62;

        // Gentle flicker so the jet feels alive (no per-particle work).
        double phase = level.getGameTime() * 0.35 + partialTick * 0.35
                + blockEntity.getBlockPos().getX() * 0.7
                + blockEntity.getBlockPos().getZ() * 1.3;
        length *= 1.0 + 0.05 * Math.sin(phase);
        width *= 1.0 + 0.04 * Math.sin(phase * 1.7);

        // The nozzle tip sits 20/16 past the block corner along the
        // exhaust axis (-FACING); the jet streams further along it.
        var normal = facing.getNormal();
        Vec3 axis = new Vec3(-normal.getX(), -normal.getY(), -normal.getZ());
        Vec3 mouth = axis.scale(1.25);
        Vec3 ref = Math.abs(axis.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 u = axis.cross(ref).normalize();
        Vec3 v = axis.cross(u).normalize();

        VertexConsumer consumer = bufferSource.getBuffer(FLAME_TYPE);
        Matrix4f matrix = poseStack.last().pose();
        for (int plane = 0; plane < 4; plane++) {
            double angle = plane * Math.PI / 4.0;
            Vec3 dir = u.scale(Math.cos(angle)).add(v.scale(Math.sin(angle))).normalize();
            // Near segment: bright core, widening into a plume.
            emitSegment(consumer, matrix, mouth, axis, dir, 0.0, 0.45 * length, width, width * 1.35, length);
            // Far segment: tapering tail.
            emitSegment(consumer, matrix, mouth, axis, dir, 0.45 * length, length, width * 1.35, width * 0.30, length);
        }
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
        emit(consumer, matrix, aMinus, 0.0F, vFrom, planeNormal);
        emit(consumer, matrix, aPlus, 1.0F, vFrom, planeNormal);
        emit(consumer, matrix, bPlus, 1.0F, vTo, planeNormal);
        emit(consumer, matrix, bMinus, 0.0F, vTo, planeNormal);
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
