package com.nort.pixelmod.mixin;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.module.PlayerPhysics;
import com.nort.pixelmod.module.PlayerTransformation;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hitbox and fall-damage hooks.
 *
 * <p>{@code LivingEntity.getDimensions} is final, so the hitbox is overridden one level lower in
 * {@code getBaseDimensions}: vanilla scaling (potion effects, baby flag) is still applied on top of
 * the form size, and {@code calculateDimensions()} then picks the value up exactly like any other
 * dimension change.</p>
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityDimensionsMixin {

    @Inject(method = "getBaseDimensions", at = @At("RETURN"), cancellable = true)
    private void pixelmod$formDimensions(EntityPose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if (!((Object) this instanceof PlayerEntity self)) {
            return;
        }
        PlayerPixels pixels = PixelAttachments.peek(self);
        if (pixels == null || pixels.getFormType() == PixelForm.HUMAN) {
            return;
        }
        EntityDimensions dimensions = PlayerPhysics.baseDimensionsFor(self.getEntityWorld(), pixels.getForm());
        if (dimensions != null) {
            cir.setReturnValue(dimensions);
        }
    }

    /** Fall damage handling: shatter animation + damage rules for the special forms. */
    @Inject(method = "handleFallDamage", at = @At("HEAD"), cancellable = true)
    private void pixelmod$handleFallDamage(double fallDistance, float damagePerDistance, DamageSource damageSource,
                                           CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof PlayerEntity self)) {
            return;
        }
        PlayerPixels pixels = PixelAttachments.peek(self);
        if (pixels == null || pixels.getFormType() == PixelForm.HUMAN) {
            return;
        }
        if (self.getEntityWorld().isClient() || !(self instanceof ServerPlayerEntity serverPlayer)) {
            return;
        }
        PixelForm form = pixels.getFormType();
        // Water forms never take fall damage.
        if (form == PixelForm.PUDDLE || form == PixelForm.BOAT) {
            self.fallDistance = 0.0D;
            cir.setReturnValue(false);
            return;
        }
        PlayerTransformation.onLanded(serverPlayer, fallDistance);
        // The swarm landing animation replaces the vanilla crunch; damage is applied by onLanded.
        cir.setReturnValue(false);
    }
}
