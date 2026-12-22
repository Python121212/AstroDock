package com.python121212.astrodock.block;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.block.entity.ThrusterBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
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
