package dev.astrodock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ported from Create Simulated's RedstoneInductorBlockEntity (MIT, Simulated Team):
 * the output signal slews one step toward the input signal per interval, so the
 * output changes smoothly over time. Interval 0 copies the input after a short
 * pause. Create's scroll panel is replaced by a sneak-use cycle.
 */
public class RedstoneInductorBlockEntity extends BlockEntity {
    private static final int[] DELAYS = {0, 1, 5, 10, 20, 60, 200, 600, 1200, 3600, 7200};

    public int outputSignal;
    public int delayTicks;
    public int delay = 10;

    public RedstoneInductorBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.REDSTONE_INDUCTOR_ENTITY.get(), pos, state);
    }

    public void updateSignal() {
        this.updateFacingBlock();
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    public void serverTick() {
        if (this.level == null || this.level.isClientSide) {
            return;
        }

        final RedstoneInductorBlock block = (RedstoneInductorBlock) this.getBlockState().getBlock();
        final int backSignal = block.getBackSignal(this.level, this.worldPosition, this.getBlockState());
        int tempPower = this.outputSignal;

        final boolean powered = this.getBlockState().getValue(RedstoneInductorBlock.POWERED);

        if (tempPower == 0 && !powered) {
            this.delayTicks = 0;
        }

        if (this.delay != 0 && this.delayTicks >= this.delay) {
            this.delayTicks = 0;

            if (tempPower > backSignal) {
                tempPower--;
            }
            if (tempPower < backSignal) {
                tempPower++;
            }
        } else if (this.delay == 0 && this.delayTicks > 2) {
            this.delayTicks = 0;
            tempPower = backSignal;
        }

        this.delayTicks++;
        if (this.outputSignal != tempPower) {
            this.outputSignal = tempPower;
            this.updateFacingBlock();
        }
    }

    private void updateFacingBlock() {
        if (this.level == null) {
            return;
        }
        final Block block = this.getBlockState().getBlock();
        this.level.updateNeighborsAt(this.worldPosition, block);
        this.level.updateNeighborsAt(this.worldPosition.relative(this.getBlockState().getValue(RedstoneInductorBlock.FACING).getOpposite()), block);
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
        this.updateSignal();
        player.displayClientMessage(Component.translatable("astrodock.delay", format(this.delay)), true);
    }

    private static String format(final int value) {
        if (value == 0) {
            return Component.translatable("astrodock.inductor.copy").getString();
        }
        if (value <= 60) {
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
