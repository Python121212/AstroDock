package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.index.SableAttributes;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.joml.Vector3d;

/** A creative-safe punch for an assembler-managed body or a detached single block. */
public record AssemblerPunchPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<AssemblerPunchPayload> TYPE = new Type<>(AstroDock.id("assembler_punch"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AssemblerPunchPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeBlockPos(payload.pos()),
            buffer -> new AssemblerPunchPayload(buffer.readBlockPos()));

    public static void handle(final AssemblerPunchPayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()) {
                return;
            }
            final ServerLevel level = player.serverLevel();
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            final BlockPos pos = payload.pos();
            if (container == null || !level.isLoaded(pos) || level.getBlockState(pos).isAir()
                    || !(Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel subLevel)
                    || subLevel.isRemoved() || Sable.HELPER.getTrackingSubLevel(player) == subLevel) {
                return;
            }
            final BlockPos center = subLevel.getPlot().getCenterBlock();
            if (level.getBlockState(center).getBlock() instanceof PhysicsAssemblerBlock) {
                if (!(level.getBlockEntity(center) instanceof PhysicsAssemblerBlockEntity assembler)
                        || !assembler.tracks(subLevel.getUniqueId())) {
                    return;
                }
            } else if (!PhysicsAssemblerBlock.isSinglePhysicalBlock(level, subLevel) || !pos.equals(center)) {
                return;
            }
            final Vec3 worldHit = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(pos));
            if (player.distanceToSqr(worldHit) > 64.0 || !level.getWorldBorder().isWithinBounds(BlockPos.containing(worldHit))
                    || !level.mayInteract(player, BlockPos.containing(worldHit))) {
                return;
            }

            final SubLevelPhysicsSystem physics = container.physicsSystem();
            final int cooldown = SableAttributes.PUNCH_COOLDOWN == null ? 0 : SableAttributes.getPushCooldownTicks(player);
            // Sable's normal survival punch uses the same cooldown; only one impulse is applied.
            if (!physics.tryPunch(player.getGameProfile().getId(), cooldown)) {
                return;
            }
            if (cooldown > 0) {
                player.getCooldowns().addCooldown(player.getMainHandItem().getItem(), cooldown);
            }

            Vec3 globalDirection = player.getLookAngle();
            if (globalDirection.y < 0.0) {
                globalDirection = globalDirection.multiply(1.0, SableConfig.SUB_LEVEL_PUNCH_DOWNWARD_STRENGTH_MULTIPLIER.getAsDouble(), 1.0);
            }
            final Vec3 localDirection = subLevel.logicalPose().transformNormalInverse(globalDirection);
            final Vector3d force = new Vector3d(localDirection.x, localDirection.y, localDirection.z);
            if (force.lengthSquared() < 1.0E-8) {
                return;
            }
            force.normalize();
            final double mass = subLevel.getMassTracker().getMass();
            final double attribute = SableAttributes.PUNCH_STRENGTH == null
                    || player.getAttribute(SableAttributes.PUNCH_STRENGTH) == null
                    ? 1.0 : player.getAttribute(SableAttributes.PUNCH_STRENGTH).getValue();
            final double strength = SableConfig.SUB_LEVEL_PUNCH_STRENGTH_MULTIPLIER.getAsDouble()
                    * attribute * Math.min(8.0, Math.max(1.0, mass));
            force.mul(strength);
            final Vector3d hit = new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            physics.getPipeline().applyImpulse(subLevel, hit, force);
            final BlockState state = level.getBlockState(pos);
            final var sound = state.getSoundType(level, pos, player);
            level.playSound(null, worldHit.x, worldHit.y, worldHit.z, sound.getHitSound(), SoundSource.BLOCKS,
                    sound.getVolume() * 0.6F, sound.getPitch() * 0.85F);
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
