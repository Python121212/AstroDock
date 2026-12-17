package dev.astrodock;

import dev.ryanhcode.sable.api.block.BlockSubLevelCollisionShape;
import dev.ryanhcode.sable.api.physics.collider.SableCollisionContext;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Adds water displacement for dry cavities; Sable already handles the material's own mass and displacement. */
final class PhysicsAssemblerBuoyancy {
    private static final int MAX_CELLS = 262_144;
    private static final int SCAN_TICKS = 5;
    private static final double EPSILON = 1.0e-7;
    private static final double[] SAMPLE_OFFSETS = {0.25, 0.75};
    private static final Vector3dc ZERO = new Vector3d();
    private static final PhysicsAssemblerCavity.Cell AIR = new PhysicsAssemblerCavity.Cell(false, 0);
    private static final PhysicsAssemblerCavity.Cell[] SOLID = new PhysicsAssemblerCavity.Cell[64];

    static {
        for (int faces = 0; faces < SOLID.length; faces++) {
            SOLID[faces] = new PhysicsAssemblerCavity.Cell(true, faces);
        }
    }

    private final ServerLevel level;
    private final Map<UUID, Geometry> geometries = new HashMap<>();
    private final Map<BlockState, PhysicsAssemblerCavity.Cell> cellsByState = new IdentityHashMap<>();
    private final ShapeGetter shapeGetter;

    PhysicsAssemblerBuoyancy(final ServerLevel level) {
        this.level = level;
        this.shapeGetter = new ShapeGetter(level);
    }

    void apply(final SubLevelPhysicsSystem physics, final ServerSubLevel subLevel,
               final IronFloatTestWater.Hull hull, final double timeStep) {
        if (subLevel.isRemoved()) {
            return;
        }
        final Geometry geometry = this.geometries.computeIfAbsent(subLevel.getUniqueId(), ignored -> new Geometry());
        final long now = this.level.getGameTime();
        if (geometry.lastScan == Long.MIN_VALUE || now - geometry.lastScan >= geometry.scanInterval) {
            this.refresh(subLevel, geometry);
            geometry.lastScan = now;
        }
        if (geometry.cavities.isEmpty() || hull != null && hull.connectedWater()) {
            this.applyForce(physics, subLevel, geometry, 0.0, ZERO, ZERO, timeStep);
            return;
        }

        final MassData mass = subLevel.getMassTracker();
        if (mass == null || mass.isInvalid() || mass.getCenterOfMass() == null) {
            geometry.lastForce.zero();
            geometry.lastTorque.zero();
            return;
        }
        final Pose3d pose = subLevel.logicalPose();
        final Vector3d gravity = DimensionPhysicsData.getGravity(this.level, pose.position());
        final double gravityStrength = gravity.length();
        if (gravityStrength <= EPSILON) {
            this.applyForce(physics, subLevel, geometry, 0.0, ZERO, ZERO, timeStep);
            return;
        }
        final Vector3d localUp = pose.orientation().transformInverse(gravity.negate().normalize(), new Vector3d());
        final Vector3dc centerOfMass = mass.getCenterOfMass();
        final Vector3d point = new Vector3d();
        final Vector3d world = new Vector3d();
        final Vector3d relative = new Vector3d();
        final Vector3d weighted = new Vector3d();
        final WaterSampler water = new WaterSampler(this.level);
        double volume = 0.0;

        for (final PhysicsAssemblerCavity.Cavity cavity : geometry.cavities) {
            final double dryFraction = cavity.sealed() ? 1.0 : this.dryRim(geometry, cavity, pose, water, point, world);
            if (dryFraction <= 0.0) {
                continue;
            }
            for (int y = cavity.minY(); y <= cavity.maxY(); y++) {
                for (final double xOffset : SAMPLE_OFFSETS) {
                    for (final double yOffset : SAMPLE_OFFSETS) {
                        for (final double zOffset : SAMPLE_OFFSETS) {
                            point.set(geometry.minX + cavity.x() + xOffset, geometry.minY + y + yOffset,
                                    geometry.minZ + cavity.z() + zOffset);
                            pose.transformPosition(point, world);
                            if (!water.isWater(world)) {
                                continue;
                            }
                            final double sampleVolume = PhysicsAssemblerBuoyancyPhysics.sampleVolume(1) * dryFraction;
                            volume += sampleVolume;
                            point.sub(centerOfMass, relative);
                            weighted.fma(sampleVolume, relative);
                        }
                    }
                }
            }
        }

        if (volume <= EPSILON) {
            this.applyForce(physics, subLevel, geometry, 0.0, ZERO, ZERO, timeStep);
            return;
        }
        final double force = PhysicsAssemblerBuoyancyPhysics.force(volume, mass.getMass(), gravityStrength);
        final Vector3d linear = localUp.mul(force, new Vector3d());
        final Vector3d torque = weighted.div(volume).cross(linear);
        this.applyForce(physics, subLevel, geometry, force, linear, torque, timeStep);
    }

