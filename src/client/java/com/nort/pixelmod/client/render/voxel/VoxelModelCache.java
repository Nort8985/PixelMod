package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.BipedEntityModel;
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
    private static BipedEntityModel<?>[] armorModels;

    private VoxelModelCache() {
    }

    public static void clear() {
        CACHE.clear();
        wideModel = null;
        slimModel = null;
        armorModels = null;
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

    private static VoxelRenderer.PartMatrices lastPosed = new VoxelRenderer.PartMatrices();

    /** Live part matrices of the most recently posed player. */
    public static VoxelRenderer.PartMatrices posedMatrices() {
        return lastPosed;
    }

    /** Root part of the shared body model. */
    public static ModelPart posedRoot(PlayerEntityRenderState state) {
        return model(isSlim(state)).getRootPart();
    }

    /**
     * Poses every model this player's voxels follow and caches their live part matrices.
     *
     * <p>One {@code setAngles} for the skin body and one per equipped armor model, so voxels of
     * every pass animate exactly like the vanilla model they were cut from.</p>
     */
    public static void posed(PlayerEntityRenderState state, VoxelModel voxel) {
        VoxelRenderer.PartMatrices posed = new VoxelRenderer.PartMatrices();
        MatrixStack stack = new MatrixStack();

        PlayerEntityModel body = model(isSlim(state));
        body.setAngles(state);
        posed.collect(body.getRootPart(), stack);

        for (int slot = 0; slot < 4; slot++) {
            if (!isFamilyUsed(voxel, familyFor(slot))) {
                continue;
            }
            BipedEntityModel<PlayerEntityRenderState> armor = armorModel(slot);
            armor.setAngles(state);
            posed.collect(armor.getRootPart(), stack);
        }
        lastPosed = posed;
    }

    private static boolean isFamilyUsed(VoxelModel voxel, VoxelModel.Family family) {
        for (VoxelModel.Group group : voxel.groups()) {
            if (group.family() == family) {
                return true;
            }
        }
        return false;
    }

    /** Shared armor model of a slot, driven by the same render state as the body. */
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
        return (BipedEntityModel<PlayerEntityRenderState>) armorModels[slot];
    }

    /** Slim arms from the render state's skin model. */
    public static boolean isSlim(PlayerEntityRenderState state) {
        return state.skinTextures.model() == net.minecraft.entity.player.SkinTextures.Model.SLIM;
    }

    /** Model family of a slot's armor geometry. */
    public static VoxelModel.Family familyFor(int slot) {
        return switch (slot) {
            case 0 -> VoxelModel.Family.ARMOR_HEAD;
            case 1 -> VoxelModel.Family.ARMOR_CHEST;
            case 2 -> VoxelModel.Family.ARMOR_LEGS;
            default -> VoxelModel.Family.ARMOR_FEET;
        };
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
