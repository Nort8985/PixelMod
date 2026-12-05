package dev.pixelmod.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.util.Identifier;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Builds a {@link CubeField} by voxelising the bind-pose player model.
 *
 * <p>Each standard model part (head, body, arms, legs plus the hat/jacket/
 * sleeve/pants overlay layers) is subdivided into small surface cubes. Every
 * cube's outer face shows the exact skin texels it was cut from, using the
 * classic 64×64 skin layout (64×32 classic skins are detected from the
 * uploaded texture size and mirrored correctly).</p>
 *
 * <p>Local space: feet origin, +Y up, +Z front, player's right at −X, units
 * are skin pixels converted with the vanilla 0.9375 model scale (16px = 1m).</p>
 */
public final class SkinCubeFactory {

	private static final float PX_TO_METER = 0.9375F / 16.0F;

	private SkinCubeFactory() {
	}

	/** One model part: an axis-aligned box in pixels plus its skin UV origin. */
	private record Part(
		float minX, float minY, float minZ,
		float maxX, float maxY, float maxZ,
		int uvX, int uvY,
		int sizeX, int sizeY, int sizeZ
	) {
	}

	public static CubeField generate(AbstractClientPlayerEntity player, int cellPx) {
		Identifier skinTexture = player.getSkin().body().texturePath();
		boolean slim = player.getSkin().model() == PlayerSkinType.SLIM;
		NativeImage image = skinImage(skinTexture);
		int texW = image != null ? image.getWidth() : 64;
		int texH = image != null ? image.getHeight() : 64;
		boolean classic = texH <= 32;

		List<Part> parts = parts(slim, classic);
		List<CubeFragment> cubes = new ArrayList<>();

		// Deterministic per-player randomness (same on every client).
		Random random = new Random(player.getUuid().hashCode() * 31L + cellPx);

		for (Part part : parts) {
			addPartCubes(part, cellPx, texW, texH, random, image, cubes);
		}

		assignBlockGrid(cubes);
		return new CubeField(cubes.toArray(new CubeFragment[0]), skinTexture, texW, texH);
	}

	private static List<Part> parts(boolean slim, boolean classic) {
		int armW = slim ? 3 : 4;
		List<Part> parts = new ArrayList<>();

		// Legs (12px tall), body (12px), head (8px). Y measured from the feet.
		parts.add(box(-4, 0, -2, 0, 12, 2, 4, 16, 4, 12, 4));                 // right leg
		parts.add(box(0, 0, -2, 4, 12, 2, classic ? 4 : 16, classic ? 16 : 48, 4, 12, 4)); // left leg
		parts.add(box(-4, 0, -2.5F, 0, 12, 2.5F, 4, 32, 4, 12, 4));           // right pants leg (overlay)

		parts.add(box(-4, 12, -2, 4, 24, 2, 16, 16, 8, 12, 4));               // body
		parts.add(box(-4.5F, 12, -2.5F, 4.5F, 24, 2.5F, 16, 32, 8, 12, 4));    // jacket

		float armInset = 4.0F + armW / 2.0F;
		parts.add(box(-armInset - armW / 2.0F, 12, -2, -armInset + armW / 2.0F, 24, 2, 40, 16, armW, 12, 4)); // right arm
		parts.add(box(armInset - armW / 2.0F, 12, -2, armInset + armW / 2.0F, 24, 2, classic ? 40 : 32, classic ? 16 : 48, armW, 12, 4)); // left arm
		// Sleeves (overlay, inflated by 0.5px)
		parts.add(box(-armInset - armW / 2.0F - 0.5F, 12, -2.5F, -armInset + armW / 2.0F + 0.5F, 24, 2.5F, 40, 32, armW, 12, 4));
		parts.add(box(armInset - armW / 2.0F - 0.5F, 12, -2.5F, armInset + armW / 2.0F + 0.5F, 24, 2.5F, classic ? 40 : 48, classic ? 32 : 48, armW, 12, 4));

		parts.add(box(-4, 24, -4, 4, 32, 4, 0, 0, 8, 8, 8));                  // head
		parts.add(box(-4.5F, 24, -4.5F, 4.5F, 32, 4.5F, 32, 0, 8, 8, 8));     // hat layer

		if (classic) {
			// Classic 64x32 skins have no left-leg overlay / jacket / hat regions; the
			// overlay boxes above would sample mirrored base regions. Drop pure-overlay
			// parts for classic skins to avoid sampling outside the texture.
			parts.removeIf(p -> p.uvY() >= 32 || (p.uvX() == 32 && p.uvY() == 0));
		}
		return parts;
	}