    void invalidate(final ServerSubLevel subLevel) {
        final Geometry geometry = this.geometries.get(subLevel.getUniqueId());
        if (geometry != null) {
            geometry.lastScan = Long.MIN_VALUE;
        }
    }

    void forget(final ServerSubLevel subLevel) {
        this.geometries.remove(subLevel.getUniqueId());
    }

    private double dryRim(final Geometry geometry, final PhysicsAssemblerCavity.Cavity cavity, final Pose3d pose,
                          final WaterSampler water, final Vector3d point, final Vector3d world) {
        int wet = 0;
        for (final double xOffset : SAMPLE_OFFSETS) {
            for (final double zOffset : SAMPLE_OFFSETS) {
                point.set(geometry.minX + cavity.x() + xOffset, geometry.minY + cavity.rimY() + 0.05,
                        geometry.minZ + cavity.z() + zOffset);
                pose.transformPosition(point, world);
                if (water.isWater(world)) {
                    wet++;
                }
            }
        }
        return PhysicsAssemblerBuoyancyPhysics.openAirFraction(wet);
    }

    private void applyForce(final SubLevelPhysicsSystem physics, final ServerSubLevel subLevel, final Geometry geometry,
                            final double force, final Vector3dc linear, final Vector3dc torque, final double timeStep) {
        final boolean changed = linear.distanceSquared(geometry.lastForce) > 1.0e-6
                || torque.distanceSquared(geometry.lastTorque) > 1.0e-6;
        if (force > EPSILON || changed) {
            final RigidBodyHandle handle = physics.getPhysicsHandle(subLevel);
            final double scale = PhysicsAssemblerBuoyancyPhysics.impulse(1.0, timeStep);
            handle.applyLinearAndAngularImpulse(linear.mul(scale, new Vector3d()),
                    torque.mul(scale, new Vector3d()), changed);
        }
        geometry.lastForce.set(linear);
        geometry.lastTorque.set(torque);
    }

