package com.nort.pixelmod.client.mixin;

import com.nort.pixelmod.client.render.voxel.VoxelPlayerRenderer;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the vanilla player model with the voxel renderer while the player is transformed.
 */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerRendererMixin {

    @Inject(method = "render(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void pixelmod$renderVoxels(PlayerEntityRenderState state, MatrixStack matrices,
                                      OrderedRenderCommandQueue queue, CameraRenderState cameraState,
                                      CallbackInfo ci) {
        PixelForm form = PixelAttachments.formOfClient(state.id);
        if (form == PixelForm.HUMAN) {
            return;
        }
        VoxelPlayerRenderer.render(state, matrices, queue, cameraState, form);
        ci.cancel();
    }
}
