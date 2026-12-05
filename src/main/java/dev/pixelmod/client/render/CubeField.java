package dev.pixelmod.client.render;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BlockModelPart;
import net.minecraft.client.render.model.BlockStateModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A complete set of cubes describing one player: every cube knows where it
 * sits on the skin, where it belongs inside the assembled block, and which
 * texels to show on each of its six faces for both appearances.
 *
 * <p>Fields are generated once per (player, skin, quality) triple and cached
 * by {@code ClientVisualManager}; if the player changes skin, the next
 * animation simply generates a fresh field.</p>
 */
public final class CubeField {

	public final CubeFragment[] cubes;
	public final Identifier skinTextureId;
	public final int textureWidth;
	public final int textureHeight;

	/** Atlas the block sprites live in, set by {@link #applyBlockSprites}. */
	public Identifier blockAtlasId;

	/** Whether any cube renders as a solid colour instead of a texture. */
	public final boolean hasSolidCubes;

	public CubeField(CubeFragment[] cubes, Identifier skinTextureId, int textureWidth, int textureHeight) {
		this.cubes = cubes;
		this.skinTextureId = skinTextureId;
		this.textureWidth = textureWidth;
		this.textureHeight = textureHeight;
		boolean solid = false;
		for (CubeFragment cube : cubes) {
			if (cube.solidColor >= 0) {
				solid = true;
				break;
			}
		}
		this.hasSolidCubes = solid;
	}

	/**
	 * Fills every cube's block UVs from the given block's face sprites.
	 * For each cube face, the UV is the sub-rect of the corresponding block
	 * face sprite that matches the cube's cell inside the NxNxN grid, so the
	 * assembled cubes tile the block textures seamlessly.
	 */
	public void applyBlockSprites(BlockState state) {
		Map<Direction, Sprite> sprites = faceSprites(state);
		Sprite any = sprites.values().iterator().next();
		this.blockAtlasId = any.getAtlasId();

		for (CubeFragment cube : this.cubes) {
			fillFace(cube, CubeFragment.FACE_PX, sprites.get(Direction.EAST), cube.gridZ, cube.gridY, true, false);
			fillFace(cube, CubeFragment.FACE_NX, sprites.get(Direction.WEST), cube.gridZ, cube.gridY, false, false);
			fillFace(cube, CubeFragment.FACE_PZ, sprites.get(Direction.SOUTH), cube.gridX, cube.gridY, false, false);
			fillFace(cube, CubeFragment.FACE_NZ, sprites.get(Direction.NORTH), cube.gridX, cube.gridY, true, false);
			fillFace(cube, CubeFragment.FACE_PY, sprites.get(Direction.UP), cube.gridX, cube.gridZ, false, false);
			fillFace(cube, CubeFragment.FACE_NY, sprites.get(Direction.DOWN), cube.gridX, cube.gridZ, false, true);
		}
	}

	private static void fillFace(CubeFragment cube, int face, Sprite sprite, int uCell, int vCell, boolean flipU, boolean flipV) {
		if (sprite == null) {
			return;
		}
		float n = cube.gridN;
		float fu0 = uCell / n;
		float fu1 = (uCell + 1.0F) / n;
		float fv0 = vCell / n;
		float fv1 = (vCell + 1.0F) / n;
		if (flipU) {
			float tmp = fu0;
			fu0 = 1.0F - fu1;
			fu1 = 1.0F - tmp;
		}
		if (flipV) {
			float tmp = fv0;
			fv0 = 1.0F - fv1;
			fv1 = 1.0F - tmp;
		}
		// Side faces: v grows upward in grid space, texture v grows downward.
		boolean sideFace = face == CubeFragment.FACE_PX || face == CubeFragment.FACE_NX
			|| face == CubeFragment.FACE_PZ || face == CubeFragment.FACE_NZ;
		float tv0 = fv0;
		float tv1 = fv1;
		if (sideFace) {
			tv0 = 1.0F - fv1;
			tv1 = 1.0F - fv0;
		}
		float minU = sprite.getMinU();
		float maxU = sprite.getMaxU();
		float minV = sprite.getMinV();
		float maxV = sprite.getMaxV();
		float[] uv = cube.blockUv[face];
		uv[0] = minU + (maxU - minU) * fu0;
		uv[1] = minV + (maxV - minV) * tv0;
		uv[2] = minU + (maxU - minU) * fu1;
		uv[3] = minV + (maxV - minV) * tv1;
	}

	/** Extracts one sprite per block face direction, falling back to the particle sprite. */
	public static Map<Direction, Sprite> faceSprites(BlockState state) {
		Map<Direction, Sprite> sprites = new EnumMap<>(Direction.class);
		BlockStateModel model = MinecraftClient.getInstance().getBlockRenderManager().getModel(state);
		Sprite particle = model.particleSprite();
		List<BlockModelPart> parts = model.getParts(Random.create());
		for (Direction direction : Direction.values()) {
			Sprite found = null;
			for (BlockModelPart part : parts) {
				List<BakedQuad> quads = part.getQuads(direction);
				if (!quads.isEmpty()) {
					found = quads.get(0).sprite();
					break;
				}
			}
			sprites.put(direction, found != null ? found : particle);
		}
		return sprites;
	}
}
