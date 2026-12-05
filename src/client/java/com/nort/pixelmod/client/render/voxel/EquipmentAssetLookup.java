package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.equipment.EquipmentModel;
import net.minecraft.client.render.entity.equipment.EquipmentModelLoader;
import net.minecraft.item.equipment.EquipmentAsset;
import net.minecraft.registry.RegistryKey;

/**
 * Access to the live {@link EquipmentModelLoader}.
 *
 * <p>The loader is created by {@code MinecraftClient} and stored on the entity renderer manager.
 * The access widener ({@code pixelmod.accesswidener}) opens the field, so armor layers are resolved
 * with exactly the same data vanilla uses — no reimplementation of the equipment JSON format.</p>
 */
public final class EquipmentAssetLookup {

    private EquipmentAssetLookup() {
    }

    public static EquipmentModelLoader loader() {
        var manager = MinecraftClient.getInstance().getEntityRenderDispatcher();
        return manager == null ? null : manager.equipmentModelLoader;
    }

    /** Equipment model of an asset key, or null when it is not loaded (yet). */
    public static EquipmentModel model(RegistryKey<EquipmentAsset> key) {
        EquipmentModelLoader loader = loader();
        return loader == null ? null : loader.get(key);
    }
}
