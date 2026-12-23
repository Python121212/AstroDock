package com.python121212.astrodock.block;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.block.entity.ThrusterBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A directional thruster: while it receives a redstone signal, it pushes
 * the physicalized structure it belongs to along its FACING direction
 * (see {@link ThrusterBlockEntity}). The same class backs both blocks:
 * the normal thruster and the big high-output engine, which only differs
 * in its thrust strength. Placed outside a sub-level it does nothing
 * physical (only exhaust particles when powered) — it must be assembled
 * into a structure with the Physics Assembler (or Super Glue) first.
 */
public class ThrusterBlock extends Block implements EntityBlock {
    // Thrust direction (the direction the structure is pushed toward).
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;

    // Acceleration (m/s^2) applied to the containing body at full signal.
    private final double thrust;

    public ThrusterBlock(Properties properties, double thrust) {
        super(properties);
        this.thrust = thrust;
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.SOUTH));
    }

    public double getThrust() {
        return this.thrust;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        // The body and back plate are full 16x16 so a thruster sits flush
        // with neighbouring blocks like a wall segment, but the nozzle
        // steps (collar / flange / tip) are inset on every side and even
        // stick out of the cell (and are smaller than the engine's).
        // Occluding with the default full cube made the mesher cull
        // neighbouring blocks' faces behind the inset nozzle steps,
        // leaving see-through holes when a thruster is placed next to a
        // wall, ground or another thruster.
        // An empty occlusion shape keeps every neighbouring face drawn
        // (the model's own faces are still hidden by depth testing), and
        // lighting is unaffected since isOpaque is left untouched.
        return Shapes.empty();
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // Thrust points away from the block that was clicked (any of the six directions).
        return this.defaultBlockState()
                .setValue(FACING, context.getClickedFace().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ThrusterBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (type == AstroDock.THRUSTER_TYPE.get()) {
            return (lvl, pos, s, be) -> ((ThrusterBlockEntity) be).tick();
        }
        return null;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }
}
