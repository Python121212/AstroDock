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
    private static final Vec3 CENTER = new Vec3(2.5D, 0.9D, 2.5D);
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
                new ItemStack(AstroDock.PHYSICS_ASSEMBLER_ITEM.get()), CENTER, 210.0D);
        floor(scene);

        final BlockState assemblerIdle = assemblerState(true);
        final BlockState assemblerActive = assemblerState(false);
        final BlockState mounted = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);

        // The assembler grabs the block on the opposite side of its face, so the magnet sits below it.
        scene.block(new BlockPos(2, 0, 2), mounted)
                .move(60.0D, 74.0D, Vec3.ZERO, new Vec3(0.0D, 0.6D, 0.0D))
                .bob(74.0D, 0.08D, 44.0D)
                .move(150.0D, 164.0D, new Vec3(0.0D, 0.6D, 0.0D), Vec3.ZERO)
                .bob(164.0D, 0.0D, 44.0D);
        scene.block(new BlockPos(2, 1, 2), assemblerIdle)
                .stateAt(60.0D, assemblerActive)
                .stateAt(150.0D, assemblerIdle)
                .move(60.0D, 74.0D, Vec3.ZERO, new Vec3(0.0D, 0.6D, 0.0D))
                .bob(74.0D, 0.08D, 44.0D)
                .move(150.0D, 164.0D, new Vec3(0.0D, 0.6D, 0.0D), Vec3.ZERO)
                .bob(164.0D, 0.0D, 44.0D);

        scene.caption(10.0D, 70.0D);
        scene.caption(70.0D, 145.0D);
        scene.caption(145.0D, 205.0D);
        return scene;
    }

    private static GuideScene mechanicalBearing() {
        final GuideScene scene = new GuideScene("mechanical_bearing",
                new ItemStack(AstroDock.MECHANICAL_BEARING_ITEM.get()), CENTER, 190.0D);
        floor(scene);

        final BlockState bearing = AstroDock.MECHANICAL_BEARING.get().defaultBlockState()
                .setValue(MechanicalBearingBlock.FACING, Direction.UP);
        final BlockState rotating = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);

        scene.block(new BlockPos(2, 0, 2), bearing);
        scene.block(new BlockPos(2, 1, 2), rotating)
                .spin(40.0D, 175.0D, 0.0F, 1440.0F);

        scene.caption(10.0D, 65.0D);
        scene.caption(65.0D, 125.0D);
        scene.caption(125.0D, 185.0D);
        return scene;
    }

    private static GuideScene magnet() {
        final GuideScene scene = new GuideScene("magnet",
                new ItemStack(AstroDock.MAGNET_ITEM.get()), CENTER, 220.0D);
        floor(scene);

        final BlockState magnet = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);
        scene.block(new BlockPos(2, 0, 2), magnet);

        // Loose iron gets pulled toward the pole that faces it.
        scene.item(new ItemStack(Items.IRON_INGOT),
                        new Vec3(2.5D, 3.4D, -1.4D), new Vec3(2.5D, 0.9D, 1.55D), 40.0D, 95.0D)
                .arc(0.9D);
        scene.item(new ItemStack(Items.IRON_INGOT),
                        new Vec3(5.0D, 2.8D, 2.5D), new Vec3(3.45D, 0.9D, 2.5D), 55.0D, 110.0D)
                .arc(0.6D);

        // A second magnet placed face to face widens the field.
        scene.block(new BlockPos(1, 0, 2), magnet)
                .appearAt(140.0D)
                .spin(0.0D, 1.0F, 0.0F, 0.0F);

        scene.caption(10.0D, 60.0D);
        scene.caption(60.0D, 135.0D);
        scene.caption(135.0D, 215.0D);
        return scene;
    }

    private static GuideScene coil() {
        final GuideScene scene = new GuideScene("coil",
                new ItemStack(AstroDock.COIL_ITEM.get()), CENTER, 240.0D);
        floor(scene);

        scene.block(new BlockPos(2, 0, 1), coilState(Direction.SOUTH));
        scene.block(new BlockPos(2, 0, 3), coilState(Direction.NORTH));
        scene.block(new BlockPos(1, 0, 2), coilState(Direction.EAST));
        scene.block(new BlockPos(3, 0, 2), coilState(Direction.WEST));

        // Two more coils arrive later to explain that connected coils add turns.
        scene.block(new BlockPos(2, 0, 0), coilState(Direction.SOUTH)).appearAt(150.0D);
        scene.block(new BlockPos(2, 0, 4), coilState(Direction.NORTH)).appearAt(150.0D);

        final BlockState spinning = AstroDock.MAGNET.get().defaultBlockState()
                .setValue(MagnetBlock.FACING, Direction.NORTH);
        scene.block(new BlockPos(2, 0, 2), spinning).spin(30.0D, 235.0D, 0.0F, 3600.0F);

        scene.gauge(60.0D, 230.0D, 0.05D, 0.95D);
        scene.caption(20.0D, 90.0D);
        scene.caption(90.0D, 160.0D);
        scene.caption(160.0D, 235.0D);
        return scene;
    }

    private static BlockState assemblerState(final boolean leverRaised) {
        return AstroDock.PHYSICS_ASSEMBLER.get().defaultBlockState()
                .setValue(PhysicsAssemblerBlock.FACING, Direction.DOWN)
                .setValue(PhysicsAssemblerBlock.LEVER_RAISED, leverRaised);
    }

    private static BlockState coilState(final Direction facing) {
        return AstroDock.COIL.get().defaultBlockState().setValue(CoilBlock.FACING, facing);
    }

    private static void floor(final GuideScene scene) {
        final BlockState ground = Blocks.DEEPSLATE_TILES.defaultBlockState();
        for (int x = -FLOOR_RADIUS; x <= FLOOR_RADIUS; x++) {
            for (int z = -FLOOR_RADIUS; z <= FLOOR_RADIUS; z++) {
                final boolean edge = Math.abs(x) == FLOOR_RADIUS && Math.abs(z) == FLOOR_RADIUS;
                if (edge) {
                    continue;
                }
                scene.block(new BlockPos(2 + x, FLOOR_Y, 2 + z), ground);
            }
        }
    }
}
