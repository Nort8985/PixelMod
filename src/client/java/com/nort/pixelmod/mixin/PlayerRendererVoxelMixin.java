package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.render.VoxelPlayerRenderer;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the vanilla player model with the voxel swarm while a player is transformed.
 *
 * <p>Injects into {@code LivingEntityRenderer.render}, which draws both the model and all feature
 * renderers (armor, cape, held items). Transformed players get the voxel body submitted and the
 * whole vanilla pass cancelled, so nothing from the humanoid model leaks through. Normal players
 * are untouched.</p>
 */
@Mixin(LivingEntityRenderer.class)
public abstract class PlayerRendererVoxelMixin {

    @Inject(
            method = "render(Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;"
                    + "Lnet/minecraft/client/util/math/MatrixStack;"
                    + "Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;"
                    + "Lnet/minecraft/client/render/state/CameraRenderState;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void pixelmod$renderVoxelBody(net.minecraft.client.render.entity.state.LivingEntityRenderState rawState, MatrixStack matrices,
                                          OrderedRenderCommandQueue queue, CameraRenderState cameraState,
                                          CallbackInfo ci) {
        if (!(rawState instanceof PlayerEntityRenderState state)) {
            return;
        }
        if (PixelAttachments.formOfClient(state.id) == PixelForm.HUMAN) {
            return;
        }
        VoxelPlayerRenderer.render(state, matrices, queue, cameraState);
        ci.cancel();
    }
}
