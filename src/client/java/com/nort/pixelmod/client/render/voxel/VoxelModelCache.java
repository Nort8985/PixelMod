package com.nort.pixelmod.client.render.voxel;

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
 * <p>Voxels are produced in part-local space, so the cached body never has to be rebuilt for
 * animation: {@code setAngles} poses the shared vanilla model every frame and the renderer applies
 * each part's live matrix. Only appearance changes (skin, armor, dye, trim, glint) invalidate the
 * cache.</p>
 */
public final class VoxelModelCache {
    public static final int SKIN_BUDGET = 1600;
    public static final int ARMOR_BUDGET = 900;
    public static final int TRIM_BUDGET = 400;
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

    public static int cachedCount() {
        return CACHE.size();
    }

    /** Ages out bodies of players that have not been drawn for a while. */
    public static void tick() {
        if (++frames % 20 != 0) {
            return;
        }
        Iterator<Entry> it = CACHE.values().iterator();
        while (it.hasNext()) {
            if (++it.next().idle > MAX_IDLE) {
                it.remove();
            }
        }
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

    /** The shared player model; slim and wide differ only by the thin-arms flag. */
    public static PlayerEntityModel model(boolean slim) {
        if (wideModel == null) {
            ModelPart base = MinecraftClient.getInstance().getLoadedEntityModels()
                    .getModelPart(EntityModelLayers.PLAYER);
            wideModel = new PlayerEntityModel(base, false);
            slimModel = new PlayerEntityModel(
                    MinecraftClient.getInstance().getLoadedEntityModels()
                            .getModelPart(EntityModelLayers.PLAYER), true);
        }
        return slim ? slimModel : wideModel;
    }

    /** Real equipment geometry root of a slot (the player equipment layers). */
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
        var skinImage = VoxelModelBuilder.readTexture(appearance.skin());
        if (skinImage == null) {
            return null;
        }
        List<VoxelModel.Group> groups = new ArrayList<>();
        List<VoxelModel.Pass> passes = new ArrayList<>(6);
        int total = 0;

        // Pass 0: the skin itself.
        PlayerEntityModel model = model(appearance.slim());
        model.resetTransforms();
        int skinPass = passes.size();
        int skinMade = VoxelModelBuilder.collectPartPass(model.getRootPart(), skinPass,
                VoxelModelBuilder.TextureSource.of(skinImage, 0xFFFFFFFF), SKIN_BUDGET, groups);
        if (skinMade > 0) {
            passes.add(new VoxelModel.Pass(VoxelTextures.cutout(appearance.skin()), false, appearance.skin()));
            total += skinMade;
        } else {
            groups.clear();
        }

        // Armor passes: real equipment layers, real textures, real dye tints.
        int armorLeft = ARMOR_BUDGET;
        for (int slot = 0; slot < 4; slot++) {
            ItemStack stack = stackFor(appearance, slot);
            if (stack == null || stack.isEmpty() || armorLeft <= 0) {
                continue;
            }
            List<ArmorVoxelColors.Layer> layers = ArmorVoxelColors.layersFor(stack);
            boolean glint = ArmorVoxelColors.hasGlint(stack);
            for (ArmorVoxelColors.Layer layer : layers) {
                var armorImage = VoxelModelBuilder.readTexture(layer.texture());
                if (armorImage == null) {
                    continue;
                }
                ModelPart root = armorRoot(slot);
                int passIndex = passes.size();
                List<VoxelModel.Group> temp = new ArrayList<>();
                int made = VoxelModelBuilder.collectPartPass(root, passIndex,
                        VoxelModelBuilder.TextureSource.of(armorImage, layer.tint()),
                        Math.min(armorLeft, 260), temp);
                if (made == 0) {
                    continue;
                }
                passes.add(new VoxelModel.Pass(VoxelTextures.armor(layer.texture()), glint, layer.texture()));
                groups.addAll(temp);
                armorLeft -= made;
                total += made;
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
            var atlas = VoxelModelBuilder.readTexture(sprite.getAtlasId());
            if (atlas == null) {
                continue;
            }
            int passIndex = passes.size();
            List<VoxelModel.Group> temp = new ArrayList<>();
            int made = VoxelModelBuilder.collectPartPass(armorRoot(slot), passIndex,
                    VoxelModelBuilder.TextureSource.ofSprite(sprite, atlas, 0xFFFFFFFF), TRIM_BUDGET, temp);
            if (made == 0) {
                continue;
            }
            passes.add(new VoxelModel.Pass(trim.layer(), false, sprite.getAtlasId()));
            groups.addAll(temp);
            total += made;
        }

        if (groups.isEmpty() || passes.isEmpty()) {
            return null;
        }
        return new VoxelModel(List.copyOf(groups), List.copyOf(passes), total,
                VoxelModelBuilder.bounds(groups));
    }

    private static ItemStack stackFor(PlayerAppearance appearance, int slot) {
        return switch (slot) {
            case 0 -> appearance.head();
            case 1 -> appearance.chest();
            case 2 -> appearance.legs();
            default -> appearance.feet();
        };
    }

    /** Render layer of a pass, used by the renderer. */
    public static RenderLayer layerOf(VoxelModel model, int pass) {
        return pass >= 0 && pass < model.passes().size() ? model.passes().get(pass).layer() : null;
    }

    private static final class Entry {
        long hash;
        VoxelModel model;
        boolean slim;
        int idle;
    }
}
