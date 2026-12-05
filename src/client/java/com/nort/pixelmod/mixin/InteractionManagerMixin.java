package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.net.ClientNetworking;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Right-click on a mob while the ability is active copies it instead of interacting with it.
 *
 * <p>This runs before the vanilla interaction packet is sent, so villager trading screens, cow
 * milking, saddling, shearing, breeding items and so on can never trigger while the player is
 * transformed. The server still validates the copy request (range, supported entity, cooldown).</p>
 */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class InteractionManagerMixin {

    @Inject(method = "interactEntity(Lnet/minecraft/entity/player/PlayerEntity;Lnet/minecraft/entity/Entity;Lnet/minecraft/util/Hand;)Lnet/minecraft/util/ActionResult;",
            at = @At("HEAD"), cancellable = true)
    private void pixelmod$copyMob(PlayerEntity player, Entity entity, Hand hand,
                                  CallbackInfoReturnable<ActionResult> cir) {
        if (hand != Hand.MAIN_HAND || !(entity instanceof LivingEntity)) {
            return;
        }
        if (entity.isSpectator() || entity instanceof PlayerEntity) {
            return;
        }
        PixelForm form = PixelAttachments.formOfClient(player.getId());
        if (form == PixelForm.HUMAN) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != player || client.world == null) {
            return;
        }
        // Suppress vanilla interaction and ask the server to copy the mob.
        ClientNetworking.sendMobCopy(entity.getId());
        player.swingHand(hand);
        cir.setReturnValue(ActionResult.SUCCESS);
    }
}
