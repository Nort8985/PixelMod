package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.entity.equipment.EquipmentModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.equipment.trim.ArmorTrim;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves the real armor look of a stack: base layers with their dye tint, the trim overlay and
 * the glint flag — the same data {@code EquipmentRenderer} uses, exposed as plain values so the
 * voxel builder can sample the textures.
 */
public final class ArmorVoxelColors {

    private ArmorVoxelColors() {
    }

    /** One armor layer: texture plus the ARGB tint vanilla multiplies into it. */
    public record Layer(Identifier texture, int tint) {
    }

    /** Base layers of an armor stack, in vanilla draw order. */
    public static List<Layer> layersFor(ItemStack stack) {
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        if (equippable == null || equippable.assetId().isEmpty()) {
            return List.of();
        }
        EquipmentModel model = EquipmentAssetLookup.model(equippable.assetId().get());
        if (model == null) {
            return List.of();
        }
        EquipmentModel.LayerType type = layerType(equippable.slot());
        List<EquipmentModel.Layer> layers = model.getLayers(type);
        if (layers.isEmpty()) {
            return List.of();
        }
        int dye = DyedColorComponent.getColor(stack, 0);
        List<Layer> out = new ArrayList<>(layers.size());
        for (EquipmentModel.Layer layer : layers) {
            if (layer.dyeable().isPresent()) {
                int undyed = layer.dyeable().get().colorWhenUndyed()
                        .map(net.minecraft.util.math.ColorHelper::fullAlpha)
                        .orElse(0);
                int tint = dye != 0 ? dye : undyed;
                if (tint != 0) {
                    out.add(new Layer(layer.getFullTextureId(type), tint));
                }
            } else {
                // Non-dyeable layers are drawn untinted.
                out.add(new Layer(layer.getFullTextureId(type), 0xFFFFFFFF));
            }
        }
        return out;
    }

    private static EquipmentModel.LayerType layerType(EquipmentSlot slot) {
        return slot == EquipmentSlot.LEGS
                ? EquipmentModel.LayerType.HUMANOID_LEGGINGS
                : EquipmentModel.LayerType.HUMANOID;
    }

    public static boolean hasGlint(ItemStack stack) {
        return stack.hasGlint();
    }

    public static ArmorTrim trimOf(ItemStack stack) {
        return stack.get(DataComponentTypes.TRIM);
    }

    /** Trim overlay sprite plus the layer to draw it with, or null when the stack has no trim. */
    public static TrimSprite trimSprite(ItemStack stack) {
        ArmorTrim trim = trimOf(stack);
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        if (trim == null || equippable == null || equippable.assetId().isEmpty()) {
            return null;
        }
        EquipmentModel.LayerType type = layerType(equippable.slot());
        Identifier texture = trim.getTextureId(type.getTrimsDirectory(), equippable.assetId().get());
        Sprite sprite = net.minecraft.client.MinecraftClient.getInstance()
                .getAtlasManager()
                .getAtlasTexture(TexturedRenderLayers.ARMOR_TRIMS_ATLAS_TEXTURE)
                .getSprite(texture);
        RenderLayer layer = TexturedRenderLayers.getArmorTrims(trim.pattern().value().decal());
        return new TrimSprite(sprite, layer);
    }

    public record TrimSprite(Sprite sprite, RenderLayer layer) {
    }
}
