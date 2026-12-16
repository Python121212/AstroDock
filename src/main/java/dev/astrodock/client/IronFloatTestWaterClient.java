package dev.astrodock.client;

import dev.astrodock.IronFloatTestWater;
import dev.astrodock.IronFloatTestWaterPayload;
import dev.ryanhcode.sable.SableClient;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/** Installs Sable's client occlusion once the corresponding sub-level is being tracked. */
public final class IronFloatTestWaterClient {
    private static final Map<UUID, IronFloatTestWaterPayload> DESIRED = new HashMap<>();
    private static final Set<UUID> APPLIED = new HashSet<>();
    private static Level level;

    private IronFloatTestWaterClient() {
    }

    public static void state(final IronFloatTestWaterPayload payload) {
        final Minecraft minecraft = Minecraft.getInstance();
        tick(minecraft);
        if (payload.mode() < 0) {
            DESIRED.remove(payload.subLevelId());
            APPLIED.remove(payload.subLevelId());
            if (minecraft.level != null) {
                IronFloatTestWater.apply(minecraft.level, payload.subLevelId(), -1, null, false);
            }
            return;
        }
        DESIRED.put(payload.subLevelId(), payload);
        tick(minecraft);
    }

    public static void tick(final Minecraft minecraft) {
        if (level != minecraft.level) {
            if (level != null) {
                IronFloatTestWater.clear(level);
            }
            level = minecraft.level;
            DESIRED.clear();
            APPLIED.clear();
        }
        if (level == null) {
            return;
        }
        // A payload can arrive before Sable's first frame for a newly loaded level.
        SableClient.WATER_OCCLUSION_RENDERER.update();
        final SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        final Iterator<Map.Entry<UUID, IronFloatTestWaterPayload>> iterator = DESIRED.entrySet().iterator();
        while (iterator.hasNext()) {
            final Map.Entry<UUID, IronFloatTestWaterPayload> entry = iterator.next();
            final UUID id = entry.getKey();
            final SubLevel body = container.getSubLevel(id);
            if (body == null || body.isRemoved()) {
                if (APPLIED.remove(id)) {
                    IronFloatTestWater.apply(level, id, -1, null, false);
                    iterator.remove();
                }
                continue;
            }
            final IronFloatTestWaterPayload payload = entry.getValue();
            IronFloatTestWater.apply(level, id, payload.mode(), payload.center(), payload.dry());
            APPLIED.add(id);
        }
    }
}
