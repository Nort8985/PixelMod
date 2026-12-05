package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Builds and caches voxel bodies for every visible player.
 *
 * <p>Expensive work (walking the model tree, sampling textures) only happens when the appearance
 * changes — a new skin, different armor, another dye colour, a trim, a glint toggle. Pose changes
 * never rebuild: the shared vanilla model is re-posed every frame, exactly like vanilla does, so
 * limb swing and head rotation stay in perfect sync and cost nothing extra.</p>
 */
public final class VoxelModelCache {
    public static final int SKIN_BUDGET = 2400;
    public static final int ARMOR_BUDGET = 1600;
    public static final int TRIM_BUDGET = 600;
    private static final int MAX_IDLE = 120;

    private static final Map<Integer, Entry> CACHE = new HashMap<>();
    private static PlayerEntityModel wideModel;
    private static PlayerEntityModel slimModel;
    private static int frames;

    private VoxelModelCache() {
    }

    public static void clear() {
        CACHE.clear();
        wideModel = null;
        slimModel = null;
        VoxelTextures.clear();
    }

    public static void evict(int entityId) {
        CACHE.remove(entityId);
    }

    /** Ages out entries of players that have not been drawn for a while. */
    public static void tick() {
        if (++frames % 20 != 0) {
            return;
        }
        Iterator<Entry> it = CACHE.values().iterator();
        while (it.hasNext()) {
            Entry entry = it.next();
            if (++entry.idle > MAX_IDLE) {
                it.remove();
            }
        }
    }

    public static int cachedCount() {
        return CACHE.size();
    }

    public static boolean isSlim(int entityId) {
        Entry entry = CACHE.get(entityId);
        return entry != null && entry.slim;
    }

    /** Voxel body of a player, or null when the skin is not loaded yet (retried next frame). */
    public static VoxelModel get(PlayerEntityRenderState state) {
        PlayerAppearance appearance = PlayerAppearance.of(state);
        long hash = appearance.staticHash();
        Entry entry = CACHE.get(state.id);
        if (entry != null && entry.hash == hash && entry.model != null) {
            entry.idle = 0;
            return entry.model;
        }
        VoxelModel model = build(appearance);
        if (model == null) {
            return null;
        }
        if (entry == null) {
            entry = new Entry();
            CACHE.put(state.id, entry);
        }
        entry.hash = hash;
        entry.model = model;
        entry.slim = appearance.slim();
        entry.idle = 0;
        return model;
    }

    /** Poses the shared vanilla player model for this frame and returns its root part. */
    public static ModelPart posedRoot(PlayerEntityRenderState state, boolean slim) {
        PlayerEntityModel model = model(slim);
        model.setAngles(state);
        return model.getRootPart();
    }

    public static PlayerEntityModel model(boolean slim) {
        if (wideModel == null) {
            var models = MinecraftClient.getInstance().getLoadedEntityModels();
            // One base layer drives both body types; the slim/wide difference is the thin-arms flag.
            wideModel = new PlayerEntityModel(models.getModelPart(EntityModelLayers.PLAYER), false);
            slimModel = new PlayerEntityModel(
                    MinecraftClient.getInstance().getLoadedEntityModels().getModelPart(EntityModelLayers.PLAYER), true);
        }
        return slim ? slimModel : wideModel;
    }

    /** Equipment (armor) geometry root of a slot, from the real player equipment layers. */
    public static ModelPart armorRoot(int slot) {
        var models = MinecraftClient.getInstance().getLoadedEntityModels();
        return switch (slot) {
            case 0 -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.head());
            case 1 -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.chest());
            case 2 -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.legs());
            default -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.feet());
        };
    }

    // ------------------------------------------------------------------ building

    private static VoxelModel build(PlayerAppearance appearance) {
        NativeImage skinImage = VoxelModelBuilder.readTexture(appearance.skin());
        if (skinImage == null) {
            return null;
        }
        List<VoxelModelBuilder.PassSource> sources = new ArrayList<>(6);

        // Pass 0: the skin itself, drawn with the vanilla cutout layer.
        PlayerEntityModel model = model(appearance.slim());
        model.resetTransforms();
        sources.add(VoxelModelBuilder.PassSource.of(model.getRootPart(), skinImage, 0xFFFFFFFF,
                SKIN_BUDGET, VoxelTextures.cutout(appearance.skin()), false, appearance.skin()));

        // Armor: real equipment layers, real textures, real dye colours.
        int budgetLeft = ARMOR_BUDGET;
        for (int slot = 0; slot < 4; slot++) {
            ItemStack stack = stackFor(appearance, slot);
            if (stack == null || stack.isEmpty() || budgetLeft <= 0) {
                continue;
            }
            List<ArmorVoxelColors.Layer> layers = ArmorVoxelColors.layersFor(stack);
            boolean glint = ArmorVoxelColors.hasGlint(stack);
            for (ArmorVoxelColors.Layer layer : layers) {
                NativeImage armorImage = VoxelModelBuilder.readTexture(layer.texture());
                if (armorImage == null) {
                    continue;
                }
                VoxelModelBuilder.PassSource source = VoxelModelBuilder.PassSource.of(
                        armorRoot(slot), armorImage, layer.tint(), Math.min(budgetLeft, 500),
                        VoxelTextures.armor(layer.texture()), glint, layer.texture());
                int made = source.collect(sources.size(), new ArrayList<>());
                if (made == 0) {
                    continue;
                }
                budgetLeft -= made;
                sources.add(source);
            }
        }

        // Trim overlay: sampled from the real armor-trim atlas sprite.
        for (int slot = 0; slot < 4; slot++) {
            ItemStack stack = stackFor(appearance, slot);
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ArmorVoxelColors.TrimSprite trim = ArmorVoxelColors.trimSprite(stack);
            if (trim == null) {
                continue;
            }
            Sprite sprite = trim.sprite();
            if (VoxelModelBuilder.readTexture(sprite.getAtlasId()) == null) {
                continue;
            }
            sources.add(VoxelModelBuilder.PassSource.sprite(armorRoot(slot), sprite, 0xFFFFFFFF,
                    TRIM_BUDGET, trim.layer(), appearance.skin()));
        }

        VoxelModel built = VoxelModelBuilder.build(sources);
        return built.isEmpty() ? null : built;
    }

    private static ItemStack stackFor(PlayerAppearance appearance, int slot) {
        return switch (slot) {
            case 0 -> appearance.head();
            case 1 -> appearance.chest();
            case 2 -> appearance.legs();
            default -> appearance.feet();
        };
    }

    private static final class Entry {
        long hash;
        VoxelModel model;
        boolean slim;
        int idle;
    }
}
