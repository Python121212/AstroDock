package com.python121212.astrodock.integration;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.block.PhysicsAssemblerBlock;
import com.python121212.astrodock.network.SubLevelHitPackets;

import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.network.packets.tcp.ServerboundPunchSubLevelPacket;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;


/**
 * Optional TaCZ (Timeless and Classics Zero, official NeoForge 1.21.1)
 * integration: bullets can push and eventually break physicalized blocks.
 *
 * <p>This class is only loaded when the {@code tacz} mod is present
 * (guarded in {@link AstroDock}), so environments without TaCZ pay nothing.
 * It deliberately has no compile-time TaCZ dependency: the bullet entity
 * class and its damage method are looked up reflectively, which keeps the
 * build free of external mod repositories and makes the integration even
 * lighter. Only {@code EntityKineticBullet#getDamage(Vec3)} is invoked
 * reflectively (verified against the official 1.21.1 sources); everything
 * else uses vanilla Entity/Projectile APIs.</p>
 *
 * <p>How hits are detected: TaCZ bullets raycast world blocks only, and
 * physicalized blocks live in sub-level plot space, so a bullet would
 * otherwise pass through the rendered body. Instead, at the very start of
 * each bullet's tick (before it moves or discards itself on a world hit),
 * we take its movement segment (position + deltaMovement, the same segment
 * TaCZ raycasts) and transform it into
 * each nearby sub-level's plot space and raycast there with a small voxel
 * traversal over the blocks' collision shapes (plot blocks are real blocks
 * in the level at plot coordinates).
 * The nearest hit wins: it receives a physics impulse scaled by the
 * bullet's damage (same strength curve as punching) and accumulates damage
 * until the block breaks like a hold-break (particles, sound, drops).</p>
 */
public class TaczBulletIntegration {
    // Bullet damage needed per unit of block hardness (destroy speed).
    // Wood (2.0) ~ 60 damage, stone (1.5) ~ 45, dirt (0.5) ~ 15.
    private static final float DAMAGE_PER_HARDNESS = 30.0F;
    // Impulse magnitude relative to a punch of the same body, per damage point.
    private static final double PUSH_PER_DAMAGE = 0.055;
    private static final double PUSH_MIN = 0.10;
    private static final double PUSH_MAX = 1.0;

    // TaCZ's bullet entity class and its public getDamage(Vec3) method,
    // resolved reflectively (this class is only loaded when TaCZ exists).
    //
    // IMPORTANT: resolution is lazy and non-initializing. Resolving with
    // Class.forName(name) during mod construction runs
    // EntityKineticBullet.<clinit> before TaCZ registers its entity type,
    // which fails with "Registry is already frozen" and permanently breaks
    // the class for TaCZ itself (verified in crash log). So we resolve on
    // first use during gameplay, with initialize=false; the class is then
    // already initialized by TaCZ's own registration.
    private static volatile boolean resolved;
    private static Class<?> bulletClass;
    private static Method getDamageMethod;
    private static final float FALLBACK_DAMAGE = 6.0F;