	private static Part box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
	                        int uvX, int uvY, int sizeX, int sizeY, int sizeZ) {
		return new Part(minX, minY, minZ, maxX, maxY, maxZ, uvX, uvY, sizeX, sizeY, sizeZ);
	}

	/** Face definition: outward normal, texture-u axis, texture-v axis (in part-local pixel space). */
	private record FaceDef(int face, Vector3f normal, Vector3f uAxis, Vector3f vAxis, int regionX, int regionY, int regionW, int regionH) {
	}

	private static void addPartCubes(Part part, int cellPx, int texW, int texH, Random random, NativeImage image, List<CubeFragment> out) {
		int ox = part.uvX();
		int oy = part.uvY();
		int w = part.sizeX();
		int h = part.sizeY();
		int d = part.sizeZ();

		List<FaceDef> faces = List.of(
			// +X (character's left): region C, u toward the back (-Z)
			new FaceDef(CubeFragment.FACE_PX, new Vector3f(1, 0, 0), new Vector3f(0, 0, -1), new Vector3f(0, 1, 0), ox + d + w, oy + d, d, h),
			// -X (character's right): region A, u toward the front (+Z)
			new FaceDef(CubeFragment.FACE_NX, new Vector3f(-1, 0, 0), new Vector3f(0, 0, 1), new Vector3f(0, 1, 0), ox, oy + d, d, h),
			// +Y top: u toward +X, v toward +Z (front edge at region bottom)
			new FaceDef(CubeFragment.FACE_PY, new Vector3f(0, 1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1), ox + d, oy, w, d),
			// -Y bottom
			new FaceDef(CubeFragment.FACE_NY, new Vector3f(0, -1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, -1), ox + d + w, oy, w, d),
			// +Z front: region B
			new FaceDef(CubeFragment.FACE_PZ, new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), ox + d, oy + d, w, h),
			// -Z back: region D, u toward -X so the texture reads correctly from behind
			new FaceDef(CubeFragment.FACE_NZ, new Vector3f(0, 0, -1), new Vector3f(-1, 0, 0), new Vector3f(0, 1, 0), ox + d + 2 * w, oy + d, w, h)
		);

		Vector3f boxMin = new Vector3f(part.minX(), part.minY(), part.minZ());
		Vector3f boxMax = new Vector3f(part.maxX(), part.maxY(), part.maxZ());
		Vector3f boxCenter = new Vector3f(boxMin).add(boxMax).mul(0.5F);

		for (FaceDef face : faces) {
			int dimU = (int) Math.round(Math.abs(
				face.uAxis().x() * (boxMax.x() - boxMin.x())
					+ face.uAxis().y() * (boxMax.y() - boxMin.y())
					+ face.uAxis().z() * (boxMax.z() - boxMin.z())));
			int dimV = (int) Math.round(Math.abs(
				face.vAxis().x() * (boxMax.x() - boxMin.x())
					+ face.vAxis().y() * (boxMax.y() - boxMin.y())
					+ face.vAxis().z() * (boxMax.z() - boxMin.z())));

			int cols = Math.max(1, (int) Math.ceil(dimU / (float) cellPx));
			int rows = Math.max(1, (int) Math.ceil(dimV / (float) cellPx));
			float cellU = dimU / (float) cols;
			float cellV = dimV / (float) rows;
			float cubePx = Math.min(cellU, cellV);

			Vector3f faceCenter = new Vector3f(boxCenter).fma(
				(face.normal().x() != 0 ? (boxMax.x() - boxMin.x()) :
					face.normal().y() != 0 ? (boxMax.y() - boxMin.y()) : (boxMax.z() - boxMin.z())) * 0.5F,
				face.normal());

			for (int a = 0; a < cols; a++) {
				for (int b = 0; b < rows; b++) {
					Vector3f centerPx = new Vector3f(faceCenter)
						.fma((a + 0.5F) * cellU - dimU * 0.5F, face.uAxis())
						.fma((b + 0.5F) * cellV - dimV * 0.5F, face.vAxis())
						.fma(-cubePx * 0.5F, face.normal());

					CubeFragment cube = new CubeFragment();
					cube.skinPos.set(centerPx).mul(PX_TO_METER);
					cube.skinSize = cubePx * PX_TO_METER;
					cube.stagger = random.nextFloat();
					int axis = random.nextInt(3);
					cube.spinAxis.set(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0);
					cube.spinQuarterTurns = random.nextInt(9);

					// Explode direction: away from the body axis, slightly up/down by part height.
					Vector3f outward = new Vector3f(cube.skinPos.x, (random.nextFloat() - 0.35F) * 0.6F, cube.skinPos.z);
					if (outward.lengthSquared() < 0.001F) {
						outward.set(random.nextFloat() - 0.5F, 0.3F, random.nextFloat() - 0.5F);
					}
					outward.normalize();
					cube.explodeDir.set(outward);
					cube.explodeDistance = 0.12F + random.nextFloat() * 0.30F;

					// Texture rect of this cell (pixels -> 0..1), then per-face UVs.
					float u0 = face.regionX() + a * cellU;
					float u1 = face.regionX() + (a + 1) * cellU;
					float vTop;
					float vBottom;
					if (face.vAxis().y() > 0) {
						// Side faces: b=0 is the bottom of the face, texture v grows downward.
						vTop = face.regionY() + (dimV - (b + 1) * cellV);
						vBottom = face.regionY() + (dimV - b * cellV);
					} else {
						vTop = face.regionY() + b * cellV;
						vBottom = face.regionY() + (b + 1) * cellV;
					}
					fillSkinUvs(cube, face, u0, vTop, u1, vBottom, texW, texH);
					if (image != null) {
						// Sample the cell's centre texel as this cube's average colour
						// (used when the cube melts into a solid colour, e.g. water).
						// NativeImage packs colours ABGR; the renderer wants ARGB.
						int cx = Math.max(0, Math.min(texW - 1, (int) ((u0 + u1) * 0.5F)));
						int cy = Math.max(0, Math.min(texH - 1, (int) ((vTop + vBottom) * 0.5F)));
						int abgr = image.getColor(cx, cy);
						int a = (abgr >>> 24) & 0xFF;
						int b = (abgr >>> 16) & 0xFF;
						int g = (abgr >>> 8) & 0xFF;
						int r = abgr & 0xFF;
						cube.avgColor = (a << 24) | (r << 16) | (g << 8) | b;
					}
					out.add(cube);
				}
			}
		}
	}

	private static void fillSkinUvs(CubeFragment cube, FaceDef source, float u0, float v0, float u1, float v1, int texW, int texH) {
		float strip = 1.0F; // one texel strip for the thin side faces
		for (int face = 0; face < 6; face++) {
			float[] uv = cube.skinUv[face];
			Vector3f dir = directionOf(face);
			float alongU = dir.dot(source.uAxis());
			float alongV = dir.dot(source.vAxis());
			if (Math.abs(alongU) > 0.5F) {
				// Face pointing along +/- the source face's u axis: sample the matching u edge strip.
				if (alongU > 0) {
					setUv(uv, u1 - strip, v0, u1, v1, texW, texH);
				} else {
					setUv(uv, u0, v0, u0 + strip, v1, texW, texH);
				}
			} else if (Math.abs(alongV) > 0.5F) {
				// Face pointing along +/- the source face's v axis: sample the matching v edge strip.
				if (alongV > 0) {
					setUv(uv, u0, v0, u1, v0 + strip, texW, texH);
				} else {
					setUv(uv, u0, v1 - strip, u1, v1, texW, texH);
				}
			} else {
				// Outer (and inner) face: the full cell rect.
				setUv(uv, u0, v0, u1, v1, texW, texH);
			}
		}
	}

	private static void setUv(float[] uv, float u0, float v0, float u1, float v1, int texW, int texH) {
		uv[0] = u0 / texW;
		uv[1] = v0 / texH;
		uv[2] = u1 / texW;
		uv[3] = v1 / texH;
	}

	private static Vector3f directionOf(int face) {
		return switch (face) {
			case CubeFragment.FACE_PX -> new Vector3f(1, 0, 0);
			case CubeFragment.FACE_NX -> new Vector3f(-1, 0, 0);
			case CubeFragment.FACE_PY -> new Vector3f(0, 1, 0);
			case CubeFragment.FACE_NY -> new Vector3f(0, -1, 0);
			case CubeFragment.FACE_PZ -> new Vector3f(0, 0, 1);
			default -> new Vector3f(0, 0, -1);
		};
	}

	/**
	 * Assigns every cube a cell of the NxNxN block grid. Cubes are sorted by
	 * their skin position (bottom-to-top, then front-to-back, then
	 * right-to-left) and matched to grid cells in the same scan order, which
	 * keeps the mapping spatially coherent: head cubes end up near the top
	 * of the block, feet cubes near the bottom.
	 */
	private static void assignBlockGrid(List<CubeFragment> cubes) {
		int count = cubes.size();
		int n = (int) Math.ceil(Math.cbrt(count));
		n = Math.max(2, n);
		float cell = 1.0F / n;

		List<CubeFragment> sorted = new ArrayList<>(cubes);
		sorted.sort(Comparator
			.comparingDouble((CubeFragment c) -> c.skinPos.y)
			.thenComparingDouble(c -> c.skinPos.z)
			.thenComparingDouble(c -> c.skinPos.x));

		for (int i = 0; i < sorted.size(); i++) {
			CubeFragment cube = sorted.get(i);
			int gy = i / (n * n);
			int rem = i % (n * n);
			int gz = rem / n;
			int gx = rem % n;
			cube.gridX = gx;
			cube.gridY = gy;
			cube.gridZ = gz;
			cube.gridN = n;
			cube.blockPos.set(
				(gx + 0.5F) * cell - 0.5F,
				(gy + 0.5F) * cell,
				(gz + 0.5F) * cell - 0.5F
			);
			cube.blockSize = cell * 0.985F;
		}
	}

	/** Best-effort access to the uploaded skin image (for HD skins and 64x32 classics). */
	private static NativeImage skinImage(Identifier textureId) {
		try {
			var texture = MinecraftClient.getInstance().getTextureManager().getTexture(textureId);
			if (texture instanceof NativeImageBackedTexture backed) {
				return backed.getImage();
			}
		} catch (Throwable ignored) {
			// Fall through to defaults.
		}
		return null;
	}
}
