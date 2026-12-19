package dev.astrodock.client.guide;

import dev.astrodock.AstroDock;
import dev.astrodock.block.CoilBlock;
import dev.astrodock.block.MagnetBlock;
import dev.astrodock.block.MechanicalBearingBlock;
import dev.astrodock.block.PhysicsAssemblerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Hand written guide scenes for every AstroDock block. */
public final class GuideScenes {
    private static final Vec3 CENTER = new Vec3(2.5D, 1.0D, 2.5D);
    private static final int FLOOR_Y = -1;
    private static final int FLOOR_RADIUS = 2;

    private static List<GuideScene> scenes;
    private static Map<Item, GuideScene> byItem;
    private static Map<Block, GuideScene> byBlock;

    private GuideScenes() {
    }

    public static List<GuideScene> all() {
        build();
        return scenes;
    }

    @Nullable
    public static GuideScene forItem(final ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        build();
        return byItem.get(stack.getItem());
    }

    /** The scene for a placed block, used when looking at a block in the world. */
    @Nullable
    public static GuideScene forBlock(final Block block) {
        build();
        return byBlock.get(block);
    }

    private static void build() {
        if (scenes != null) {
            return;
        }

        final List<GuideScene> built = new ArrayList<>();
        built.add(physicsAssembler());
        built.add(mechanicalBearing());
        built.add(magnet());
        built.add(coil());

        final Map<Item, GuideScene> map = new HashMap<>();
        map.put(AstroDock.PHYSICS_ASSEMBLER_ITEM.get(), built.get(0));
        map.put(AstroDock.MECHANICAL_BEARING_ITEM.get(), built.get(1));
        map.put(AstroDock.MAGNET_ITEM.get(), built.get(2));
        map.put(AstroDock.COIL_ITEM.get(), built.get(3));

        final Map<Block, GuideScene> blockMap = new HashMap<>();
        for (final Map.Entry<Item, GuideScene> entry : map.entrySet()) {
            if (entry.getKey() instanceof BlockItem blockItem) {
                blockMap.put(blockItem.getBlock(), entry.getValue());
            }
        }

        scenes = Collections.unmodifiableList(built);
        byItem = map;
        byBlock = blockMap;
    }

    private static GuideScene physicsAssembler() {
        final GuideScene scene = new GuideScene("physics_assembler",
                new ItemStack(AstroDock.PHYSICS_ASSEMBLER_ITEM.get()), CENTER, 215.0D);
        plate(scene);

        final BlockState idle = assemblerState(true);
        final BlockState active = assemblerState(false);
        final BlockState mounted = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);
        final Vec3 lift = new Vec3(0.0D, 1.05D, 0.0D);

        // The assembler grabs the block on the opposite side of its face, so the magnet sits below it.
        scene.block(new BlockPos(2, 0, 2), mounted)
                .move(45.0D, 62.0D, Vec3.ZERO, lift)
                .bob(62.0D, 0.13D, 46.0D)
                .move(140.0D, 157.0D, lift, Vec3.ZERO)
                .bob(157.0D, 0.0D, 46.0D);
        scene.block(new BlockPos(2, 1, 2), idle)
                .stateAt(45.0D, active)
                .stateAt(140.0D, idle)
                .move(45.0D, 62.0D, Vec3.ZERO, lift)
                .bob(62.0D, 0.13D, 46.0D)
                .move(140.0D, 157.0D, lift, Vec3.ZERO)
                .bob(157.0D, 0.0D, 46.0D);

