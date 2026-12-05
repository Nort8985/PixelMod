package dev.pixelmod.client.render;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the voxel-swarm version of a player's field: the base skin cubes
 * plus a shell of solid-colour cubes for every worn armor piece. Helmet
 * cubes cover the head region, chestplate the torso/arms, leggings the
 * upper legs and boots the feet. Leather uses its real dyed colour; other
 * materials use a representative shade of their armor texture. Enchanted
 * pieces get the glint pulse in the renderer.
 */
public final class ArmorCubeFactory {

	private static final EquipmentSlot[] ARMOR_SLOTS = {
		EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
	};

	/** Region height ranges in metres (skin pixels x 0.9375/16). */
	private static final float BODY_MIN = 0.70F;
	private static final float HEAD_MIN = 1.40F;
	private static final float FEET_MAX = 0.24F;

	private ArmorCubeFactory() {
	}

	/** Returns a new field: base skin cubes + armor shell cubes. */
	public static CubeField withArmor(CubeField base, AbstractClientPlayerEntity player) {
		List<CubeFragment> cubes = new ArrayList<>(List.of(base.cubes));
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			ItemStack stack = player.getEquippedStack(slot);
			if (stack.isEmpty()) {
				continue;
			}
			int color = armorColor(stack);
			boolean glint = stack.hasGlint();
			for (CubeFragment src : base.cubes) {
				if (!inRegion(slot, src.skinPos.y)) {
					continue;
				}
				CubeFragment cube = new CubeFragment();
				cube.skinPos.set(src.skinPos);
				// Push the shell slightly outward from the body axis.
				float ox = cube.skinPos.x;
				float oz = cube.skinPos.z;
				float len = (float) Math.hypot(ox, oz);
				if (len > 0.01F) {
					cube.skinPos.x += ox / len * 0.014F;
					cube.skinPos.z += oz / len * 0.014F;
				} else {
					cube.skinPos.y += 0.014F;
				}
				cube.skinSize = src.skinSize * 1.3F;
				cube.blockPos.set(cube.skinPos);
				cube.blockSize = cube.skinSize;
				cube.stagger = src.stagger;
				cube.spinAxis.set(src.spinAxis);
				cube.spinQuarterTurns = src.spinQuarterTurns;
				cube.explodeDir.set(src.explodeDir);
				cube.explodeDistance = src.explodeDistance;
				cube.gridX = src.gridX;
				cube.gridY = src.gridY;
				cube.gridZ = src.gridZ;
				cube.gridN = src.gridN;
				cube.solidColor = color;
				cube.avgColor = color;
				cube.glint = glint;
				cubes.add(cube);
			}
		}
		return new CubeField(cubes.toArray(new CubeFragment[0]), base.skinTextureId, base.textureWidth, base.textureHeight);
	}

	/**
	 * Cheap signature of the worn armor (item + dye colour + glint per slot),
	 * used to detect equip/unequip changes while the swarm is rendered.
	 */
	public static String signature(AbstractClientPlayerEntity player) {
		StringBuilder builder = new StringBuilder();
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			ItemStack stack = player.getEquippedStack(slot);
			if (stack.isEmpty()) {
				builder.append("-;");
			} else {
				builder.append(Registries.ITEM.getId(stack.getItem()).getPath())
					.append(':').append(Integer.toHexString(armorColor(stack)))
					.append(':').append(stack.hasGlint() ? 1 : 0).append(';');
			}
		}
		return builder.toString();
	}

	private static boolean inRegion(EquipmentSlot slot, float y) {
		return switch (slot) {
			case HEAD -> y >= HEAD_MIN;
			case CHEST -> y >= BODY_MIN && y < HEAD_MIN;
			case LEGS -> y >= FEET_MAX && y < BODY_MIN;
			case FEET -> y < FEET_MAX;
			default -> false;
		};
	}

	/** Representative solid colour for an armor stack (ARGB). */
	private static int armorColor(ItemStack stack) {
		Identifier id = Registries.ITEM.getId(stack.getItem());
		String path = id != null ? id.getPath() : "";
		if (path.contains("leather")) {
			return 0xFF000000 | (DyedColorComponent.getColor(stack, 0xA06540) & 0xFFFFFF);
		}
		int rgb;
		if (path.contains("netherite")) {
			rgb = 0x463A36;
		} else if (path.contains("diamond")) {
			rgb = 0x63E6DA;
		} else if (path.contains("gold")) {
			rgb = 0xF2C94C;
		} else if (path.contains("copper")) {
			rgb = 0xC47B4A;
		} else if (path.contains("iron")) {
			rgb = 0xD8D8D8;
		} else if (path.contains("chainmail")) {
			rgb = 0xA8A8A8;
		} else if (path.contains("turtle")) {
			rgb = 0x71855A;
		} else {
			rgb = 0xB8B8B8;
		}
		return 0xFF000000 | rgb;
	}
}
