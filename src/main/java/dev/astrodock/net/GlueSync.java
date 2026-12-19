package dev.astrodock.net;

import dev.astrodock.glue.GlueData;
import dev.astrodock.glue.GlueRegion;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/** Sends the glued boxes of a level to the players that can see them. */
public final class GlueSync {
    private GlueSync() {
    }

    private static GlueSyncPayload payload(final ServerLevel level) {
        List<GlueRegion> regions = GlueData.get(level).regions();
        if (regions.size() > GlueSyncPayload.MAX_REGIONS) {
            regions = regions.subList(0, GlueSyncPayload.MAX_REGIONS);
        }
        return new GlueSyncPayload(List.copyOf(regions));
    }

    public static void send(final ServerPlayer player) {
        if (player.level() instanceof ServerLevel level) {
            PacketDistributor.sendToPlayer(player, payload(level));
        }
    }

    public static void broadcast(final ServerLevel level) {
        final GlueSyncPayload payload = payload(level);
        for (final ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }
}