    private static void ensureResolved() {
        if (resolved) {
            return;
        }
        synchronized (TaczBulletIntegration.class) {
            if (resolved) {
                return;
            }
            try {
                bulletClass = Class.forName("com.tacz.guns.entity.EntityKineticBullet", false,
                        TaczBulletIntegration.class.getClassLoader());
                getDamageMethod = bulletClass.getMethod("getDamage", Vec3.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                AstroDock.LOGGER.warn("[astrodock-tacz] EntityKineticBullet not accessible, integration disabled: {}", e.toString());
            }
            resolved = true;
        }
    }

    private static boolean isTaczBullet(Entity entity) {
        ensureResolved();
        return bulletClass != null && bulletClass.isInstance(entity);
    }

    private static float bulletDamage(Entity bullet, Vec3 hitPoint) {
        ensureResolved();
        if (getDamageMethod == null) {
            return FALLBACK_DAMAGE;
        }
        try {
            Object result = getDamageMethod.invoke(bullet, hitPoint);
            return result instanceof Number number ? number.floatValue() : FALLBACK_DAMAGE;
        } catch (ReflectiveOperationException | LinkageError e) {
            return FALLBACK_DAMAGE;
        }
    }

    // Accumulated bullet damage per plot block. The key carries the sub-level
    // id as well as the plot position, so two bodies never share damage
    // counters, and entries of bodies that are gone can be pruned.
    private record DamageKey(UUID subLevel, long pos) {
    }

    private final Map<DamageKey, Float> blockDamage = new HashMap<>();
    private long lastPruneTick;
    // Diagnostics (once per session / sub-level) so hit processing is
    // observable in normal logs without enabling debug logging.
    private boolean trackingLogged;
    private boolean segmentLogged;
    private boolean boundsRejectLogged;
    private boolean raycastMissLogged;
    private final Set<UUID> hitLoggedSubLevels = new HashSet<>();

    private void logTrackingStarted(String via) {
        if (!this.trackingLogged) {
            this.trackingLogged = true;
            AstroDock.LOGGER.info("[astrodock-tacz] tracking bullets (via {})", via);
        }
    }

    /**
     * Processes each bullet's movement segment at the very start of its
     * tick, before the bullet moves (and possibly discards itself on a
     * world hit during that same tick). The segment is the one TaCZ itself
     * raycasts this tick: current position plus deltaMovement. The previous
     * LevelTickEvent.Post approach lost segments whenever the bullet was
     * removed during its own tick (the leave event cleared tracking before
     * the post-tick processing ran), so fast bullets crossing a thin body
     * never produced a hit. Handling bullets here also needs no separate
     * discovery: every live bullet ticks through this event.
     */
    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Pre event) {
        Entity bullet = event.getEntity();
        if (!(bullet.level() instanceof ServerLevel level)) {
            return;
        }
        if (!Config.TACZ_ENABLED.get() || !isTaczBullet(bullet)) {
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        List<ServerSubLevel> subLevels = container.getAllSubLevels();
        if (subLevels.isEmpty()) {
            this.blockDamage.clear();
            return;
        }
        this.pruneDamage(level, subLevels);
        Vec3 delta = bullet.getDeltaMovement();
        if (delta.lengthSqr() < 1.0E-9) {
            return;
        }
        Vec3 start = bullet.position();
        Vec3 end = start.add(delta);
        if (!this.segmentLogged) {
            this.segmentLogged = true;
            AstroDock.LOGGER.info("[astrodock-tacz] diag segment start={} end={} deltaLen={}",
                    start, end, delta.length());
        }
        this.logTrackingStarted("entity tick");
        this.processBullet(level, container, subLevels, bullet, start, end);
    }

    /** Drops damage counters of sub-levels that no longer exist (once per 100 ticks). */
    private void pruneDamage(ServerLevel level, List<ServerSubLevel> subLevels) {
        long now = level.getGameTime();
        if (now - this.lastPruneTick < 100L) {
            return;
        }
        this.lastPruneTick = now;
        Set<UUID> alive = new HashSet<>();
        for (ServerSubLevel subLevel : subLevels) {
            alive.add(subLevel.getUniqueId());
        }
        this.blockDamage.keySet().removeIf(key -> !alive.contains(key.subLevel()));
    }

    private void processBullet(ServerLevel level, ServerSubLevelContainer container,
            List<ServerSubLevel> subLevels, Entity bullet, Vec3 start, Vec3 end) {
        double segMinX = Math.min(start.x, end.x) - 0.5;
        double segMinY = Math.min(start.y, end.y) - 0.5;
        double segMinZ = Math.min(start.z, end.z) - 0.5;
        double segMaxX = Math.max(start.x, end.x) + 0.5;
        double segMaxY = Math.max(start.y, end.y) + 0.5;
        double segMaxZ = Math.max(start.z, end.z) + 0.5;

        ServerSubLevel bestSubLevel = null;
        BlockHitResult bestHit = null;
        Vec3 bestWorldHit = null;
        double bestDistance = Double.MAX_VALUE;

        for (ServerSubLevel subLevel : subLevels) {
            BoundingBox3dc bounds = subLevel.boundingBox();
            if (bounds.maxX() < segMinX || bounds.minX() > segMaxX
                    || bounds.maxY() < segMinY || bounds.minY() > segMaxY
                    || bounds.maxZ() < segMinZ || bounds.minZ() > segMaxZ) {
                if (!this.boundsRejectLogged) {
                    this.boundsRejectLogged = true;
                    AstroDock.LOGGER.info(
                            "[astrodock-tacz] diag bounds-reject seg=({},{},{})-({},{},{}) bounds=({},{},{})-({},{},{})",
                            segMinX, segMinY, segMinZ, segMaxX, segMaxY, segMaxZ,
                            bounds.minX(), bounds.minY(), bounds.minZ(),
                            bounds.maxX(), bounds.maxY(), bounds.maxZ());
                }
                continue;
            }
            Pose3d pose = subLevel.logicalPose();
            Vector3d localStart = pose.transformPositionInverse(new Vector3d(start.x, start.y, start.z));
            Vector3d localEnd = pose.transformPositionInverse(new Vector3d(end.x, end.y, end.z));
            BlockHitResult hit = raycastPlot(level,
                    new Vec3(localStart.x, localStart.y, localStart.z),
                    new Vec3(localEnd.x, localEnd.y, localEnd.z));
            if (hit == null) {
                if (!this.raycastMissLogged) {
                    this.raycastMissLogged = true;
                    AstroDock.LOGGER.info(
                            "[astrodock-tacz] diag raycast-miss localStart={} localEnd={} posePos={} rotPt={}",
                            localStart, localEnd, pose.position(), pose.rotationPoint());
                }
                continue;
            }
            Vec3 worldHit = pose.transformPosition(hit.getLocation());
            double distance = start.distanceTo(worldHit);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestSubLevel = subLevel;
                bestHit = hit;
                bestWorldHit = worldHit;
            }
        }

        if (bestSubLevel == null || bestHit == null) {
            return;
        }

        if (this.hitLoggedSubLevels.add(bestSubLevel.getUniqueId())) {
            AstroDock.LOGGER.info("[astrodock-tacz] first bullet hit processed on sub-level {} at {}",
                    bestSubLevel.getUniqueId(), bestHit.getBlockPos());
        }

        BlockPos plotPos = bestHit.getBlockPos().immutable();
        BlockState state = level.getBlockState(plotPos);
        float damage = Math.max(0.0F, bulletDamage(bullet, bestWorldHit));
        DamageKey damageKey = new DamageKey(bestSubLevel.getUniqueId(), plotPos.asLong());
        if (state.isAir()) {
            this.blockDamage.remove(damageKey);
        } else {
            this.applyPush(level, container, bullet, bestSubLevel, bestHit, damage);
            boolean broke = this.applyDamage(level, container, bullet, bestSubLevel, plotPos, state, damage, damageKey);
            if (!broke) {
                this.playHitFeedback(level, bullet, plotPos, state, bestWorldHit, damage);
            }
        }
        // The block stopped the bullet (explosive ammo does not explode on
        // sub-level bodies for now; the impact damage/push above applies).
        bullet.discard();
    }

