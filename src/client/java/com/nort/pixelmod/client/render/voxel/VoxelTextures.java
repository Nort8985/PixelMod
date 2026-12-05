package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.util.Identifier;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached {@link RenderLayer} factories.
 *
 * <p>All layers are vanilla entity render types, which keeps lighting, fog, the enchantment glint
 * and Iris/other shader packs working exactly as for vanilla entities. The vanilla factories are
 * memoised per identifier already, the extra cache here only avoids repeated map lookups in the
 * per-frame draw path.</p>
 */
public final class VoxelTextures {
    private static final Map<Identifier, RenderLayer> CUTOUT = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderLayer> TRANSLUCENT = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderLayer> ARMOR = new ConcurrentHashMap<>();

    private VoxelTextures() {
    }

    /** Alpha-tested layer with outline support (player skins). */
    public static RenderLayer cutout(Identifier texture) {
        return CUTOUT.computeIfAbsent(texture, id -> RenderLayers.entityCutoutNoCull(id, true));
    }

    /** Alpha-blended layer used for water, glint and the dissolve fade. */
    public static RenderLayer translucent(Identifier texture) {
        return TRANSLUCENT.computeIfAbsent(texture, id -> RenderLayers.entityTranslucent(id, true));
    }

    /** Armor layer (alpha tested, no back-face culling, no outline). */
    public static RenderLayer armor(Identifier texture) {
        return ARMOR.computeIfAbsent(texture, RenderLayers::armorCutoutNoCull);
    }

    public static void clear() {
        CUTOUT.clear();
        TRANSLUCENT.clear();
        ARMOR.clear();
    }
}
