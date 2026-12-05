package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.Identifier;

import java.util.Arrays;
import java.util.List;

/**
 * An immutable voxel body, grouped per model part so the vanilla pose animation keeps working.
 *
 * <p>Voxels are stored in the <em>local space of their model part</em>. At draw time the posed
 * part tree is walked and each part's live matrix (origin, pitch/yaw/roll, scale) is applied, so
 * limb swing, head rotation, sneaking and every other animation come straight from the vanilla
 * {@code setAngles} implementation — the swarm moves exactly like the player model.</p>
 *
 * @param groups draw groups, one per (model part, pass) pair
 * @param passes draw passes (skin, armor layers, trims) in draw order
 * @param total  voxel count
 * @param bounds model-space bounding box {minX, minY, minZ, maxX, maxY, maxZ}
 */
public record VoxelModel(List<Group> groups, List<Pass> passes, int total, float[] bounds) {

    public static final VoxelModel EMPTY = new VoxelModel(List.of(), List.of(), 0,
            new float[]{0, 0, 0, 0, 0, 0});

    public boolean isEmpty() {
        return groups.isEmpty() || passes.isEmpty();
    }

    /**
     * Voxels belonging to one model part and one pass.
     *
     * @param part   the posed model part this group follows
     * @param pass   index into {@link #passes}
     * @param voxels voxels in the part's local space
     * @param cull   sorted quantised centre keys, for face culling inside the group
     */
    public record Group(ModelPart part, int pass, Family family, List<VoxelSample> voxels, long[] cull) {

        public boolean occupied(long key) {
            return cull.length > 0 && Arrays.binarySearch(cull, key) >= 0;
        }
    }

    /**
     * Which animated model a group follows: the player skin body, or one of the four armor models.
     *
     * <p>Armor is voxelised from the separate player-equipment models (their cuboids are larger
     * than the skin's), so those groups must follow the armour model's pose, not the body's.</p>
     */
    public enum Family {
        BODY,
        ARMOR_HEAD,
        ARMOR_CHEST,
        ARMOR_LEGS,
        ARMOR_FEET
    }

    /**
     * One draw pass.
     *
     * @param layer   render layer for this texture
     * @param glint   whether the enchantment glint is drawn on top
     * @param texture texture identifier (debugging / bookkeeping)
     */
    public record Pass(RenderLayer layer, boolean glint, Identifier texture) {
    }
}
