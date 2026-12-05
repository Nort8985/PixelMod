package dev.pixelmod.client.render;

import dev.pixelmod.PixelMod;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws cube fields and settled block forms into the world render pass.
 *
 * <p>Cubes are emitted as real 3D geometry (6 faces, 24 vertices each) into a
 * single {@link VertexConsumer} per texture pass — no per-cube draw calls.
 * During the texture morph the incoming block cubes are scaled by 1.02 so
 * they envelope the outgoing skin cubes while the two cross-fade.</p>
 *
 * <p>Local space: feet origin, +Y up, +Z front, player's right at −X. The
 * stack is rotated by {@code -yaw} so local +Z aligns with the player's
 * facing direction.</p>
 */
public final class CubeRenderer {

	// Face geometry: {normal, uAxis, vAxis} with uAxis x vAxis == normal.
	private static final Vector3f[][] FACE_AXES = {
		{new Vector3f(1, 0, 0), new Vector3f(0, 0, -1), new Vector3f(0, 1, 0)},   // PX
		{new Vector3f(-1, 0, 0), new Vector3f(0, 0, 1), new Vector3f(0, 1, 0)},   // NX
		{new Vector3f(0, 1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, -1)},   // PY
		{new Vector3f(0, -1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1)},   // NY
		{new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), new Vector3f(0, 1, 0)},    // PZ
		{new Vector3f(0, 0, -1), new Vector3f(-1, 0, 0), new Vector3f(0, 1, 0)}   // NZ
	};

	// Corner order (CCW seen from outside): (-u,-v), (+u,-v), (+u,+v), (-u,+v)
	private static final int[] CORNER_U = {-1, 1, 1, -1};
	private static final int[] CORNER_V = {-1, -1, 1, 1};

	private final Vector3f scratchPos = new Vector3f();
	private final Vector3f scratchVertex = new Vector3f();
	private final Vector3f scratchNormal = new Vector3f();
	private final Quaternionf scratchQuat = new Quaternionf();
	private final float[] scratchSize = new float[1];
	private final float[] scratchMix = new float[1];
	private final int[] scratchSolid = new int[1];

	/** Full-rect UVs for solid-colour cubes (sampled from the 1x1 white texture). */
	private static final float[][] FULL_UV = {
		{0.0F, 0.0F, 1.0F, 1.0F}, {0.0F, 0.0F, 1.0F, 1.0F}, {0.0F, 0.0F, 1.0F, 1.0F},
		{0.0F, 0.0F, 1.0F, 1.0F}, {0.0F, 0.0F, 1.0F, 1.0F}, {0.0F, 0.0F, 1.0F, 1.0F}
	};

	private static Identifier whiteTextureId;

	/** Lazily registers a 1x1 white texture used to tint solid-colour cubes. */
	private static Identifier whiteTexture() {
		if (whiteTextureId == null) {
			whiteTextureId = Identifier.of(PixelMod.MOD_ID, "white");
			NativeImage image = new NativeImage(1, 1, false);
			image.setColor(0, 0, 0xFFFFFFFF);
			NativeImageBackedTexture texture = new NativeImageBackedTexture(() -> "pixelmod white", image);
			MinecraftClient.getInstance().getTextureManager().registerTexture(whiteTextureId, texture);
		}
		return whiteTextureId;
	}

	/** Renders one cube animation (transform or fall) for a player at {@code playerPos}. */
	public void renderAnimation(WorldRenderContext context, CubeAnimation anim, Vec3d playerPos, Vec3d cameraPos, float yaw, int light) {
		CubeField field = anim.field;
		boolean translucent = anim.kind != CubeAnimation.Kind.FALL && anim.isTranslucentPhase(anim.progress());

		// Deliberately NOT context.matrices(): the captured stack's state at
		// AFTER_ENTITIES is not guaranteed to be identity, which would weld the
		// cubes to the camera. Vertices are emitted camera-relative (exactly
		// like the vanilla entity dispatcher submits them) and the pipeline
		// applies the camera rotation modelview itself.
		MatrixStack matrices = new MatrixStack();
		VertexConsumerProvider consumers = context.consumers();

		matrices.push();
		if (anim.kind == CubeAnimation.Kind.FALL) {
			// Fall cubes live in world-aligned anchor space (landing spot).
			matrices.translate(
				anim.anchorPos().x - (float) cameraPos.x,
				anim.anchorPos().y - (float) cameraPos.y,
				anim.anchorPos().z - (float) cameraPos.z
			);
		} else {
			matrices.translate(
				(float) (playerPos.x - cameraPos.x),
				(float) (playerPos.y - cameraPos.y),
				(float) (playerPos.z - cameraPos.z)
			);
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));
		}

		// Pass 1: skin cubes.
		RenderLayer skinLayer = translucent
			? RenderLayers.entityTranslucent(field.skinTextureId)
			: RenderLayers.entityCutoutNoCull(field.skinTextureId);
		VertexConsumer skinConsumer = consumers.getBuffer(skinLayer);
		for (int i = 0; i < field.cubes.length; i++) {
			compute(anim, i);
			float mix = this.scratchMix[0];
			if (mix > 0.999F || this.scratchSolid[0] >= 0) {
				continue;
			}
			int alpha = translucent ? Math.round((1.0F - mix) * 255.0F) : 255;
			if (alpha <= 0) {
				continue;
			}
			drawCube(skinConsumer, matrices, this.scratchSize[0], field.cubes[i].skinUv, (alpha << 24) | 0x00FFFFFF, light);
		}

		// Pass 2: block cubes (slightly enlarged so they envelop the skin cubes while cross-fading).
		if (anim.blockState != null && field.blockAtlasId != null) {
			RenderLayer blockLayer = translucent
				? RenderLayers.entityTranslucent(field.blockAtlasId)
				: RenderLayers.entityCutoutNoCull(field.blockAtlasId);
			VertexConsumer blockConsumer = consumers.getBuffer(blockLayer);
			for (int i = 0; i < field.cubes.length; i++) {
				compute(anim, i);
				float mix = this.scratchMix[0];
				if (mix < 0.001F) {
					continue;
				}
				int alpha = translucent ? Math.round(mix * 255.0F) : 255;
				if (alpha <= 0) {
					continue;
				}
				float size = this.scratchSize[0] * (translucent ? 1.02F : 1.0F);
				drawCube(blockConsumer, matrices, size, field.cubes[i].blockUv, (alpha << 24) | 0x00FFFFFF, light);
			}
		}

		// Pass 3: solid-colour cubes (armor voxels, water puddle). Enchantment
		// glint pulses the brightness of glinting cubes.
		boolean waterKind = anim.kind == CubeAnimation.Kind.WATER_IN || anim.kind == CubeAnimation.Kind.WATER_OUT;
		if (waterKind || field.hasSolidCubes) {
			RenderLayer solidLayer = translucent
				? RenderLayers.entityTranslucent(whiteTexture())
				: RenderLayers.entityCutoutNoCull(whiteTexture());
			VertexConsumer solidConsumer = consumers.getBuffer(solidLayer);
			float tNow = anim.elapsedSeconds();
			for (int i = 0; i < field.cubes.length; i++) {
				compute(anim, i);
				int argb = this.scratchSolid[0];
				if (argb < 0) {
					continue;
				}
				CubeFragment cube = field.cubes[i];
				if (cube.glint) {
					float pulse = 0.82F + 0.30F * (0.5F + 0.5F * (float) Math.sin(tNow * 4.5F + cube.stagger * 40.0F));
					argb = scaleRgb(argb, pulse);
				}
				drawCube(solidConsumer, matrices, this.scratchSize[0], FULL_UV, argb, light);
			}
		}

		matrices.pop();
	}

	private void compute(CubeAnimation anim, int index) {
		this.scratchQuat.identity();
		anim.computeTransform(index, this.scratchPos, this.scratchQuat, this.scratchSize, this.scratchMix, this.scratchSolid);
	}

	private static int scaleRgb(int argb, float factor) {
		int r = Math.min(255, Math.round(((argb >> 16) & 0xFF) * factor));
		int g = Math.min(255, Math.round(((argb >> 8) & 0xFF) * factor));
		int b = Math.min(255, Math.round((argb & 0xFF) * factor));
		return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
	}

	/** Renders the settled block form with the game's own block renderer. */
	public void renderBlockForm(WorldRenderContext context, BlockState state, Vec3d pos, Vec3d cameraPos, float yaw, boolean sneaking, int light) {
		// Own identity-based stack for the same reason as in renderAnimation.
		MatrixStack matrices = new MatrixStack();
		matrices.push();
		matrices.translate(
			(float) (pos.x - cameraPos.x),
			(float) (pos.y - cameraPos.y),
			(float) (pos.z - cameraPos.z)
		);
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));
		if (sneaking) {
			matrices.scale(1.0F, 0.86F, 1.0F);
		}
		matrices.translate(-0.5F, 0.0F, -0.5F);
		net.minecraft.client.MinecraftClient.getInstance().getBlockRenderManager()
			.renderBlockAsEntity(state, matrices, context.consumers(), light, OverlayTexture.DEFAULT_UV);
		matrices.pop();
	}

	private void drawCube(VertexConsumer consumer, MatrixStack matrices, float size, float[][] uvs, int argb, int light) {
		matrices.push();
		matrices.translate(this.scratchPos.x, this.scratchPos.y, this.scratchPos.z);
		matrices.multiply(this.scratchQuat);
		matrices.scale(size, size, size);

		MatrixStack.Entry entry = matrices.peek();
		org.joml.Matrix4f posMatrix = entry.getPositionMatrix();
		float half = 0.5F;
		for (int face = 0; face < 6; face++) {
			Vector3f normal = FACE_AXES[face][0];
			Vector3f uAxis = FACE_AXES[face][1];
			Vector3f vAxis = FACE_AXES[face][2];
			entry.transformNormal(normal, this.scratchNormal);
			float[] uv = uvs[face];
			for (int corner = 0; corner < 4; corner++) {
				float su = CORNER_U[corner];
				float sv = CORNER_V[corner];
				float x = (normal.x() + uAxis.x() * su + vAxis.x() * sv) * half;
				float y = (normal.y() + uAxis.y() * su + vAxis.y() * sv) * half;
				float z = (normal.z() + uAxis.z() * su + vAxis.z() * sv) * half;
				posMatrix.transformPosition(x, y, z, this.scratchVertex);
				float u = su < 0 ? uv[0] : uv[2];
				float v = sv > 0 ? uv[1] : uv[3];
				consumer.vertex(
					this.scratchVertex.x(), this.scratchVertex.y(), this.scratchVertex.z(),
					argb, u, v, OverlayTexture.DEFAULT_UV, light,
					this.scratchNormal.x(), this.scratchNormal.y(), this.scratchNormal.z()
				);
			}
		}
		matrices.pop();
	}

}