        scene.caption(10.0D, 66.0D);
        scene.caption(66.0D, 140.0D);
        scene.caption(140.0D, 210.0D);
        return scene;
    }

    private static GuideScene mechanicalBearing() {
        final GuideScene scene = new GuideScene("mechanical_bearing",
                new ItemStack(AstroDock.MECHANICAL_BEARING_ITEM.get()), CENTER, 215.0D);
        plate(scene);

        final BlockState bearing = AstroDock.MECHANICAL_BEARING.get().defaultBlockState()
                .setValue(MechanicalBearingBlock.FACING, Direction.UP);
        final BlockState rotating = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);

        scene.block(new BlockPos(2, 0, 2), bearing);
        // Four turns, then a short spin down when the bearing is switched off again.
        scene.block(new BlockPos(2, 1, 2), rotating)
                .spin(30.0D, 155.0D, 0.0F, 1440.0F)
                .spin(155.0D, 200.0D, 1440.0F, 1660.0F);

        scene.caption(10.0D, 70.0D);
        scene.caption(70.0D, 145.0D);
        scene.caption(145.0D, 210.0D);
        return scene;
    }

    private static GuideScene magnet() {
        final GuideScene scene = new GuideScene("magnet",
                new ItemStack(AstroDock.MAGNET_ITEM.get()), CENTER, 230.0D);
        plate(scene);

        final BlockState magnet = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);
        scene.block(new BlockPos(2, 0, 2), magnet);

        // Loose iron gets pulled toward the pole that faces it.
        scene.item(new ItemStack(Items.IRON_INGOT),
                        new Vec3(0.4D, 2.6D, 4.6D), new Vec3(2.5D, 1.05D, 1.55D), 35.0D, 95.0D)
                .arc(1.4D);
        scene.item(new ItemStack(Items.IRON_INGOT),
                        new Vec3(4.9D, 3.1D, 2.4D), new Vec3(3.5D, 1.05D, 2.5D), 50.0D, 110.0D)
                .arc(1.1D);
        scene.item(new ItemStack(Items.IRON_INGOT),
                        new Vec3(2.6D, 2.2D, -0.3D), new Vec3(2.5D, 1.05D, 3.45D), 20.0D, 80.0D)
                .arc(0.8D);

        // A second magnet placed face to face widens the field.
        scene.block(new BlockPos(1, 0, 2), magnet).appearAt(150.0D);

        scene.caption(10.0D, 65.0D);
        scene.caption(65.0D, 145.0D);
        scene.caption(145.0D, 225.0D);
        return scene;
    }

    private static GuideScene coil() {
        final GuideScene scene = new GuideScene("coil",
                new ItemStack(AstroDock.COIL_ITEM.get()), CENTER, 250.0D);
        plate(scene);

        final BlockState spinning = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);
        // The magnet spins in the middle of the ring, floating a little so it stays readable.
        scene.block(new BlockPos(2, 0, 2), spinning)
                .offsetAt(new Vec3(0.0D, 0.62D, 0.0D))
                .spin(30.0D, 245.0D, 0.0F, 2880.0F);

        // A ring of coils around the magnet, which is the setup the mod expects for induction.
        int index = 0;
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                if (x == 2 && z == 2) {
                    continue;
                }
                scene.block(new BlockPos(x, 0, z), coilState(ringFacing(x, z)))
                        .appearAt(8.0D + index * 4.0D);
                index++;
            }
        }

        // Coils added outside the ring keep raising the turn count.
        scene.block(new BlockPos(2, 0, 0), coilState(Direction.SOUTH)).appearAt(160.0D);
        scene.block(new BlockPos(2, 0, 4), coilState(Direction.NORTH)).appearAt(160.0D);
        scene.block(new BlockPos(0, 0, 2), coilState(Direction.EAST)).appearAt(170.0D);
        scene.block(new BlockPos(4, 0, 2), coilState(Direction.WEST)).appearAt(170.0D);

        scene.gauge(60.0D, 160.0D, 0.06D, 0.5D);
        scene.gauge(160.0D, 240.0D, 0.5D, 0.96D);
        scene.caption(20.0D, 95.0D);
        scene.caption(95.0D, 165.0D);
        scene.caption(165.0D, 245.0D);
        return scene;
    }

    /** Coils face the magnet in the middle of the ring, so their winding axis points inwards. */
    private static Direction ringFacing(final int x, final int z) {
        if (x == 1) {
            return Direction.EAST;
        }
        if (x == 3) {
            return Direction.WEST;
        }
        if (z == 1) {
            return Direction.SOUTH;
        }
        return Direction.NORTH;
    }

    private static BlockState assemblerState(final boolean leverRaised) {
        return AstroDock.PHYSICS_ASSEMBLER.get().defaultBlockState()
                .setValue(PhysicsAssemblerBlock.FACING, Direction.DOWN)
                .setValue(PhysicsAssemblerBlock.LEVER_RAISED, leverRaised);
    }

    private static BlockState coilState(final Direction facing) {
        return AstroDock.COIL.get().defaultBlockState().setValue(CoilBlock.FACING, facing);
    }

    /** A two tone base plate so the miniature reads as a small platform instead of a floating blob. */
    private static void plate(final GuideScene scene) {
        final BlockState border = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        final BlockState inner = Blocks.DEEPSLATE_TILES.defaultBlockState();
        for (int x = -FLOOR_RADIUS; x <= FLOOR_RADIUS; x++) {
            for (int z = -FLOOR_RADIUS; z <= FLOOR_RADIUS; z++) {
                final boolean edge = Math.abs(x) == FLOOR_RADIUS || Math.abs(z) == FLOOR_RADIUS;
                scene.block(new BlockPos(2 + x, FLOOR_Y, 2 + z), edge ? border : inner);
            }
        }
    }
}