    /**
     * Voxel traversal (Amanatides & Woo) of the segment in plot space
     * against block collision shapes. Implemented directly instead of using
     * the vanilla clip context, whose type resolution is ambiguous under
     * ModDevGradle with the Sable companion on the classpath. Returns the
     * first hit (block position + hit point), or null on a miss.
     */
    private static BlockHitResult raycastPlot(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < 1.0E-9) {
            return null;
        }
        Vec3 dir = delta.scale(1.0 / length);
        int x = Mth.floor(from.x);
        int y = Mth.floor(from.y);
        int z = Mth.floor(from.z);
        int stepX = dir.x > 0 ? 1 : -1;
        int stepY = dir.y > 0 ? 1 : -1;
        int stepZ = dir.z > 0 ? 1 : -1;
        double tDeltaX = dir.x != 0.0 ? Math.abs(1.0 / dir.x) : Double.POSITIVE_INFINITY;
        double tDeltaY = dir.y != 0.0 ? Math.abs(1.0 / dir.y) : Double.POSITIVE_INFINITY;
        double tDeltaZ = dir.z != 0.0 ? Math.abs(1.0 / dir.z) : Double.POSITIVE_INFINITY;
        double tMaxX = dir.x > 0 ? (x + 1 - from.x) / dir.x : dir.x < 0 ? (from.x - x) / -dir.x : Double.POSITIVE_INFINITY;
        double tMaxY = dir.y > 0 ? (y + 1 - from.y) / dir.y : dir.y < 0 ? (from.y - y) / -dir.y : Double.POSITIVE_INFINITY;
        double tMaxZ = dir.z > 0 ? (z + 1 - from.z) / dir.z : dir.z < 0 ? (from.z - z) / -dir.z : Double.POSITIVE_INFINITY;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y, z);
        Direction enteredFace = Direction.UP;
        double t = 0.0;
        for (int i = 0; i < 512 && t <= length; i++) {
            BlockState state = level.getBlockState(pos);
            if (!state.isAir()) {
                VoxelShape shape = state.getCollisionShape(level, pos, CollisionContext.empty());
                for (AABB aabb : shape.toAabbs()) {
                    double hitT = segmentIntersectsAabb(from, dir, length,
                            aabb.minX + pos.getX(), aabb.minY + pos.getY(), aabb.minZ + pos.getZ(),
                            aabb.maxX + pos.getX(), aabb.maxY + pos.getY(), aabb.maxZ + pos.getZ());
                    if (hitT >= 0.0) {
                        return new BlockHitResult(from.add(dir.scale(hitT)), enteredFace, pos.immutable(), false);
                    }
                }
            }
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                x += stepX;
                t = tMaxX;
                tMaxX += tDeltaX;
                enteredFace = stepX > 0 ? Direction.WEST : Direction.EAST;
            } else if (tMaxY < tMaxZ) {
                y += stepY;
                t = tMaxY;
                tMaxY += tDeltaY;
                enteredFace = stepY > 0 ? Direction.DOWN : Direction.UP;
            } else {
                z += stepZ;
                t = tMaxZ;
                tMaxZ += tDeltaZ;
                enteredFace = stepZ > 0 ? Direction.NORTH : Direction.SOUTH;
            }
            pos.set(x, y, z);
        }
        return null;
    }

    // Slab method: smallest t in [0, maxT] where the ray enters the box, or -1.
    private static double segmentIntersectsAabb(Vec3 origin, Vec3 dir, double maxT,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double tMin = 0.0;
        double tMax = maxT;
        double[] origins = { origin.x, origin.y, origin.z };
        double[] dirs = { dir.x, dir.y, dir.z };
        double[] mins = { minX, minY, minZ };
        double[] maxs = { maxX, maxY, maxZ };
        for (int i = 0; i < 3; i++) {
            if (Math.abs(dirs[i]) < 1.0E-12) {
                if (origins[i] < mins[i] || origins[i] > maxs[i]) {
                    return -1.0;
                }
                continue;
            }
            double t1 = (mins[i] - origins[i]) / dirs[i];
            double t2 = (maxs[i] - origins[i]) / dirs[i];
            if (t1 > t2) {
                double tmp = t1;
                t1 = t2;
                t2 = tmp;
            }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMax < tMin) {
                return -1.0;
            }
        }
        return tMin;
    }

    private void applyPush(ServerLevel level, ServerSubLevelContainer container, Entity bullet,
            ServerSubLevel subLevel, BlockHitResult hit, float damage) {
        Pose3d pose = subLevel.logicalPose();
        Vector3d localHit = new Vector3d(hit.getLocation().x, hit.getLocation().y, hit.getLocation().z);
        Vec3 velocity = bullet.getDeltaMovement();
        if (velocity.lengthSqr() < 1.0E-9) {
            return;
        }
        Vector3d localDir = pose.transformNormalInverse(
                new Vector3d(velocity.normalize().x, velocity.normalize().y, velocity.normalize().z), new Vector3d());
        if (localDir.lengthSquared() < 1.0E-9) {
            return;
        }
        localDir.normalize();

        // Same strength curve as punching (see SubLevelHitPackets).
        MassData massTracker = subLevel.getMassTracker();
        double inverseMass = massTracker.getInverseNormalMass(localHit, localDir);
        if (!(inverseMass > 0.0)) {
            return;
        }
        double mass = 1.0 / inverseMass;
        double strength = ServerboundPunchSubLevelPacket.punchCurve(mass)
                * SableConfig.SUB_LEVEL_PUNCH_STRENGTH_MULTIPLIER.getAsDouble();
        double pushFactor = Math.clamp(damage * PUSH_PER_DAMAGE, PUSH_MIN, PUSH_MAX);
        Vector3d impulse = localDir.mul(strength * pushFactor, new Vector3d());
        container.physicsSystem().getPipeline().applyImpulse(subLevel, localHit, impulse);
    }

    private boolean applyDamage(ServerLevel level, ServerSubLevelContainer container, Entity bullet,
            ServerSubLevel subLevel, BlockPos plotPos, BlockState state, float damage, DamageKey damageKey) {
        float hardness = state.getDestroySpeed(level, plotPos);
        if (hardness < 0.0F) {
            return false;
        }
        float accumulated = this.blockDamage.getOrDefault(damageKey, 0.0F) + damage;
        float needed = hardness * DAMAGE_PER_HARDNESS;
        if (accumulated < needed) {
            this.blockDamage.put(damageKey, accumulated);
            AstroDock.LOGGER.debug("[astrodock-tacz] hit {} damage {}/{} bulletDamage={}",
                    plotPos, accumulated, needed, damage);
            return false;
        }
        this.blockDamage.remove(damageKey);

        Vec3 worldCenter = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(plotPos));
        Entity owner = bullet instanceof net.minecraft.world.entity.projectile.Projectile projectile ? projectile.getOwner() : null;
        SoundType soundType = state.getSoundType(level, plotPos, owner);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, state),
                worldCenter.x, worldCenter.y, worldCenter.z, 40, 0.4, 0.4, 0.4, 0.05);
        level.playSound(null, worldCenter.x, worldCenter.y, worldCenter.z,
                soundType.getBreakSound(), SoundSource.BLOCKS, 1.0F, soundType.getPitch());

        boolean drop = !(owner instanceof Player player && player.isCreative());
        SubLevelHitPackets.breakPlotBlock(level, subLevel, plotPos, state, owner, drop);
        if (owner instanceof ServerPlayer serverPlayer) {
            level.destroyBlockProgress(serverPlayer.getId(), plotPos, -1);
        }
        AstroDock.LOGGER.info("[astrodock-tacz] bullet broke block {} of sub-level {} (accumulated {})",
                plotPos, subLevel.getUniqueId(), accumulated);

        if (PhysicsAssemblerBlock.collectPlotBlocks(level, subLevel.getPlot()).isEmpty()) {
            try {
                container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            } catch (Exception ignored) {
                // The sub-level may already have been removed; nothing to do.
            }
        }
        return true;
    }

    // Impact feedback for a bullet that hit but did not break the block:
    // a few debris chips at the hit point plus the block's hit sound,
    // mirroring punch feedback (volume scaled by bullet damage so single
    // pellets are quiet and heavy rounds are loud).
    private void playHitFeedback(ServerLevel level, Entity bullet, BlockPos plotPos,
            BlockState state, Vec3 worldHit, float damage) {
        if (state.getFluidState().isEmpty()) {
            Vec3 velocity = bullet.getDeltaMovement();
            Vec3 pos = worldHit;
            if (velocity.lengthSqr() > 1.0E-9) {
                pos = worldHit.add(velocity.normalize().scale(-0.05));
            }
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.x, pos.y, pos.z,
                    (int) (Math.random() * 3.0) + 6, 0.08, 0.08, 0.08, 0.02);
        }
        Entity owner = bullet instanceof net.minecraft.world.entity.projectile.Projectile projectile ? projectile.getOwner() : null;
        SoundType soundType = state.getSoundType(level, plotPos, owner);
        float volume = Math.clamp(damage * 0.08F, 0.35F, 1.0F);
        level.playSound(null, worldHit.x, worldHit.y, worldHit.z,
                soundType.getHitSound(), SoundSource.BLOCKS, volume, soundType.getPitch());
    }
}
