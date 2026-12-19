package dev.astrodock.event;

import dev.astrodock.block.MechanicalBearingBlock;
import dev.astrodock.block.MechanicalBearingBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Vector3d;

/** Plays vanilla block sounds at the world-space position of blocks inside Sable sub-levels. */
public final class PhysicalBlockInteractionSounds {
    @SubscribeEvent
    public void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        BlockPos pos = event.getPos();
        SubLevel subLevel = Sable.HELPER.getContaining(level, pos);
        if (subLevel == null) {
            return;
        }

        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }

        SoundType sound = state.getSoundType();
        playAtSubLevelBlock(level, subLevel, pos, sound.getHitSound(),
                sound.getVolume() * 0.5F, sound.getPitch() * 0.8F);
    }

    @SubscribeEvent
    public void onBreakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        BlockPos pos = event.getPos();
        SubLevel subLevel = Sable.HELPER.getContaining(level, pos);
        if (subLevel == null) {
            return;
        }

        // A bearing on a sub-level may never see Block#onRemove, which is what normally releases its
        // rotating block. Break the attachment here as well; the bearing guards against doing it twice.
        if (event.getState().getBlock() instanceof MechanicalBearingBlock
                && level.getBlockEntity(pos) instanceof MechanicalBearingBlockEntity bearing) {
            bearing.onBearingRemoved(event.getState().getValue(MechanicalBearingBlock.FACING));
        }

        SoundType sound = event.getState().getSoundType();
        playAtSubLevelBlock(level, subLevel, pos, sound.getBreakSound(),
                (sound.getVolume() + 1.0F) * 0.5F, sound.getPitch() * 0.8F);
    }

    private static void playAtSubLevelBlock(ServerLevel level, SubLevel subLevel, BlockPos plotPos,
                                             net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
        Vector3d worldPos = new Vector3d(plotPos.getX() + 0.5, plotPos.getY() + 0.5, plotPos.getZ() + 0.5);
        subLevel.logicalPose().transformPosition(worldPos);
        level.playSound(null, worldPos.x, worldPos.y, worldPos.z, sound, SoundSource.BLOCKS, volume, pitch);
    }
}
