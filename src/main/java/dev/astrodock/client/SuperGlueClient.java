package dev.astrodock.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.astrodock.SuperGlueData;
import dev.astrodock.SuperGlueItem;
import dev.astrodock.SuperGlueRegions;
import dev.astrodock.SuperGlueRemovePayload;
import dev.astrodock.SuperGlueStatePayload;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3dc;

/** Client-side range preview and green glue outlines. The server remains authoritative. */
public final class SuperGlueClient {
    private static Level level;
    private static boolean known;
    private static UUID selectionOwner = SuperGlueData.WORLD;
    private static BlockPos selection;
    private static List<SuperGlueStatePayload.Outline> outlines = List.of();
    private static Attack attack;

    private SuperGlueClient() {
    }

    public static void state(final SuperGlueStatePayload payload) {
        known = true;
        selectionOwner = payload.selectionOwner();
        selection = payload.selection() == null ? null : payload.selection().immutable();
        outlines = payload.outlines();
    }

    public static void tick(final Minecraft minecraft) {
        if (level != minecraft.level) {
            level = minecraft.level;
            clear();
        }
        if (minecraft.player == null || SuperGlueItem.activeHand(minecraft.player) == null) {
            known = false;
            outlines = List.of();
        }
        if (minecraft.player == null || !SuperGlueItem.holdingMain(minecraft.player) || !minecraft.options.keyAttack.isDown()) {
            attack = null;
        } else if (attack != null && (!(minecraft.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(attack.pos()))) {
            attack = null;
        }
    }

    public static void releaseAttack() {
        attack = null;
    }

    public static boolean handlesAttack(final Minecraft minecraft, final BlockPos pos) {
        if (minecraft.player == null || minecraft.level == null || !SuperGlueItem.holdingMain(minecraft.player)) {
            return false;
        }
        final UUID owner = SuperGlueData.owner(minecraft.level, pos);
        if (attack != null && attack.owner().equals(owner) && attack.pos().equals(pos)) {
            return true;
        }
        return !known || glued(owner, pos);
    }

    public static void attack(final Minecraft minecraft, final BlockPos pos) {
        if (minecraft.level == null || minecraft.getConnection() == null) {
            return;
        }
        final UUID owner = SuperGlueData.owner(minecraft.level, pos);
        if (attack != null && attack.owner().equals(owner) && attack.pos().equals(pos)) {
            return;
        }
        attack = new Attack(owner, pos.immutable());
        PacketDistributor.sendToServer(new SuperGlueRemovePayload(pos));
    }

    private static boolean glued(final UUID owner, final BlockPos pos) {
        final SuperGlueRegions.Point point = SuperGlueData.point(pos);
        for (final SuperGlueStatePayload.Outline outline : outlines) {
            if (outline.owner().equals(owner) && outline.box().contains(point)) {
                return true;
            }
        }
        return false;
    }

    private static void clear() {
        known = false;
        selectionOwner = SuperGlueData.WORLD;
        selection = null;
        outlines = List.of();
        attack = null;
    }

    public static void render(final RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || SuperGlueItem.activeHand(minecraft.player) == null) {
            return;
        }
        final PoseStack stack = event.getPoseStack();
        final Vec3 camera = event.getCamera().getPosition();
        final VertexConsumer consumer = minecraft.renderBuffers().bufferSource().getBuffer(RenderType.lines());
        for (final SuperGlueStatePayload.Outline outline : outlines) {
            draw(minecraft.level, stack, consumer, camera, outline.owner(), outline.box(), 0.30F, 0.93F, 0.35F, 0.78F,
                    event.getPartialTick().getGameTimeDeltaPartialTick(true));
        }
        if (selection != null) {
            SuperGlueRegions.Box box = SuperGlueRegions.Box.between(SuperGlueData.point(selection), SuperGlueData.point(selection));
            SuperGlueRegions.Status status = SuperGlueRegions.Status.VALID;
            if (minecraft.hitResult instanceof BlockHitResult hit && !minecraft.level.getBlockState(hit.getBlockPos()).isAir()
                    && selectionOwner.equals(SuperGlueData.owner(minecraft.level, hit.getBlockPos()))) {
                final SuperGlueRegions.Point end = SuperGlueData.point(hit.getBlockPos());
                status = SuperGlueRegions.status(SuperGlueData.point(selection), end);
                box = SuperGlueRegions.Box.between(SuperGlueData.point(selection), end);
            }
            final boolean valid = status == SuperGlueRegions.Status.VALID;
            draw(minecraft.level, stack, consumer, camera, selectionOwner, box, valid ? 0.35F : 1.0F,
                    valid ? 1.0F : 0.30F, valid ? 0.40F : 0.25F, 1.0F,
                    event.getPartialTick().getGameTimeDeltaPartialTick(true));
        }
        minecraft.renderBuffers().bufferSource().endBatch(RenderType.lines());
    }

    private static void draw(final Level level, final PoseStack stack, final VertexConsumer consumer, final Vec3 camera,
                             final UUID owner, final SuperGlueRegions.Box box, final float red, final float green,
                             final float blue, final float alpha, final float partialTick) {
        stack.pushPose();
        if (owner.equals(SuperGlueData.WORLD)) {
            stack.translate(-camera.x, -camera.y, -camera.z);
        } else {
            final var container = SubLevelContainer.getContainer(level);
            if (container == null) {
                stack.popPose();
                return;
            }
            final SubLevel subLevel = container.getSubLevel(owner);
            if (subLevel == null || subLevel.isRemoved()) {
                stack.popPose();
                return;
            }
            final Pose3dc pose = subLevel instanceof ClientSubLevel client ? client.renderPose(partialTick) : subLevel.logicalPose();
            final Vector3dc position = pose.position();
            final Vector3dc rotationPoint = pose.rotationPoint();
            final Vector3dc scale = pose.scale();
            stack.translate(position.x() - camera.x, position.y() - camera.y, position.z() - camera.z);
            stack.mulPose(new Quaternionf(pose.orientation()));
            stack.scale((float) scale.x(), (float) scale.y(), (float) scale.z());
            stack.translate(-rotationPoint.x(), -rotationPoint.y(), -rotationPoint.z());
        }
        LevelRenderer.renderLineBox(stack, consumer, box.minX() - 0.002, box.minY() - 0.002, box.minZ() - 0.002,
                box.maxX() + 1.002, box.maxY() + 1.002, box.maxZ() + 1.002, red, green, blue, alpha);
        stack.popPose();
    }

    private record Attack(UUID owner, BlockPos pos) {}
}
