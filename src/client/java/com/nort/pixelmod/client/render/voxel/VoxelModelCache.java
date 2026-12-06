package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Builds and caches voxel bodies for every visible player.
 *
 * <p>Voxels are produced in part-local space, so a cached body never has to be rebuilt for
 * animation: {@code setAngles} poses the shared vanilla models every frame and the renderer applies
 * each part's live matrix. Only appearance changes (skin, armor, dye, trim, glint) invalidate the
 * cache.</p>
 */
public final class VoxelModelCache {
    public static final int SKIN_BUDGET = 1600;
    public static final int ARMOR_BUDGET = 900;
    public static final int TRIM_BUDGET = 400;
    private static final int ARMOR_SLOT_BUDGET = 260;
    private static final int MAX_IDLE = 120;

    private static final Map<Integer, Entry> CACHE = new HashMap<>();
    private static PlayerEntityModel wideModel;
    private static PlayerEntityModel slimModel;
    private static BipedEntityModel<PlayerEntityRenderState>[] armorModels;
    private static VoxelRenderer.PartMatrices lastPosed = new VoxelRenderer.PartMatrices();
    private static int frames;
    private static int misses;

    private VoxelModelCache() {
    }

    public static void clear() {
        CACHE.clear();
        wideModel = null;
        slimModel = null;
        armorModels = null;
        lastPosed = new VoxelRenderer.PartMatrices();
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

    /** Voxel body of a player, or null while the skin is not loaded yet (retried next frame). */
    public static VoxelModel get(PlayerEntityRenderState state) {
        PlayerAppearance appearance = PlayerAppearance.of(state);
        long hash = appearance.staticHash();
        Entry entry = CACHE.get(state.id);
        if (entry != null && entry.hash == hash && entry.model != null) {
            entry.idle = 0;
            return entry.model;
        }
        VoxelModel built = build(appearance);
        if (built == null) {
            misses++;
            if (misses == 1 || misses % 200 == 0) {
                com.nort.pixelmod.PixelMod.LOGGER.warn(
                        "[PixelMod] could not voxelise player {} (skin {}): {} misses so far",
                        state.id, appearance.skin(), misses);
            }
            return null;
        }
        misses = 0;
        if (entry == null) {
            entry = new Entry();
            CACHE.put(state.id, entry);
        }
        entry.hash = hash;
        entry.model = built;
        entry.idle = 0;
        return built;
    }

    /** Live part matrices of the most recently posed player. */
    public static VoxelRenderer.PartMatrices posedMatrices() {
        return lastPosed;
    }

    /** Root part of the shared body model. */
    public static ModelPart posedRoot(PlayerEntityRenderState state) {
        return bodyModel(isSlim(state)).getRootPart();
    }

    /**
     * Poses every model this player's voxels follow and caches their live part matrices.
     *
     * <p>One {@code setAngles} for the skin body and one per armour model in use, so voxels of every
     * pass animate exactly like the vanilla model they were cut from.</p>
     */
    public static void posed(PlayerEntityRenderState state, VoxelModel voxel) {
        VoxelRenderer.PartMatrices matrices = new VoxelRenderer.PartMatrices();
        MatrixStack stack = new MatrixStack();

        PlayerEntityModel body = bodyModel(isSlim(state));
        body.setAngles(state);
        matrices.collect(body.getRootPart(), stack);

        for (int slot = 0; slot < 4; slot++) {
            if (!isFamilyUsed(voxel, familyFor(slot))) {
                continue;
            }
            BipedEntityModel<PlayerEntityRenderState> armor = armorModel(slot);
            armor.setAngles(state);
            matrices.collect(armor.getRootPart(), stack);
        }
        lastPosed = matrices;
    }

    private static boolean isFamilyUsed(VoxelModel voxel, VoxelModel.Family family) {
        for (VoxelModel.Group group : voxel.groups()) {
            if (group.family() == family) {
                return true;
            }
        }
        return false;
    }

    /** Slim arms from the render state's skin model. */
    public static boolean isSlim(PlayerEntityRenderState state) {
        return state.skinTextures.model() == PlayerSkinType.SLIM;
    }

    /** The shared player model; slim and wide differ only by the thin-arms flag. */
    public static PlayerEntityModel bodyModel(boolean slim) {
        if (wideModel == null) {
            var models = MinecraftClient.getInstance().getLoadedEntityModels();
            wideModel = new PlayerEntityModel(models.getModelPart(EntityModelLayers.PLAYER), false);
            slimModel = new PlayerEntityModel(models.getModelPart(EntityModelLayers.PLAYER), true);
        }
        return slim ? slimModel : wideModel;
    }

    /** Shared armour model of a slot, driven by the same render state as the body. */
    @SuppressWarnings("unchecked")
    private static BipedEntityModel<PlayerEntityRenderState> armorModel(int slot) {
        if (armorModels == null) {
            armorModels = new BipedEntityModel[]{
                    new BipedEntityModel<PlayerEntityRenderState>(armorRoot(0)),
                    new BipedEntityModel<PlayerEntityRenderState>(armorRoot(1)),
                    new BipedEntityModel<PlayerEntityRenderState>(armorRoot(2)),
                    new BipedEntityModel<PlayerEntityRenderState>(armorRoot(3))
            };
        }
        return armorModels[slot];
    }

    /** Real equipment geometry root of a slot. */
    public static ModelPart armorRoot(int slot) {
        var models = MinecraftClient.getInstance().getLoadedEntityModels();
        return switch (slot) {
            case 0 -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.head());
            case 1 -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.chest());
            case 2 -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.legs());
            default -> models.getModelPart(EntityModelLayers.PLAYER_EQUIPMENT.feet());
        };
    }

    /** Model family of a slot's armour geometry. */
    public static VoxelModel.Family familyFor(int slot) {
        return switch (slot) {
            case 0 -> VoxelModel.Family.ARMOR_HEAD;
            case 1 -> VoxelModel.Family.ARMOR_CHEST;
            case 2 -> VoxelModel.Family.ARMOR_LEGS;
            default -> VoxelModel.Family.ARMOR_FEET;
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
        PlayerEntityModel body = bodyModel(appearance.slim());
        body.resetTransforms();
        List<VoxelModel.Group> skinGroups = new ArrayList<>();
        int skinMade = VoxelModelBuilder.collectPartPass(body.getRootPart(), 0, VoxelModel.Family.BODY,
                VoxelModelBuilder.TextureSource.of(skinImage, 0xFFFFFFFF), SKIN_BUDGET, skinGroups);
        if (skinMade == 0) {
            return null;
        }
        passes.add(new VoxelModel.Pass(VoxelTextures.cutout(appearance.skin()), false, appearance.skin()));
        groups.addAll(skinGroups);
        total += skinMade;

        // Armour passes: real equipment geometry, real textures, real dye tints.
        int armorLeft = ARMOR_BUDGET;
        for (int slot = 0; slot < 4; slot++) {
            ItemStack stack = stackFor(appearance, slot);
            if (stack.isEmpty() || armorLeft <= 0) {
                continue;
            }
            for (ArmorVoxelColors.Layer layer : ArmorVoxelColors.layersFor(stack)) {
                var armorImage = VoxelModelBuilder.readTexture(layer.texture());
                if (armorImage == null) {
                    continue;
                }
                ModelPart root = armorRoot(slot);
                int passIndex = passes.size();
                List<VoxelModel.Group> temp = new ArrayList<>();
                int made = VoxelModelBuilder.collectPartPass(root, passIndex, familyFor(slot),
                        VoxelModelBuilder.TextureSource.of(armorImage, layer.tint()),
                        Math.min(armorLeft, ARMOR_SLOT_BUDGET), temp);
                if (made == 0) {
                    continue;
                }
                passes.add(new VoxelModel.Pass(VoxelTextures.armor(layer.texture()),
                        ArmorVoxelColors.hasGlint(stack), layer.texture()));
                groups.addAll(temp);
                armorLeft -= made;
                total += made;
            }
        }

        // Trim overlay: sampled from the real armour-trim atlas sprite.
        for (int slot = 0; slot < 4; slot++) {
            ItemStack stack = stackFor(appearance, slot);
            if (stack.isEmpty()) {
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
            int made = VoxelModelBuilder.collectPartPass(armorRoot(slot), passIndex, familyFor(slot),
                    VoxelModelBuilder.TextureSource.ofSprite(sprite, atlas, 0xFFFFFFFF), TRIM_BUDGET, temp);
            if (made == 0) {
                continue;
            }
            passes.add(new VoxelModel.Pass(trim.layer(), false, sprite.getAtlasId()));
            groups.addAll(temp);
            total += made;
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

    private static final class Entry {
        long hash;
        VoxelModel model;
        int idle;
    }
}
