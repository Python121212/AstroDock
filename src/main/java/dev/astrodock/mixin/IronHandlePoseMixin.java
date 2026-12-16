package dev.astrodock.mixin;

import dev.astrodock.client.IronHandleClient;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Renders the same two-handed grip for local and remote players holding an iron handle. */
@Mixin(HumanoidModel.class)
public abstract class IronHandlePoseMixin<T extends LivingEntity> {
    @Inject(method = "setupAnim*", at = @At("RETURN"))
    private void astrodock$ironHandlePose(final T entity, final float limbSwing, final float limbSwingAmount,
                                          final float ageInTicks, final float netHeadYaw, final float headPitch,
                                          final CallbackInfo ci) {
        if (!(entity instanceof Player player) || !IronHandleClient.holding(player.getUUID())) {
            return;
        }
        final HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        model.leftArm.zRot = 0.0F;
        model.rightArm.zRot = 0.0F;
        model.leftArm.xRot = (float) Math.toRadians(-80.0) + model.head.xRot;
        model.rightArm.xRot = (float) Math.toRadians(-80.0) + model.head.xRot;
        model.leftArm.yRot = (float) Math.toRadians(15.0);
        model.rightArm.yRot = (float) Math.toRadians(-15.0);
    }
}
