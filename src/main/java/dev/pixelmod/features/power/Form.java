package dev.pixelmod.features.power;

import dev.pixelmod.network.Payloads;

/**
 * The shape a powered player's body currently takes. The server is
 * authoritative for the form; clients mirror it from
 * {@link Payloads.PowerState} packets and render accordingly.
 */
public enum Form {
	/** Normal human body, rendered as a voxel swarm while the power is on. */
	HUMAN(Payloads.FORM_HUMAN),
	/** Solid block (owned by the block-transformation feature). */
	BLOCK(Payloads.FORM_BLOCK),
	/** Puddle of water on the ground; the player cannot move. */
	WATER(Payloads.FORM_WATER),
	/** A copied mob with its own model, size and animations. */
	MOB(Payloads.FORM_MOB),
	/** A boat made of the player's own voxels, driven on water. */
	BOAT(Payloads.FORM_BOAT);

	public final int id;

	Form(int id) {
		this.id = id;
	}

	public static Form fromId(int id) {
		for (Form form : values()) {
			if (form.id == id) {
				return form;
			}
		}
		return HUMAN;
	}
}
