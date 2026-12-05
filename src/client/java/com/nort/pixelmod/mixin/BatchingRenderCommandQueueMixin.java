package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.render.VoxelPlayerRenderer;
import net.minecraft.client.model.Model;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.command.BatchingRenderCommandQueue;
import net.minecraft.client.render.command.ModelCommandRenderer;
import net.minecraft.client.render.command.RenderCommandQueue;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Swaps a transformed player's humanoid model for voxels.
 *
 * <p>This is the one place where vanilla hands over both the fully transformed matrix stack and
 * the render state: {@code LivingEntityRenderer} has already applied the entity offset, body yaw,
 * sneak/death/riptide pose, base scale and the {@code (0, -1.501, 0)} pivot when it submits the
 * model, and the armor and trim features reuse exactly the same stack and state. Dropping the
 * submission here and emitting voxels on the same queue therefore puts the voxel body in precisely
 * the vanilla position, and no transform logic has to be duplicated by the mod.</p>
 */
@Mixin(BatchingRenderCommandQueue.class)
public abstract class BatchingRenderCommandQueueMixin {

    @Inject(method = "submitModel", at = @At("HEAD"), cancellable = true)
    private <S> void pixelmod$submitVoxelBody(Model<? super S> model, S state, MatrixStack matrices,
                                              RenderLayer renderLayer, int light, int overlay,
                                              int tintedColor, Sprite sprite, int outlineColor,
                                              ModelCommandRenderer.CrumblingOverlayCommand crumbling,
                                              CallbackInfo ci) {
        if (VoxelPlayerRenderer.replaceModel((RenderCommandQueue) this, model, state, matrices,
                light, overlay, tintedColor, renderLayer)) {
            ci.cancel();
        }
    }
}
