package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.render.VoxelRenderContext;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Publishes the player render state for the duration of the vanilla render call.
 *
 * <p>The actual replacement happens in {@code RenderCommandQueueMixin#submitModelPart}: vanilla
 * submits every model part with a matrix stack that already contains all of its transform logic,
 * so the voxels are emitted exactly where the humanoid model would have been drawn.</p>
 */
@Mixin(LivingEntityRenderer.class)
public abstract class PlayerRendererVoxelMixin {

    @Inject(method = "render", at = @At("HEAD"))
    private void pixelmod$begin(LivingEntityRenderState state, MatrixStack matrices,
                                OrderedRenderCommandQueue queue, CameraRenderState cameraState, CallbackInfo ci) {
        if (state instanceof PlayerEntityRenderState player
                && PixelAttachments.formOfClient(player.id) != PixelForm.HUMAN) {
            VoxelRenderContext.begin(player);
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void pixelmod$end(LivingEntityRenderState state, MatrixStack matrices,
                              OrderedRenderCommandQueue queue, CameraRenderState cameraState, CallbackInfo ci) {
        VoxelRenderContext.end();
    }
}
