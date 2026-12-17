package dev.astrodock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ported from Create Simulated's RedstoneAccumulatorBlockEntity (MIT, Simulated Team).
 * Stores an analog signal: the back input increments it, side inputs decrement it,
 * once per change interval. The scroll-value panel of Create is replaced with a
 * sneak-use interval cycle; clipboard/goggle integrations were dropped.
 */
public class RedstoneAccumulatorBlockEntity extends BlockEntity {
    private static final int[] DELAYS = {10, 20, 60, 200, 600, 1200, 3600, 7200};

    public int outputSignal;
    public int delayTicks;
    public int delay = 10;

    public RedstoneAccumulatorBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.REDSTONE_ACCUMULATOR_ENTITY.get(), pos, state);
    }

    public void serverTick() {
        if (this.level == null) {
            return;
        }

        final Direction facing = this.getBlockState().getValue(RedstoneAccumulatorBlock.FACING);
        final boolean backSignal = this.getBlockState().getValue(RedstoneAccumulatorBlock.POWERED);
        final boolean sideSignal = this.getBlockState().getValue(RedstoneAccumulatorBlock.SIDE_POWERED);

        if (backSignal && sideSignal) {
            return;
        }
        if (!backSignal && !sideSignal) {
            this.delayTicks = 0;
        }

        int tempSignal = this.outputSignal;
        if (this.delayTicks >= this.delay) {
            if (backSignal) {
                tempSignal++;
                this.delayTicks = 0;
            } else if (sideSignal) {
                tempSignal--;
                this.delayTicks = 0;
            }

            if (tempSignal != this.outputSignal) {
                this.setOutputSignal(tempSignal);
            }
        } else {
            this.delayTicks = Math.min(this.delayTicks + 1, this.delay);
            this.level.updateNeighborsAt(this.worldPosition, this.getBlockState().getBlock());
            this.level.updateNeighborsAt(this.worldPosition.relative(facing), this.getBlockState().getBlock());
        }
    }

    public void setOutputSignal(final int output) {
        final boolean update = output != this.outputSignal;
        this.outputSignal = Mth.clamp(output, 0, 15);
        if (update) {
            this.updateFacingBlock();
        }
    }

    private void updateFacingBlock() {
        if (this.level == null) {
            return;
        }
        final Block block = this.getBlockState().getBlock();
        this.level.updateNeighborsAt(this.worldPosition, block);
        this.level.updateNeighborsAt(this.worldPosition.relative(this.getBlockState().getValue(RedstoneAccumulatorBlock.FACING).getOpposite()), block);
    }

    public void cycleDelay(final Player player) {
        int index = 0;
        for (int i = 0; i < DELAYS.length; i++) {
            if (DELAYS[i] == this.delay) {
                index = i;
                break;
            }
        }
        this.delay = DELAYS[(index + 1) % DELAYS.length];
        this.delayTicks = 0;
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
        player.displayClientMessage(Component.translatable("astrodock.delay", format(this.delay)), true);
    }

    private static String format(final int value) {
        if (value < 20) {
            return value + "t";
        }
        if (value < 20 * 60) {
            return (value / 20) + "s";
        }
        return (value / 20 / 60) + "m";
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("OutputSignal", this.outputSignal);
        tag.putInt("DelayTicks", this.delayTicks);
        tag.putInt("Delay", this.delay);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.outputSignal = tag.getInt("OutputSignal");
        this.delayTicks = tag.getInt("DelayTicks");
        this.delay = tag.contains("Delay") ? tag.getInt("Delay") : 10;
    }
}
