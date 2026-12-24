package com.python121212.astrodock.space;

import java.util.Random;

import com.python121212.astrodock.AstroDock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Places the planets and asteroids of the space dimension.
 *
 * <p>The space dimension itself is an empty flat void (see the
 * {@code astrodock:space} dimension JSON), so the bodies are carved
 * in directly as spheres of blocks the first time the dimension is
 * loaded, and then saved like any other blocks. A {@link SavedData}
 * flag makes sure the generation runs only once per world.</p>
 */
public final class SpacePlanets {
    /** One solid spherical body: centre, radius and the blocks used for its shell and core. */
    private record Body(int cx, int cy, int cz, int radius, BlockState surface, BlockState subsurface, BlockState interior) {
    }

    private static final Body[] PLANETS = {
            new Body(0, 40, 0, 24, Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.STONE.defaultBlockState()),
            new Body(-120, 40, 80, 18, Blocks.SAND.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.STONE.defaultBlockState()),
            new Body(110, 40, -90, 14, Blocks.RED_SAND.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.STONE.defaultBlockState()),
            new Body(-180, 40, -160, 32, Blocks.SAND.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState()),
            new Body(60, 40, 40, 8, Blocks.GRAVEL.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState()),
    };

    private static final int ASTEROID_COUNT = 36;

    private SpacePlanets() {
    }

    /** Generates the planets and asteroids in the given space level, once per world. */
    public static void ensureGenerated(ServerLevel spaceLevel) {
        if (!spaceLevel.dimension().equals(SpaceDimensions.SPACE_KEY)) {
            return;
        }
        SpaceGenerationData data = spaceLevel.getDataStorage()
                .computeIfAbsent(SpaceGenerationData.FACTORY, "astrodock_space_planets");
        if (data.isGenerated()) {
            return;
        }
        long start = System.currentTimeMillis();
        for (Body planet : PLANETS) {
            generateBody(spaceLevel, planet);
        }
        generateAsteroids(spaceLevel);
        data.setGenerated(true);
        data.setDirty();
        AstroDock.LOGGER.info("AstroDock: generated space planets in {} ms", System.currentTimeMillis() - start);
    }

    private static void generateBody(ServerLevel level, Body body) {
        int minX = body.cx() - body.radius();
        int maxX = body.cx() + body.radius();
        int minY = body.cy() - body.radius();
        int maxY = body.cy() + body.radius();
        int minZ = body.cz() - body.radius();
        int maxZ = body.cz() + body.radius();
        // Load every chunk the sphere touches before writing into it.
        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
                level.getChunkAt(new ChunkPos(chunkX, chunkZ));
            }
        }
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    double dx = x - body.cx();
                    double dy = y - body.cy();
                    double dz = z - body.cz();
                    double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (distance > body.radius()) {
                        continue;
                    }
                    BlockState state;
                    if (distance > body.radius() - 1.0) {
                        state = body.surface();
                        if (body.surface() == Blocks.GRASS_BLOCK.defaultBlockState() && beachNoise(x, z)) {
                            state = Blocks.SAND.defaultBlockState();
                        }
                    } else if (distance > body.radius() - 3.0) {
                        state = body.subsurface();
                    } else {
                        state = body.interior();
                    }
                    level.setBlock(new BlockPos(x, y, z), state, 2);
                }
            }
        }
    }

    private static boolean beachNoise(int x, int z) {
        int hash = (x * 3418379) ^ (z * 7040243);
        return (hash & 0xFFFF) % 11 == 0;
    }

    private static void generateAsteroids(ServerLevel level) {
        Random random = new Random(level.getSeed() + 0xA57E0D0CL);
        for (int i = 0; i < ASTEROID_COUNT; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double distance = 40.0 + random.nextDouble() * 180.0;
            int cx = (int) Math.round(Math.cos(angle) * distance);
            int cz = (int) Math.round(Math.sin(angle) * distance);
            int cy = 10 + random.nextInt(70);
            int radius = 3 + random.nextInt(5);
            Body asteroid = new Body(cx, cy, cz, radius,
                    Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState());
            generateAsteroid(level, asteroid);
        }
    }

    private static void generateAsteroid(ServerLevel level, Body asteroid) {
        int minX = asteroid.cx() - asteroid.radius();
        int maxX = asteroid.cx() + asteroid.radius();
        int minY = asteroid.cy() - asteroid.radius();
        int maxY = asteroid.cy() + asteroid.radius();
        int minZ = asteroid.cz() - asteroid.radius();
        int maxZ = asteroid.cz() + asteroid.radius();
        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
                level.getChunkAt(chunkX, chunkZ);
            }
        }
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    double dx = x - asteroid.cx();
                    double dy = y - asteroid.cy();
                    double dz = z - asteroid.cz();
                    if (Math.sqrt(dx * dx + dy * dy + dz * dz) > asteroid.radius()) {
                        continue;
                    }
                    int hash = (x * 3418379) ^ (y * 7040243) ^ (z * 15485863);
                    BlockState state = switch (Math.floorMod(hash, 10)) {
                        case 0, 1 -> Blocks.COBBLESTONE.defaultBlockState();
                        case 2, 3, 4 -> Blocks.GRAVEL.defaultBlockState();
                        default -> Blocks.STONE.defaultBlockState();
                    };
                    level.setBlock(new BlockPos(x, y, z), state, 2);
                }
            }
        }
    }

    /** One-shot flag stored in the space dimension's data folder. */
    public static final class SpaceGenerationData extends SavedData {
        public static final SavedData.Factory<SpaceGenerationData> FACTORY = new SavedData.Factory<>(
                SpaceGenerationData::new, SpaceGenerationData::load);

        private boolean generated;

        public static SpaceGenerationData load(CompoundTag tag) {
            SpaceGenerationData data = new SpaceGenerationData();
            data.generated = tag.getBoolean("generated");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putBoolean("generated", generated);
            return tag;
        }

        public boolean isGenerated() {
            return generated;
        }

        public void setGenerated(boolean generated) {
            this.generated = generated;
        }
    }
}
