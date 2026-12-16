package dev.astrodock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record AssemblerTogglePayload(BlockPos pos, boolean assemble) implements CustomPacketPayload {
    public static final Type<AssemblerTogglePayload> TYPE = new Type<>(AstroDock.id("assembler_toggle"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AssemblerTogglePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeBlockPos(payload.pos());
                buffer.writeBoolean(payload.assemble());
            },
            buffer -> new AssemblerTogglePayload(buffer.readBlockPos(), buffer.readBoolean()));

    public static void register(final RegisterPayloadHandlersEvent event) {
        event.registrar("7")
                .playToServer(TYPE, STREAM_CODEC, AssemblerTogglePayload::handle)
                .playToServer(AssemblerPunchPayload.TYPE, AssemblerPunchPayload.STREAM_CODEC, AssemblerPunchPayload::handle)
                .playToServer(SuperGlueRemovePayload.TYPE, SuperGlueRemovePayload.STREAM_CODEC, SuperGlueRemovePayload::handle)
                .playToServer(IronHandlePayload.TYPE, IronHandlePayload.STREAM_CODEC, IronHandlePayload::handle)
                .playToClient(AssemblerBodiesPayload.TYPE, AssemblerBodiesPayload.STREAM_CODEC, AssemblerBodiesPayload::handle)
                .playToClient(SuperGlueStatePayload.TYPE, SuperGlueStatePayload.STREAM_CODEC, SuperGlueStatePayload::handle)
                .playToClient(IronFloatTestWaterPayload.TYPE, IronFloatTestWaterPayload.STREAM_CODEC, IronFloatTestWaterPayload::handle)
                .playToClient(IronHandleStatePayload.TYPE, IronHandleStatePayload.STREAM_CODEC, IronHandleStatePayload::handle);
    }

    private static void handle(final AssemblerTogglePayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()) {
                return;
            }
            final ServerLevel level = player.serverLevel();
            final BlockPos pos = payload.pos();
            final Vec3 worldPos = PhysicsAssemblerBlock.worldPosition(level, pos);
            if (!level.isLoaded(pos) || !level.mayInteract(player, BlockPos.containing(worldPos))
                    || player.distanceToSqr(worldPos) > 64.0) {
                return;
            }
            if (!(level.getBlockState(pos).getBlock() instanceof PhysicsAssemblerBlock)
                    || !(level.getBlockEntity(pos) instanceof PhysicsAssemblerBlockEntity assembler)) {
                return;
            }
            final PhysicsAssemblerBlockEntity.Result result = assembler.toggle(level, payload.assemble());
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
