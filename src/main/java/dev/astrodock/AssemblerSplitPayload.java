package dev.astrodock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Detaches one block from an assembler-managed physical body. */
public record AssemblerSplitPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<AssemblerSplitPayload> TYPE = new Type<>(AstroDock.id("assembler_split"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AssemblerSplitPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeBlockPos(payload.pos()),
            buffer -> new AssemblerSplitPayload(buffer.readBlockPos()));

    public static void handle(final AssemblerSplitPayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()) {
                return;
            }
            final ServerLevel level = player.serverLevel();
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            final BlockPos pos = payload.pos();
            if (container == null || !level.isLoaded(pos) || level.getBlockState(pos).isAir()
                    || !(Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel subLevel)
                    || subLevel.isRemoved()) {
                return;
            }
            final BlockPos center = subLevel.getPlot().getCenterBlock();
            if (!(level.getBlockEntity(center) instanceof PhysicsAssemblerBlockEntity assembler)
                    || !assembler.tracks(subLevel.getUniqueId())) {
                return;
            }
            final Vec3 worldHit = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(pos));
            if (player.distanceToSqr(worldHit) > 64.0 || !level.getWorldBorder().isWithinBounds(BlockPos.containing(worldHit))
                    || !level.mayInteract(player, BlockPos.containing(worldHit))) {
                return;
            }
            final PhysicsAssemblerBlockEntity.Result result = assembler.split(level, pos);
            if (result.messageKey() != null) {
                player.displayClientMessage(Component.translatable(result.messageKey()), true);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
