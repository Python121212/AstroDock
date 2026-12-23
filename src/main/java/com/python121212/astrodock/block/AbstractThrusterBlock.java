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
 * Common behaviour of the directional thrust blocks: while they receive
 * a redstone signal, they push the physicalized structure they belong to
 * along their FACING direction (see {@link ThrusterBlockEntity}).
 * Subclasses register their own default state, since the connection-aware
 * {@link ThrusterBlock} has extra properties the full-size
 * {@link NozzleBlock} does not.
 */
public abstract class AbstractThrusterBlock extends Block implements EntityBlock {
    // Thrust direction (the direction the structure is pushed toward).
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;

    // Acceleration (m/s^2) applied to the containing body at full signal.
    private final double thrust;

    protected AbstractThrusterBlock(Properties properties, double thrust) {
        super(properties);
        this.thrust = thrust;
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
        // The nozzle steps are inset and stick out of the cell, so the
        // default full-cube occlusion would cull neighbouring blocks'
        // faces behind them. Keep it empty (see ThrusterBlock).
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
