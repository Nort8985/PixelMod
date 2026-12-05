package com.nort.pixelmod.client.render.voxel;

import com.nort.pixelmod.client.render.PlayerAppearance;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import com.mojang.blaze3d.platform.NativeImage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Per-player cache of {@link VoxelModel}s and per-frame {@link ModelPart} pose application.
 *
 * <p>Building a voxel body requires reading the skin texture, so it is done once per skin/equipment
 * change and cached by a cheap hash. Poses (limb swing etc.) are applied to the vanilla model
 * every frame — cheap, and keeps animations perfectly in sync with vanilla.</p>
 */
public final class VoxelModelCache {
    /** Voxel budget per player. */
    public static final int BUDGET = 3200;
    private static final Map<Integer, Entry> CACHE = new HashMap<>();
    private static final PlayerEntityModel NORMAL = new PlayerEntityModel(
            MinecraftClient.getInstance().getLoadedEntityModels().getModelPart(EntityModelLayers.PLAYER), false);
    private static final PlayerEntityModel SLIM = new PlayerEntityModel(
            MinecraftClient.getInstance().getLoadedEntityModels().getModelPart(EntityModelLayers.PLAYER_SLIM), true);

    private VoxelModelCache() {
    }

    public static void clear() {
        CACHE.clear();
        VoxelTextures.clear();
    }

    public static void evict(int entityId) {
        CACHE.remove(entityId);
    }

    /**
     * Returns the voxel model of a player, building it if needed.
     *
     * @return null when the skin is not ready yet (caller renders nothing this frame).
     */
    public static VoxelModel get(PlayerEntityRenderState state) {
        PlayerAppearance appearance = PlayerAppearance.of(state);
        int key = state.id;
        Entry entry = CACHE.get(key);
        if (entry != null && entry.hash == appearance.hash() && entry.parts != null) {
            return entry.model;
        }
        VoxelModel model = build(appearance);
        if (model == null) {
            return null;
        }
        ModelPart root = appearance.slim() ? SLIM.getRootPart() : NORMAL.getRootPart();
        if (entry == null) {
            entry = new Entry();
            CACHE.put(key, entry);
        }
        entry.hash = appearance.hash();
        entry.parts = root;
        entry.slim = appearance.slim();
        entry.model = model;
        return model;
    }

    /** Posed model root for this frame (angles applied before the voxels are emitted). */
    public static ModelPart posedRoot(PlayerEntityRenderState state) {
        PlayerAppearance appearance = PlayerAppearance.of(state);
        Entry entry = CACHE.get(state.id);
        boolean slim = entry != null ? entry.slim : appearance.slim();
        PlayerEntityModel model = slim ? SLIM : NORMAL;
        model.setAngles(state);
        return model.getRootPart();
    }

    private static VoxelModel build(PlayerAppearance appearance) {
        NativeImage skin = VoxelModelBuilder.readTexture(appearance.skin());
        if (skin == null) {
            return null;
        }
        // A PlayerEntityRenderState with default angles (neutral pose) is used for extraction.
        ModelPart root = appearance.slim() ? SLIM.getRootPart() : NORMAL.getRootPart();
        root.resetTransform();
        List<VoxelSample> voxels = new ArrayList<>(BUDGET);
        int made = VoxelModelBuilder.collect(root, skin, 0xFFFFFFFF, 64, BUDGET, voxels);
        if (made == 0) {
            return null;
        }
        return new VoxelModel(voxels, appearance.hash(), appearance.slim(), made);
    }

    private static final class Entry {
        long hash;
        ModelPart parts;
        boolean slim;
        VoxelModel model;
    }
}
