package dev.astrodock.mixin;

import dev.astrodock.IronFloatTestWater;
import net.minecraft.client.Camera;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sable deliberately keeps world-water fog in occluded regions; an intact AstroDock hull must not. */
@Mixin(value = Camera.class, priority = 1100)
public abstract class CameraWaterFogMixin {
    @Shadow private Vec3 position;
    @Shadow private BlockGetter level;

    @Inject(method = "getFluidInCamera", at = @At("RETURN"), cancellable = true)
    private void astrodock$hideWorldWaterFog(final CallbackInfoReturnable<FogType> cir) {
        if (cir.getReturnValue() == FogType.WATER && this.level instanceof Level world
                && IronFloatTestWater.cameraInDryInterior(world, this.position)) {
            cir.setReturnValue(FogType.NONE);
        }
    }
}
