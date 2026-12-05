package com.nort.pixelmod.core;

import net.minecraft.nbt.NbtCompound;

/**
 * Immutable data describing what a non-human form looks like. Stored on the server and
 * replicated to the client. All fields are optional depending on {@link PixelForm}.
 *
 * @param form       active form
 * @param blockState NBT of the block state used by {@link PixelForm#BLOCK}
 * @param entityType NBT of an {@code EntityType} id used by {@link PixelForm#MOB}
 * @param entityData synched NBT of the copied mob (variant/colour/equipment/size)
 * @param anim       free-form animation phase (puddle spread progress, boat bobbing, ...)
 */
public record FormData(PixelForm form, NbtCompound blockState, NbtCompound entityType, NbtCompound entityData, float anim) {

    public static FormData human() {
        return new FormData(PixelForm.HUMAN, new NbtCompound(), new NbtCompound(), new NbtCompound(), 0.0F);
    }

    public static FormData of(PixelForm form) {
        return new FormData(form, new NbtCompound(), new NbtCompound(), new NbtCompound(), 0.0F);
    }

    public boolean isHuman() {
        return form == PixelForm.HUMAN;
    }

    public FormData withAnim(float newAnim) {
        return new FormData(form, blockState, entityType, entityData, newAnim);
    }

    public FormData withBlock(NbtCompound state) {
        return new FormData(form, state, entityType, entityData, anim);
    }

    public FormData withMob(NbtCompound type, NbtCompound data) {
        return new FormData(form, blockState, type, data, anim);
    }
}
