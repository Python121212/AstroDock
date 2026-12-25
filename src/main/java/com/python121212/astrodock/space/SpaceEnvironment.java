package com.python121212.astrodock.space;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import com.python121212.astrodock.Config;

import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Server-side layered atmosphere / space environment (see
 * {@link SpaceZones} for the height bands):
 *
 * <ul>
 *   <li>Players: gravity is cancelled gradually from Y=4,000 up to
 *       full zero gravity at Y=10,000 by countering the vanilla
 *       gravity velocity before each entity tick. Crossing into a
 *       new zone shows an action-bar message. At Y=10,000+ it is a
 *       vacuum: air supply is held at zero and suffocation-like
 *       damage is applied on the vanilla interval.</li>
 *   <li>Physicalized structures (Sable sub-levels): from Y=4,000 up,
 *       an upward impulse at the centre of mass (world-up converted
 *       into plot space, scaled by mass) gradually cancels gravity,
 *       so ships get lighter and drift freely in space - the air
 *       resistance / atmosphere feel comes from this ramp.</li>
 *   <li>The Moon: players cannot pass through its rendered sphere;
 *       touching it lands them on its surface.</li>
 * </ul>
 *
 * <p>Turning {@code spaceEnabled} off removes the player gravity
 * change and the zone messages again; ships simply stop receiving
 * the counter-gravity impulse (they fall back to normal gravity).</p>
 */
public final class SpaceEnvironment {
    // Vanilla gravity added to a living entity's velocity per tick.
    private static final double VANILLA_GRAVITY_PER_TICK = 0.08;
    private static final double TICK_SECONDS = 0.05;

    private static final Map<UUID, Integer> LAST_ZONE = new HashMap<>();

    private SpaceEnvironment() {
    }

    /** Runs before every entity tick: cancel (part of) player gravity in space. */
    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.isSpectator() || player.getAbilities().flying) {
            return;
        }
        double factor = SpaceZones.gravityFactor(player.getY());
        if (factor <= 0.0) {
            return;
        }
        Vec3 delta = player.getDeltaMovement();
        player.setDeltaMovement(delta.x, delta.y + VANILLA_GRAVITY_PER_TICK * factor, delta.z);
    }

    public static void onServerTickPost(ServerTickEvent.Post event) {
        var server = event.getServer();
        boolean enabled = Config.SPACE_ENABLED.get();

        // --- Players: zone messages, vacuum, Moon surface ---
        Set<UUID> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            seen.add(id);
            if (!enabled) {
                LAST_ZONE.remove(id);
                continue;
            }
            int zone = SpaceZones.zoneAt(player.getY());
            Integer previous = LAST_ZONE.put(id, zone);
            if (previous == null) {
                // First sighting (login / mod already on): remember
                // the zone without spamming a message.
                continue;
            }
            if (zone != previous) {
                player.displayClientMessage(
                        Component.translatable(SpaceZones.messageKey(zone)), true);
            }

            if (player.getY() >= SpaceZones.SPACE_HEIGHT
                    && !player.isCreative() && !player.isSpectator() && player.isAlive()) {
                player.setAirSupply(0);
                if (server.getTickCount() % 20 == 0) {
                    player.hurt(player.damageSources().generic(), 1.0F);
                }
            }

            landOnMoon(player);
        }
        LAST_ZONE.keySet().retainAll(seen);

        if (!enabled) {
            return;
        }

        // --- Sub-levels: gradual counter-gravity at the centre of mass ---
        double counterGravity = Config.SUB_LEVEL_COUNTER_GRAVITY.get();
        if (counterGravity <= 0.0) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension() != Level.OVERWORLD) {
                continue;
            }
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (ServerSubLevel subLevel : container.getAllSubLevels()) {
                double y = subLevel.logicalPose().position().y();
                double factor = SpaceZones.gravityFactor(y);
                if (factor <= 0.0) {
                    continue;
                }
                MassData tracker = subLevel.getMassTracker();
                if (tracker == null) {
                    continue;
                }
                double mass = tracker.getMass();
                if (!(mass > 0.0)) {
                    continue;
                }
                Vector3dc centerOfMass = tracker.getCenterOfMass();
                if (centerOfMass == null) {
                    continue;
                }
                // World-up in plot space, applied at the centre of
                // mass so the impulse counteracts gravity without
                // adding any torque.
                Vector3d localUp = subLevel.logicalPose().transformNormalInverse(
                        new Vector3d(0.0, 1.0, 0.0), new Vector3d());
                Vector3d impulse = localUp.mul(mass * counterGravity * TICK_SECONDS * factor);
                Vector3d localPos = new Vector3d(centerOfMass.x(), centerOfMass.y(), centerOfMass.z());
                container.physicsSystem().getPipeline().applyImpulse(subLevel, localPos, impulse);
            }
        }
    }

    /**
     * The Moon is a rendered sphere (its surface has no blocks), so
     * keep players out of its interior: anyone who would enter is
     * placed on the surface and their velocity toward the centre is
     * removed, which reads as landing on the Moon.
     */
    private static void landOnMoon(ServerPlayer player) {
        if (player.isSpectator()) {
            return;
        }
        Vec3 pos = player.position();
        Vec3 offset = pos.subtract(PlanetPositions.MOON_CENTER);
        double distance = offset.length();
        double radius = PlanetPositions.MOON_RADIUS;
        if (distance >= radius || distance < 1.0E-4) {
            return;
        }
        Vec3 dir = offset.scale(1.0 / distance);
        Vec3 surface = PlanetPositions.MOON_CENTER.add(dir.scale(radius + 0.5));
        player.setPos(surface.x, surface.y, surface.z);
        Vec3 velocity = player.getDeltaMovement();
        double inward = velocity.dot(dir);
        if (inward < 0.0) {
            Vec3 corrected = velocity.subtract(dir.scale(inward));
            player.setDeltaMovement(corrected.x, corrected.y, corrected.z);
        }
    }
}
