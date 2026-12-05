package com.nort.pixelmod.net;

import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelForm;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** All PixelMod network payloads (server-authoritative state + client input intents). */
public final class PixelPayloads {
    private PixelPayloads() {
    }

    /** Client -> server: a key action was pressed. */
    public record ActionPayload(int actionId) implements CustomPayload {
        public static final CustomPayload.Type<PacketByteBuf, ActionPayload> ID = new CustomPayload.Type<>(Identifier.of("pixelmod", "action"));
        public static final PacketCodec<PacketByteBuf, ActionPayload> CODEC =
                PacketCodecs.VAR_INT.xmap(ActionPayload::new, ActionPayload::actionId);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Client -> server: right-click on an entity while the ability is active. */
    public record MobCopyPayload(int entityId) implements CustomPayload {
        public static final CustomPayload.Type<PacketByteBuf, MobCopyPayload> ID = new CustomPayload.Type<>(Identifier.of("pixelmod", "mob_copy"));
        public static final PacketCodec<PacketByteBuf, MobCopyPayload> CODEC =
                PacketCodecs.VAR_INT.xmap(MobCopyPayload::new, MobCopyPayload::entityId);

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client: the authoritative form of one player. */
    public record SyncPayload(int entityId, PixelForm form, NbtCompound blockState, NbtCompound entityType,
                              NbtCompound entityData, float anim) implements CustomPayload {
        public static final CustomPayload.Type<PacketByteBuf, SyncPayload> ID = new CustomPayload.Type<>(Identifier.of("pixelmod", "sync"));
        public static final PacketCodec<PacketByteBuf, SyncPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, SyncPayload::entityId,
                PixelForm.STREAM_CODEC, SyncPayload::form,
                PacketCodecs.NBT_COMPOUND, SyncPayload::blockState,
                PacketCodecs.NBT_COMPOUND, SyncPayload::entityType,
                PacketCodecs.NBT_COMPOUND, SyncPayload::entityData,
                PacketCodecs.FLOAT, SyncPayload::anim,
                SyncPayload::new
        );

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client: transient effect request (impact burst, dissolve start, block poof). */
    public record EffectPayload(int entityId, int effect, float strength) implements CustomPayload {
        public static final CustomPayload.Type<PacketByteBuf, EffectPayload> ID = new CustomPayload.Type<>(Identifier.of("pixelmod", "effect"));
        public static final PacketCodec<PacketByteBuf, EffectPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, EffectPayload::entityId,
                PacketCodecs.VAR_INT, EffectPayload::effect,
                PacketCodecs.FLOAT, EffectPayload::strength,
                EffectPayload::new
        );

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client: teleport marker state (per player). */
    public record TeleportMarkerPayload(double x, double y, double z, boolean visible) implements CustomPayload {
        public static final CustomPayload.Type<PacketByteBuf, TeleportMarkerPayload> ID = new CustomPayload.Type<>(Identifier.of("pixelmod", "marker"));
        public static final PacketCodec<PacketByteBuf, TeleportMarkerPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.DOUBLE, TeleportMarkerPayload::x,
                PacketCodecs.DOUBLE, TeleportMarkerPayload::y,
                PacketCodecs.DOUBLE, TeleportMarkerPayload::z,
                PacketCodecs.BOOLEAN, TeleportMarkerPayload::visible,
                TeleportMarkerPayload::new
        );

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public static FormData toFormData(SyncPayload payload) {
        return new FormData(payload.form(), payload.blockState(), payload.entityType(), payload.entityData(), payload.anim());
    }
}
