package com.python121212.astrodock.integration;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.block.PhysicsAssemblerBlock;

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
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;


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
 * otherwise pass through the rendered body. Instead we track live bullets
 * server-side and, each tick, transform the bullet's movement segment into
 * each nearby sub-level's plot space and raycast there with the vanilla
 * clip (plot blocks are real blocks in the level at plot coordinates).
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
    private static final Class<?> BULLET_CLASS;
    private static final Method GET_DAMAGE_METHOD;
    static {
        Class<?> bulletClass = null;
        Method getDamage = null;
        try {
            bulletClass = Class.forName("com.tacz.guns.entity.EntityKineticBullet");
            getDamage = bulletClass.getMethod("getDamage", Vec3.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            AstroDock.LOGGER.warn("[astrodock-tacz] EntityKineticBullet not accessible, integration disabled: {}", e.toString());
        }
        BULLET_CLASS = bulletClass;
        GET_DAMAGE_METHOD = getDamage;
    }
    private static final float FALLBACK_DAMAGE = 6.0F;

    private static boolean isTaczBullet(Entity entity) {
        return BULLET_CLASS != null && BULLET_CLASS.isInstance(entity);
    }

    private static float bulletDamage(Entity bullet, Vec3 hitPoint) {
        if (GET_DAMAGE_METHOD == null) {
            return FALLBACK_DAMAGE;
        }
        try {
            Object result = GET_DAMAGE_METHOD.invoke(bullet, hitPoint);
            return result instanceof Number number ? number.floatValue() : FALLBACK_DAMAGE;
        } catch (ReflectiveOperationException | LinkageError e) {
            return FALLBACK_DAMAGE;
        }
    }

    // Live bullets -> position at the end of the previous tick (server only).
    private final Map<Entity, Vec3> lastPositions = new IdentityHashMap<>();
    // Accumulated bullet damage per plot block, keyed by dimension + position.
    private final Map<String, Float> blockDamage = new HashMap<>();

    @SubscribeEvent
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && isTaczBullet(event.getEntity())) {
            this.lastPositions.put(event.getEntity(), event.getEntity().position());
        }
    }

    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        this.lastPositions.remove(event.getEntity());
    }

    @SubscribeEvent
    public void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || this.lastPositions.isEmpty()) {
            return;
        }
        if (!Config.TACZ_ENABLED.get()) {
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        boolean hasSubLevels = container != null && !container.getAllSubLevels().isEmpty();

        // Snapshot: processing may discard bullets and mutate the map.
        for (Entity bullet : new ArrayList<>(this.lastPositions.keySet())) {
            Vec3 start = this.lastPositions.get(bullet);
            if (start == null || bullet.level() != level || !bullet.isAlive()) {
                this.lastPositions.remove(bullet);
                continue;
            }
            Vec3 end = bullet.position();
            this.lastPositions.put(bullet, end);
            if (!hasSubLevels || start.distanceToSqr(end) < 1.0E-6) {
                // Nothing physicalized (or bullet did not move): positions
                // stay fresh so a sub-level created later still sees correct
                // segments.
                continue;
            }
            this.processBullet(level, container, bullet, start, end);
            if (!bullet.isAlive()) {
                this.lastPositions.remove(bullet);
            }
        }
    }

    private void processBullet(ServerLevel level, ServerSubLevelContainer container,
            Entity bullet, Vec3 start, Vec3 end) {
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

        for (ServerSubLevel subLevel : container.getAllSubLevels()) {
            BoundingBox3dc bounds = subLevel.boundingBox();
            if (bounds.maxX() < segMinX || bounds.minX() > segMaxX
                    || bounds.maxY() < segMinY || bounds.minY() > segMaxY
                    || bounds.maxZ() < segMinZ || bounds.minZ() > segMaxZ) {
                continue;
            }
            Pose3d pose = subLevel.logicalPose();
            Vector3d localStart = pose.transformPositionInverse(new Vector3d(start.x, start.y, start.z));
            Vector3d localEnd = pose.transformPositionInverse(new Vector3d(end.x, end.y, end.z));
            BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(
                    new Vec3(localStart.x, localStart.y, localStart.z),
                    new Vec3(localEnd.x, localEnd.y, localEnd.z),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, null));
            if (hit.getType() == HitResult.Type.MISS) {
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

        BlockPos plotPos = bestHit.getBlockPos().immutable();
        BlockState state = level.getBlockState(plotPos);
        float damage = Math.max(0.0F, bulletDamage(bullet, bestWorldHit));
        String damageKey = level.dimension().location() + "@" + plotPos.asLong();
        if (state.isAir()) {
            this.blockDamage.remove(damageKey);
        } else {
            this.applyPush(level, container, bullet, bestSubLevel, bestHit, damage);
            this.applyDamage(level, container, bullet, bestSubLevel, plotPos, state, damage, damageKey);
        }
        // The block stopped the bullet (explosive ammo does not explode on
        // sub-level bodies for now; the impact damage/push above applies).
        bullet.discard();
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

    private void applyDamage(ServerLevel level, ServerSubLevelContainer container, Entity bullet,
            ServerSubLevel subLevel, BlockPos plotPos, BlockState state, float damage, String damageKey) {
        float hardness = state.getDestroySpeed(level, plotPos);
        if (hardness < 0.0F) {
            return;
        }
        float accumulated = this.blockDamage.getOrDefault(damageKey, 0.0F) + damage;
        float needed = hardness * DAMAGE_PER_HARDNESS;
        if (accumulated < needed) {
            this.blockDamage.put(damageKey, accumulated);
            AstroDock.LOGGER.debug("[astrodock-tacz] hit {} damage {}/{} bulletDamage={}",
                    plotPos, accumulated, needed, damage);
            return;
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
        level.destroyBlock(plotPos, drop, owner);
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
    }
}
