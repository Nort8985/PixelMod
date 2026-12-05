package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.util.Identifier;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached {@link RenderLayer} factories for voxel textures.
 *
 * <p>Everything renders through vanilla entity render types, which keeps lighting, fog,
 * the enchantment glint and Iris/shader-pack integration identical to normal entities.</p>
 */
public final class VoxelTextures {
    private static final Map<Identifier, RenderLayer> CUTOUT = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderLayer> TRANSLUCENT = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderLayer> EMISSIVE = new ConcurrentHashMap<>();

    private VoxelTextures() {
    }

    /** Cutout layer with outline support (matches the vanilla player model). */
    public static RenderLayer cutout(Identifier texture) {
        return CUTOUT.computeIfAbsent(texture, id -> RenderLayers.entityCutoutNoCull(id, true));
    }

    /** Translucent layer, used for water, glint overlays and fading dissolve. */
    public static RenderLayer translucent(Identifier texture) {
        return TRANSLUCENT.computeIfAbsent(texture, id -> RenderLayers.entityTranslucent(id, true));
    }

    /** Emissive translucent layer for eyes / glint. */
    public static RenderLayer emissive(Identifier texture) {
        return EMISSIVE.computeIfAbsent(texture, id -> RenderLayers.entityTranslucentEmissive(id, true));
    }

    public static RenderLayer armor(Identifier texture) {
        return RenderLayers.armorCutoutNoCull(texture);
    }

    public static void clear() {
        CUTOUT.clear();
        TRANSLUCENT.clear();
        EMISSIVE.clear();
    }
}
