package com.nort.pixelmod.core;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;

/**
 * The transformation "shape" of a player. This is server-authoritative state which is
 * replicated to every client so that other players see the correct voxel silhouette.
 */
public enum PixelForm {
    /** Normal player. */
    HUMAN,
    /** Voxel swarm of the player's body. */
    VOXEL,
    /** Whole swarm compressed into one small cube. */
    CUBE,
    /** Slime form: voxel mass that crawls on walls and ceilings. */
    SLIME,
    /** Disguised as a block. */
    BLOCK,
    /** Voxel puddle of water (visual only, disabled in the Nether). */
    PUDDLE,
    /** Voxel boat (automatic form while swimming on the water surface). */
    BOAT,
    /** Copy of a mob. */
    MOB;

    public static final PacketCodec<ByteBuf, PixelForm> STREAM_CODEC =
            PacketCodecs.VAR_INT.xmap(ordinal -> values()[Math.max(0, Math.min(values().length - 1, ordinal))],
                    PixelForm::ordinal);

    public boolean isAbilityActive() {
        return this != HUMAN;
    }

    /** True when the voxel body renderer must replace the vanilla model. */
    public boolean isVoxelRendered() {
        return this != HUMAN;
    }

    /** True for the shapes small enough to slip through bars, doors and one-block holes. */
    public boolean isPassThrough() {
        return this == CUBE || this == SLIME || this == PUDDLE || this == BOAT || this == MOB;
    }

    /** Forms whose body must not be drawn by the vanilla player renderer. */
    public boolean hidesVanillaBody() {
        return this != HUMAN;
    }
}
