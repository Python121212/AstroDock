package dev.astrodock;

import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3d;

/**
 * Lets TACZ bullets knock AstroDock structures over: the bullet's momentum is applied to the hit
 * body as a Sable impulse, using the same managed-body rules as the assembler punch. This class is
 * only loaded while TACZ is installed, so none of its types are touched otherwise.
 */
final class TaczImpact {
    private TaczImpact() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(TaczImpact::bulletHit);
    }

    private static void bulletHit(final AmmoHitBlockEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        final BlockState state = event.getState();
        if (state.isAir()) {
            return;
        }
        final BlockPos pos = event.getHitResult().getBlockPos();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null
                || !(Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel body)
                || body.isRemoved()) {
            return;
        }
        final BlockPos center = body.getPlot().getCenterBlock();
        if (!PhysicsAssemblerBodies.isManaged(container, body)) {
            final boolean hitAssembler = level.getBlockEntity(pos) instanceof PhysicsAssemblerBlockEntity assembler
                    && assembler.tracks(body.getUniqueId());
            if (!hitAssembler && (!PhysicsAssemblerBlock.isSinglePhysicalBlock(level, body) || !pos.equals(center))) {
                return;
            }
        }
        // The bullet flies in world space; the impulse has to land in the body's local space.
        final Vec3 velocity = event.getAmmo().getDeltaMovement();
        if (velocity.lengthSqr() < 1.0E-6) {
            return;
        }
        final Vec3 localDirection = body.logicalPose().transformNormalInverse(velocity.normalize());
        final Vector3d force = new Vector3d(localDirection.x, localDirection.y, localDirection.z);
        if (force.lengthSquared() < 1.0E-8) {
            return;
        }
        force.normalize();
        force.mul(GunImpactPhysics.strength(body.getMassTracker().getMass()));
        final Vector3d hit = new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        container.physicsSystem().getPipeline().applyImpulse(body, hit, force);
    }
}
