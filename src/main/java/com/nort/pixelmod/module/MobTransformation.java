package com.nort.pixelmod.module;

import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import org.slf4j.LoggerFactory;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** Captures a mob's complete look (type + synched data) so the voxel swarm can mimic it. */
public final class MobTransformation {
    /** Key in the form NBT compound holding the entity type id. */
    public static final String TYPE_KEY = "id";
    private static final ErrorReporter SILENT = new ErrorReporter.Logging(LoggerFactory.getLogger("PixelMod"));

    private MobTransformation() {
    }

    /** Whether a mob can be copied at all. */
    public static boolean isSupported(Entity entity) {
        if (entity instanceof PlayerEntity) {
            return false;
        }
        if (!(entity instanceof LivingEntity) && !(entity instanceof ProjectileEntity)) {
            return false;
        }
        if (entity instanceof EnderDragonEntity || entity instanceof WitherEntity) {
            return false; // explicitly excluded by the design
        }
        return Registries.ENTITY_TYPE.getId(entity.getType()) != null;
    }

    /** Builds the form data for a mob, or null when the mob can't be represented. */
    public static FormData capture(PlayerEntity player, Entity target) {
        EntityType<?> type = target.getType();
        Identifier id = Registries.ENTITY_TYPE.getId(type);
        if (id == null) {
            return null;
        }
        NbtCompound typeTag = new NbtCompound();
        typeTag.putString(TYPE_KEY, id.toString());
        NbtCompound dataTag = new NbtCompound();
        try {
            NbtWriteView view = NbtWriteView.create(SILENT);
            target.writeData(view);
            NbtCompound written = view.getNbt();
            // Strip volatile fields so the captured snapshot only keeps appearance data.
            written.remove("Pos");
            written.remove("Motion");
            written.remove("Rotation");
            written.remove("UUID");
            written.remove("TileX");
            written.remove("TileY");
            written.remove("TileZ");
            written.putString(TYPE_KEY, id.toString());
            dataTag = written;
        } catch (Throwable ignored) {
            // Type alone is enough for a basic look.
        }
        return FormData.of(PixelForm.MOB).withMob(typeTag, dataTag);
    }

    /** Copies the world-independent (synched) NBT data of an entity into the target. */
    public static void readEntityData(Entity target, NbtCompound data) {
        if (data == null || data.isEmpty()) {
            return;
        }
        try {
            net.minecraft.storage.ReadView view = NbtReadView.create(SILENT, target.getRegistryManager(), data.copy());
            target.readData(view);
        } catch (Throwable ignored) {
            // variant data may not apply; the base model still renders
        }
    }

    /** Resolves the entity type from form data. */
    public static EntityType<?> resolveType(NbtCompound typeTag) {
        if (typeTag == null || typeTag.isEmpty()) {
            return null;
        }
        String raw = typeTag.getString(TYPE_KEY).orElse("");
        if (raw.isEmpty()) {
            return null;
        }
        try {
            Identifier id = Identifier.tryParse(raw);
            if (id == null) {
                return null;
            }
            return Registries.ENTITY_TYPE.get(id);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Re-creates a throwaway entity instance used to drive the vanilla renderer. */
    public static Entity createPreviewEntity(World world, FormData data) {
        EntityType<?> type = resolveType(data.entityType());
        if (type == null) {
            return null;
        }
        Entity entity;
        try {
            entity = type.create(world, net.minecraft.entity.SpawnReason.MOB_SUMMONED);
        } catch (Throwable ignored) {
            return null;
        }
        if (entity == null) {
            return null;
        }
        readEntityData(entity, data.entityData());
        return entity;
    }
}
