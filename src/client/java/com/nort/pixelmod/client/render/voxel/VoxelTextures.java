package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.util.Identifier;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Cached {@link RenderLayer} factories for voxel textures (owned by the texture, not the model). */
public final class VoxelTextures {
    public static final Identifier SKIN_LAYER = Identifier.of("pixelmod", "voxel_skin");
    private static final Map<Identifier, RenderLayer> CUTOUT_CACHE = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderLayer> TRANSLUCENT_CACHE = new ConcurrentHashMap<>();

    private VoxelTextures() {
    }

    public static RenderLayer cutout(Identifier texture) {
        return CUTOUT_CACHE.computeIfAbsent(texture, RenderLayers::entityCutoutNoCull);
    }

    public static RenderLayer translucent(Identifier texture) {
        return TRANSLUCENT_CACHE.computeIfAbsent(texture, id -> RenderLayers.entityTranslucent(id));
    }

    /** Layer for water: uses the vanilla water render type so shader packs treat it as water. */
    public static RenderLayer water(Identifier texture, boolean animated) {
        RenderLayer layer = RenderLayers.entityTranslucent(texture);
        if (layer == null) {
            return translucent(MinecraftClient.getInstance().getTextureManager() != null ? texture : texture);
        }
        return layer;
    }

    public static void clear() {
        CUTOUT_CACHE.clear();
        TRANSLUCENT_CACHE.clear();
    }
}
