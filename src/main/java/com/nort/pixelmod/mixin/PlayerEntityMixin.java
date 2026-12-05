package com.nort.pixelmod.mixin;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.module.PlayerPhysics;
import com.nort.pixelmod.module.PlayerTransformation;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerEntity.class)
public abstract class PlayerEntityMixin {

    /**
     * Applies the PixelMod hitbox after vanilla calculated its own.
     * Vanilla keeps its "vanilla" size (baby/attributes) and we simply override it.
     */
    @Inject(method = "getDimensions", at = @At("RETURN"), cancellable = true)
    private void pixelmod$getDimensions(net.minecraft.entity.EntityPose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        PlayerPixels pixels = PixelAttachments.peek(self);
        if (pixels == null || pixels.getFormType() == PixelForm.HUMAN) {
            return;
        }
        World world = self.getWorld();
        EntityDimensions dimensions = PlayerPhysics.dimensionsFor(world, pixels.getForm());
        if (dimensions != null) {
            cir.setReturnValue(dimensions);
        }
    }

    /** Fall damage handling: shatter animation + damage caps for special forms. */
    @Inject(method = "handleFallDamage", at = @At("HEAD"), cancellable = true)
    private void pixelmod$handleFallDamage(double fallDistance, float damagePerDistance, DamageSource damageSource, CallbackInfoReturnable<Boolean> cir) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        PlayerPixels pixels = PixelAttachments.peek(self);
        if (pixels == null || pixels.getFormType() == PixelForm.HUMAN) {
            return;
        }
        if (self.getWorld().isClient() || !(self instanceof ServerPlayerEntity serverPlayer)) {
            return;
        }
        PlayerTransformation.onLanded(serverPlayer, fallDistance);
        PixelForm form = pixels.getFormType();
        if (form == PixelForm.PUDDLE || form == PixelForm.BOAT) {
            self.fallDistance = 0.0D;
            cir.setReturnValue(false);
        }
    }
}
