package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

/**
 * Everything that determines what a player's voxel swarm looks like.
 *
 * <p>Used as a cache key: when any field changes (new skin, different slim model, armor swap,
 * dye colour, trim, glint) the voxel body is rebuilt. Comparison is cheap — four item stacks are
 * compared by identity+count, the skin by identifier.</p>
 */
public record PlayerAppearance(Identifier skin, boolean slim,
                               ItemStack head, ItemStack chest, ItemStack legs, ItemStack feet,
                               float limbSwing, float limbSwingAmount, float bodyYaw, float pitch) {

    public static PlayerAppearance of(PlayerEntityRenderState state) {
        return new PlayerAppearance(
                state.skinTextures.body().texturePath(),
                state.skinTextures.model() == net.minecraft.entity.player.PlayerSkinType.SLIM,
                state.equippedHeadStack,
                state.equippedChestStack,
                state.equippedLegsStack,
                state.equippedFeetStack,
                state.limbSwingAnimationProgress,
                state.limbSwingAmplitude,
                state.bodyYaw,
                state.pitch
        );
    }

    /** Identity of everything except the animated pose: used to decide when to re-voxelise. */
    public long staticHash() {
        long h = 17L;
        h = h * 31L + (skin == null ? 0 : skin.hashCode());
        h = h * 31L + (slim ? 1 : 0);
        h = h * 31L + stackHash(head);
        h = h * 31L + stackHash(chest);
        h = h * 31L + stackHash(legs);
        h = h * 31L + stackHash(feet);
        return h;
    }

    /** Identity of the animated pose: decides whether the cached pose matrices need re-applying. */
    public long poseHash() {
        long h = Float.floatToIntBits(limbSwing);
        h = h * 31L + Float.floatToIntBits(limbSwingAmount);
        h = h * 31L + Float.floatToIntBits(bodyYaw);
        h = h * 31L + Float.floatToIntBits(pitch);
        return h;
    }

    private static long stackHash(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0L;
        }
        long h = stack.getItem().hashCode();
        h = h * 31L + stack.getCount();
        h = h * 31L + (stack.getComponents().hashCode());
        return h;
    }
}
