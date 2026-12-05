package dev.pixelmod.util;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockRenderType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.jetbrains.annotations.Nullable;

/**
 * Shared logic for deciding which block a held item can transform the player into.
 *
 * <p>V1 supports regular full-size cube blocks: the item must be a
 * {@link BlockItem} whose default state is a geometrically full cube (glass,
 * leaves and solid blocks qualify; slabs, stairs, fluids etc. do not).
 * Non-cube shapes can be supported later through per-block adapters without
 * touching the animation system.</p>
 */
public final class BlockFormHelper {

	private BlockFormHelper() {
	}

	/**
	 * Returns the default {@link BlockState} of the block in the given stack if
	 * the player may transform into it, otherwise {@code null}.
	 */
	@Nullable
	public static BlockState getFullCubeBlockState(@Nullable ItemStack stack, BlockView world, BlockPos pos) {
		if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
			return null;
		}
		Block block = blockItem.getBlock();
		BlockState state = block.getDefaultState();
		if (state.isAir() || state.getRenderType() == BlockRenderType.INVISIBLE) {
			return null;
		}
		if (!state.isFullCube(world, pos)) {
			return null;
		}
		return state;
	}
}
