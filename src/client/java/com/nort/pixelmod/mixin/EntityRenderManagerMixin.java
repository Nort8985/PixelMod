package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.render.voxel.VoxelModelCache;
import net.minecraft.client.render.entity.EntityRenderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drops every cached voxel body when the renderer reloads (resource pack change, skin refresh).
 *
 * <p>Vanilla reloads the entity renderers and the player skin cache together; the voxel bodies are
 * derived from those textures, so they must be dropped at the same moment or a stale skin would
 * survive a resource reload.</p>
 */
@Mixin(EntityRenderManager.class)
public abstract class EntityRenderManagerMixin {

    @Inject(method = "reload", at = @At("HEAD"))
    private void pixelmod$clearVoxelCaches(CallbackInfo ci) {
        VoxelModelCache.clear();
    }
}
