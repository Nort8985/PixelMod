package com.nort.pixelmod.net;

import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * All PixelMod network payloads (server-authoritative state + client input intents).
 *
 * <p>Play-phase payloads are declared over {@link RegistryByteBuf} because that is the buffer
 * type the Fabric payload registry expects for {@code playC2S()}/{@code playS2C()}; the
 * {@link net.minecraft.network.PacketByteBuf} based codecs are widened with {@link PacketCodec#cast()}.</p>
 */
public final class PixelPayloads {
    private PixelPayloads() {
    }

    /** Client -> server: a key action was pressed. */
    public record ActionPayload(int actionId) implements CustomPayload {
        public static final CustomPayload.Id<ActionPayload> ID =
                new CustomPayload.Id<>(Identifier.of("pixelmod", "action"));
        public static final PacketCodec<RegistryByteBuf, ActionPayload> CODEC =
                PacketCodecs.VAR_INT.xmap(ActionPayload::new, ActionPayload::actionId).cast();

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Client -> server: right-click on an entity while the ability is active. */
    public record MobCopyPayload(int entityId) implements CustomPayload {
        public static final CustomPayload.Id<MobCopyPayload> ID =
                new CustomPayload.Id<>(Identifier.of("pixelmod", "mob_copy"));
        public static final PacketCodec<RegistryByteBuf, MobCopyPayload> CODEC =
                PacketCodecs.VAR_INT.xmap(MobCopyPayload::new, MobCopyPayload::entityId).cast();

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client: the authoritative form of one player. */
    public record SyncPayload(int entityId, PixelForm form, NbtCompound blockState, NbtCompound entityType,
                              NbtCompound entityData, float anim) implements CustomPayload {
        public static final CustomPayload.Id<SyncPayload> ID =
                new CustomPayload.Id<>(Identifier.of("pixelmod", "sync"));
        public static final PacketCodec<RegistryByteBuf, SyncPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, SyncPayload::entityId,
                PixelForm.STREAM_CODEC.cast(), SyncPayload::form,
                PacketCodecs.NBT_COMPOUND, SyncPayload::blockState,
                PacketCodecs.NBT_COMPOUND, SyncPayload::entityType,
                PacketCodecs.NBT_COMPOUND, SyncPayload::entityData,
                PacketCodecs.FLOAT, SyncPayload::anim,
                SyncPayload::new
        ).cast();

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client: transient effect request (impact burst, dissolve start, block poof). */
    public record EffectPayload(int entityId, int effect, float strength) implements CustomPayload {
        public static final CustomPayload.Id<EffectPayload> ID =
                new CustomPayload.Id<>(Identifier.of("pixelmod", "effect"));
        public static final PacketCodec<RegistryByteBuf, EffectPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, EffectPayload::entityId,
                PacketCodecs.VAR_INT, EffectPayload::effect,
                PacketCodecs.FLOAT, EffectPayload::strength,
                EffectPayload::new
        ).cast();

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client: teleport marker state (per player). */
    public record TeleportMarkerPayload(double x, double y, double z, boolean visible) implements CustomPayload {
        public static final CustomPayload.Id<TeleportMarkerPayload> ID =
                new CustomPayload.Id<>(Identifier.of("pixelmod", "marker"));
        public static final PacketCodec<RegistryByteBuf, TeleportMarkerPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.DOUBLE, TeleportMarkerPayload::x,
                PacketCodecs.DOUBLE, TeleportMarkerPayload::y,
                PacketCodecs.DOUBLE, TeleportMarkerPayload::z,
                PacketCodecs.BOOLEAN, TeleportMarkerPayload::visible,
                TeleportMarkerPayload::new
        ).cast();

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public static FormData toFormData(SyncPayload payload) {
        return new FormData(payload.form(), payload.blockState(), payload.entityType(), payload.entityData(), payload.anim());
    }
}