    private void refresh(final ServerSubLevel subLevel, final Geometry geometry) {
        final BoundingBox3ic bounds = subLevel.getPlot().getBoundingBox();
        if (bounds == null || bounds == BoundingBox3i.EMPTY || bounds.minX() > bounds.maxX()
                || bounds.minY() > bounds.maxY() || bounds.minZ() > bounds.maxZ()) {
            geometry.clear();
            return;
        }
        final int minX = (int) Math.max(Integer.MIN_VALUE, (long) bounds.minX() - 1);
        final int maxX = (int) Math.min(Integer.MAX_VALUE, (long) bounds.maxX() + 1);
        final int minY = (int) Math.max(this.level.getMinBuildHeight(), (long) bounds.minY() - 1);
        final int maxY = (int) Math.min(this.level.getMaxBuildHeight() - 1L, (long) bounds.maxY() + 1);
        final int minZ = (int) Math.max(Integer.MIN_VALUE, (long) bounds.minZ() - 1);
        final int maxZ = (int) Math.min(Integer.MAX_VALUE, (long) bounds.maxZ() + 1);
        final long width = (long) maxX - minX + 1;
        final long height = (long) maxY - minY + 1;
        final long depth = (long) maxZ - minZ + 1;
        if (width <= 0 || height <= 0 || depth <= 0 || width > MAX_CELLS || height > MAX_CELLS
                || depth > MAX_CELLS || width * height * depth > MAX_CELLS) {
            geometry.clear();
            return;
        }

        final int size = (int) (width * height * depth);
        final PhysicsAssemblerCavity.Cell[] cells = new PhysicsAssemblerCavity.Cell[size];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        final Set<Long> loadedChunks = new HashSet<>();
        subLevel.getPlot().getLoadedChunks().forEach(chunk -> loadedChunks.add(chunk.getPos().toLong()));
        final boolean[] loadedColumns = new boolean[(int) (width * depth)];
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                loadedColumns[z * (int) width + x] = loadedChunks.contains(ChunkPos.asLong((minX + x) >> 4, (minZ + z) >> 4));
            }
        }
        int index = 0;
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                for (int x = 0; x < width; x++) {
                    if (!loadedColumns[z * (int) width + x]) {
                        cells[index++] = AIR;
                        continue;
                    }
                    pos.set(minX + x, minY + y, minZ + z);
                    cells[index++] = this.cell(this.level.getBlockState(pos));
                }
            }
        }
        if (geometry.minX == minX && geometry.minY == minY && geometry.minZ == minZ
                && geometry.width == width && geometry.height == height && geometry.depth == depth
                && Arrays.equals(geometry.cells, cells)) {
            return;
        }
        geometry.minX = minX;
        geometry.minY = minY;
        geometry.minZ = minZ;
        geometry.width = (int) width;
        geometry.height = (int) height;
        geometry.depth = (int) depth;
        geometry.cells = cells;
        geometry.cavities = PhysicsAssemblerCavity.find((int) width, (int) height, (int) depth, cells);
        geometry.scanInterval = size <= 8_192 ? SCAN_TICKS : size <= 65_536 ? 10 : 20;
    }

    private PhysicsAssemblerCavity.Cell cell(final BlockState state) {
        if (state.isAir()) {
            return AIR;
        }
        return this.cellsByState.computeIfAbsent(state, this::buildCell);
    }

    private PhysicsAssemblerCavity.Cell buildCell(final BlockState state) {
        this.shapeGetter.state = state;
        try {
            final VoxelShape shape = state.getBlock() instanceof BlockSubLevelCollisionShape custom
                    ? custom.getSubLevelCollisionShape(this.shapeGetter, state)
                    : state.getCollisionShape(this.shapeGetter, BlockPos.ZERO, SableCollisionContext.get());
            if (shape.isEmpty()) {
                return state.getFluidState().isEmpty() ? AIR : SOLID[0];
            }
            final PhysicsAssemblerCavity.FaceCoverage coverage = new PhysicsAssemblerCavity.FaceCoverage();
            shape.forAllBoxes(coverage::addBox);
            return SOLID[coverage.faces()];
        } catch (final RuntimeException ignored) {
            // A broken third-party shape must not create a false watertight cavity.
            return SOLID[0];
        }
    }

    private static final class Geometry {
        private long lastScan = Long.MIN_VALUE;
        private int scanInterval = SCAN_TICKS;
        private int minX;
        private int minY;
        private int minZ;
        private int width;
        private int height;
        private int depth;
        private PhysicsAssemblerCavity.Cell[] cells;
        private List<PhysicsAssemblerCavity.Cavity> cavities = List.of();
        private final Vector3d lastForce = new Vector3d();
        private final Vector3d lastTorque = new Vector3d();

        private void clear() {
            this.cells = null;
            this.cavities = List.of();
            this.scanInterval = SCAN_TICKS;
        }
    }

    /** Matches Sable's state-only collision getter so custom shapes are evaluated without neighboring chunks. */
    private static final class ShapeGetter implements BlockGetter {
        private final ServerLevel level;
        private BlockState state = Blocks.AIR.defaultBlockState();

        private ShapeGetter(final ServerLevel level) {
            this.level = level;
        }

        @Override
        public BlockEntity getBlockEntity(final BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(final BlockPos pos) {
            return BlockPos.ZERO.equals(pos) ? this.state : Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(final BlockPos pos) {
            return BlockPos.ZERO.equals(pos) ? this.state.getFluidState() : Fluids.EMPTY.defaultFluidState();
        }

        @Override
        public int getHeight() {
            return this.level.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return this.level.getMinBuildHeight();
        }
    }

    private static final class WaterSampler {
        private final ServerLevel level;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private long lastKey = Long.MIN_VALUE;
        private double lastHeight = -1.0;

        private WaterSampler(final ServerLevel level) {
            this.level = level;
        }

        private boolean isWater(final Vector3dc point) {
            final int x = Mth.floor(point.x());
            final int y = Mth.floor(point.y());
            final int z = Mth.floor(point.z());
            final long key = BlockPos.asLong(x, y, z);
            if (key != this.lastKey) {
                this.lastKey = key;
                this.pos.set(x, y, z);
                this.lastHeight = -1.0;
                if (y >= this.level.getMinBuildHeight() && y < this.level.getMaxBuildHeight() && this.level.isLoaded(this.pos)) {
                    final FluidState fluid = this.level.getFluidState(this.pos);
                    if (fluid.is(FluidTags.WATER)) {
                        this.lastHeight = fluid.getHeight(this.level, this.pos);
                    }
                }
            }
            return this.lastHeight >= 0.0 && point.y() - y < this.lastHeight + EPSILON;
        }
    }
}
