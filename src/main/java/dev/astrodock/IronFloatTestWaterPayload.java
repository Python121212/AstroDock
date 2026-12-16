package dev.astrodock;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Synchronizes Sable's non-networked water occlusion for a tracked iron test hull. */
public record IronFloatTestWaterPayload(UUID subLevelId, int mode, BlockPos center, boolean dry) implements CustomPacketPayload {
    public static final Type<IronFloatTestWaterPayload> TYPE = new Type<>(AstroDock.id("iron_float_water"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IronFloatTestWaterPayload> STREAM_CODEC = StreamCodec.of(
            IronFloatTestWaterPayload::write, IronFloatTestWaterPayload::read);

    public static IronFloatTestWaterPayload clear(final UUID subLevelId) {
        return new IronFloatTestWaterPayload(subLevelId, -1, BlockPos.ZERO, false);
    }

    private static void write(final RegistryFriendlyByteBuf buffer, final IronFloatTestWaterPayload payload) {
        buffer.writeUUID(payload.subLevelId());
        buffer.writeVarInt(payload.mode());
        buffer.writeBlockPos(payload.center());
        buffer.writeBoolean(payload.dry());
    }

    private static IronFloatTestWaterPayload read(final RegistryFriendlyByteBuf buffer) {
        final UUID id = buffer.readUUID();
        final int mode = buffer.readVarInt();
        IronFloatTestShape.waterMode(mode);
        return new IronFloatTestWaterPayload(id, mode, buffer.readBlockPos(), buffer.readBoolean());
    }

    public static void handle(final IronFloatTestWaterPayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> IronFloatTestWater.clientState(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
