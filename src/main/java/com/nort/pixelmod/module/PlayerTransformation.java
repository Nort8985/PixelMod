package com.nort.pixelmod.module;

import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelModNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Optional;

/**
 * Server-authoritative state machine for the voxel transformation.
 *
 * <p>Every form change goes through {@link #request(ServerPlayerEntity, KeyActions)} so that
 * cooldowns, world rules (Nether puddle block, etc.) and hitbox validation all apply in one
 * place. Clients never mutate their own form; they only render what the server sent.</p>
 */
public final class PlayerTransformation {
    /** How long the dissolve animation lasts, in ticks. */
    public static final int DISSOLVE_TICKS = 10;
    /** Cooldown between two form changes, in ticks. */
    public static final int COOLDOWN_TICKS = 6;
    /** Fall distance (in blocks) that triggers the shatter animation. */
    public static final double SHATTER_FALL_DISTANCE = 3.0D;
    /** Player must keep the ability form to take fall damage beyond this height. */
    public static final double MAX_FALL_DAMAGE_DISTANCE = 8.0D;

    private PlayerTransformation() {
    }

    // ------------------------------------------------------------------ entry points

    public static boolean request(ServerPlayerEntity player, KeyActions action) {
        PlayerPixels pixels = PixelAttachments.get(player);
        if (pixels.getAbilityCooldown() > 0) {
            return false;
        }
        PixelForm current = pixels.getFormType();
        if (action.requiresAbility() && !pixels.isAbilityEnabled() && current == PixelForm.HUMAN) {
            return false;
        }
        if (!action.accepts(current)) {
            return false;
        }
        boolean ok = switch (action) {
            case TOGGLE_ABILITY -> toggleAbility(player, pixels, current);
            case TOGGLE_PUDDLE -> togglePuddle(player, pixels, current);
            case TELEPORT -> TeleportSystem.teleport(player);
            case TOGGLE_CUBE -> toggleCube(player, pixels, current);
            case TOGGLE_SLIME -> toggleSlime(player, pixels, current);
            case TOGGLE_BLOCK -> toggleBlock(player, pixels, current);
            case LEAVE_WATER_FORM -> leaveWaterForm(player, pixels);
            case SURFACE -> surface(player, pixels);
            case COPY_MOB -> false; // handled by MobTransformation with the target entity
        };
        if (ok) {
            pixels.setAbilityCooldown(COOLDOWN_TICKS);
            PixelModNetworking.broadcast(player);
        }
        return ok;
    }

    // ------------------------------------------------------------------ forms

    private static boolean toggleAbility(ServerPlayerEntity player, PlayerPixels pixels, PixelForm current) {
        if (current != PixelForm.HUMAN) {
            return transform(player, pixels, PixelForm.HUMAN);
        }
        pixels.setAbilityEnabled(!pixels.isAbilityEnabled());
        if (pixels.isAbilityEnabled()) {
            return transform(player, pixels, PixelForm.VOXEL);
        }
        return true;
    }

    private static boolean togglePuddle(ServerPlayerEntity player, PlayerPixels pixels, PixelForm current) {
        if (current == PixelForm.PUDDLE) {
            return transform(player, pixels, PixelForm.VOXEL);
        }
        if (player.getEntityWorld().getRegistryKey() == World.NETHER) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.no_nether"), true);
            return false;
        }
        if (!WaterTransformation.hasWaterBucket(player)) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.need_bucket"), true);
            return false;
        }
        return transform(player, pixels, PixelForm.PUDDLE);
    }

    private static boolean toggleCube(ServerPlayerEntity player, PlayerPixels pixels, PixelForm current) {
        return transform(player, pixels, current == PixelForm.CUBE ? PixelForm.VOXEL : PixelForm.CUBE);
    }

    private static boolean toggleSlime(ServerPlayerEntity player, PlayerPixels pixels, PixelForm current) {
        return transform(player, pixels, current == PixelForm.SLIME ? PixelForm.VOXEL : PixelForm.SLIME);
    }

    private static boolean toggleBlock(ServerPlayerEntity player, PlayerPixels pixels, PixelForm current) {
        if (current == PixelForm.BLOCK) {
            return transform(player, pixels, PixelForm.VOXEL);
        }
        ItemStack stack = player.getMainHandStack();
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.need_block"), true);
            return false;
        }
        BlockState state = blockItem.getBlock().getDefaultState();
        if (!PlayerPhysics.isDisguisable(state)) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.bad_block"), true);
            return false;
        }
        FormData data = FormData.of(PixelForm.BLOCK);
        Vec3d pos = player.getEntityPos();
        Optional<Vec3d> safe = PlayerPhysics.findSafePosition(player.getEntityWorld(), pos, PlayerPhysics.BLOCK_DIMENSIONS, 2);
        if (safe.isEmpty()) {
            return false;
        }
        pixels.setForm(data.withBlock(PlayerPhysics.blockStateToNbt(state)));
        applyFormEffects(player, pixels, PixelForm.BLOCK);
        return true;
    }

    private static boolean leaveWaterForm(ServerPlayerEntity player, PlayerPixels pixels) {
        PixelForm current = pixels.getFormType();
        if (current == PixelForm.BOAT || current == PixelForm.PUDDLE) {
            return transform(player, pixels, PixelForm.HUMAN);
        }
        return false;
    }

    private static boolean surface(ServerPlayerEntity player, PlayerPixels pixels) {
        if (player.getEntityWorld().getRegistryKey() == World.NETHER) {
            return false;
        }
        if (!player.isTouchingWater()) {
            return false;
        }
        pixels.setAbilityEnabled(true);
        return transform(player, pixels, PixelForm.BOAT);
    }

    /** Mob transformation entry point (right click on a mob). */
    public static boolean copyMob(ServerPlayerEntity player, Entity target) {
        PlayerPixels pixels = PixelAttachments.get(player);
        if (pixels.getAbilityCooldown() > 0) {
            return false;
        }
        if (!pixels.isAbilityEnabled() && pixels.getFormType() == PixelForm.HUMAN) {
            return false;
        }
        if (!MobTransformation.isSupported(target)) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.unsupported_mob"), true);
            return false;
        }
        FormData data = MobTransformation.capture(player, target);
        if (data == null) {
            return false;
        }
        // Validate the new hitbox BEFORE committing the form.
        EntityDimensions dimensions = PlayerPhysics.mobDimensions(player.getEntityWorld(), data).orElse(PlayerPhysics.VOXEL_DIMENSIONS);
        Optional<Vec3d> safe = PlayerPhysics.findSafePosition(player.getEntityWorld(), player.getEntityPos(), dimensions, 4);
        if (safe.isEmpty()) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.no_space"), true);
            return false;
        }
        Vec3d destination = safe.get();
        pixels.setForm(data);
        if (destination.squaredDistanceTo(player.getEntityPos()) > 0.01D) {
            player.requestTeleport(destination.x, destination.y, destination.z);
        }
        applyFormEffects(player, pixels, PixelForm.MOB);
        pixels.setAbilityCooldown(COOLDOWN_TICKS);
        PixelModNetworking.broadcast(player);
        return true;
    }

    // ------------------------------------------------------------------ core

    /** Commits a form change: validates geometry, applies hitbox, plays the dissolve animation. */
    public static boolean transform(ServerPlayerEntity player, PlayerPixels pixels, PixelForm target) {
        PixelForm current = pixels.getFormType();
        if (current == target) {
            return false;
        }
        EntityDimensions dimensions = PlayerPhysics.dimensionsFor(player.getEntityWorld(), FormData.of(target));
        if (dimensions.width() > player.getWidth() || dimensions.height() > player.getHeight()) {
            // Growing: must not embed the player in blocks.
            Optional<Vec3d> safe = PlayerPhysics.findSafePosition(player.getEntityWorld(), player.getEntityPos(), dimensions, 3);
            if (safe.isEmpty()) {
                player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.no_space"), true);
                return false;
            }
            Vec3d destination = safe.get();
            if (destination.squaredDistanceTo(player.getEntityPos()) > 0.01D) {
                player.requestTeleport(destination.x, destination.y, destination.z);
            }
        }
        FormData data = switch (target) {
            case HUMAN -> FormData.human();
            case BLOCK -> pixels.getFormType() == PixelForm.BLOCK ? pixels.getForm() : FormData.of(PixelForm.BLOCK);
            case MOB -> pixels.getFormType() == PixelForm.MOB ? pixels.getForm() : FormData.of(PixelForm.MOB);
            default -> FormData.of(target);
        };
        pixels.setForm(data);
        pixels.setDissolveTicks(DISSOLVE_TICKS);
        applyFormEffects(player, pixels, target);
        // The hitbox comes from LivingEntityDimensionsMixin; recalculating applies it immediately.
        player.calculateDimensions();
        return true;
    }

    private static void applyFormEffects(ServerPlayerEntity player, PlayerPixels pixels, PixelForm form) {
        if (form == PixelForm.HUMAN) {
            pixels.setWallNormalSide(-1);
            pixels.setCrawl(0.0F, 0.0F);
        }
        if (form == PixelForm.PUDDLE || form == PixelForm.BOAT) {
            player.fallDistance = 0.0D;
        }
        ServerWorld world = player.getEntityWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_BREAK, SoundCategory.PLAYERS, 0.6F, 1.6F);
    }

    /** Called by the world tick for each player. Handles water auto-boat and fall shattering. */
    public static void tick(ServerPlayerEntity player) {
        PlayerPixels pixels = PixelAttachments.get(player);
        pixels.tickForm();
        if (pixels.getAbilityCooldown() > 0) {
            pixels.setAbilityCooldown(pixels.getAbilityCooldown() - 1);
        }
        if (pixels.getDissolveTicks() > 0) {
            pixels.setDissolveTicks(pixels.getDissolveTicks() - 1);
        }
        PixelForm form = pixels.getFormType();
        if (form == PixelForm.HUMAN) {
            return;
        }
        // Water: land on the surface -> automatic boat form.
        if ((form == PixelForm.VOXEL || form == PixelForm.SLIME) && player.isTouchingWater()) {
            if (player.getEntityWorld().getRegistryKey() != World.NETHER) {
                transform(player, pixels, PixelForm.BOAT);
                PixelModNetworking.broadcast(player);
            }
            player.fallDistance = 0.0D;
        }
        if (form == PixelForm.BOAT && !player.isTouchingWater()) {
            if (player.isOnGround()) {
                transform(player, pixels, PixelForm.VOXEL);
                PixelModNetworking.broadcast(player);
            }
        }
        if (form == PixelForm.PUDDLE && player.isTouchingWater()) {
            player.fallDistance = 0.0D;
        }
        // Puddle: player can't move, keeps itself at the ground.
        if (form == PixelForm.PUDDLE) {
            player.setVelocity(0.0D, Math.min(0.0D, player.getVelocity().y), 0.0D);
            player.fallDistance = 0.0D;
        }
        // Slime form: determine the surface normal for the renderer & gravity direction.
        if (form == PixelForm.SLIME) {
            WallMovement.tick(player, pixels);
        }
        if (form == PixelForm.BOAT) {
            BoatTransformation.tick(player, pixels);
        }
        if (form == PixelForm.PUDDLE) {
            WaterTransformation.tick(player, pixels);
        }
        // Block form: keep the player glued to the ground so the disguise never floats.
        if (form == PixelForm.BLOCK) {
            player.fallDistance = 0.0D;
        }
    }

    /** Called from a mixin when the player lands (fall damage event). */
    public static void onLanded(ServerPlayerEntity player, double fallDistance) {
        PlayerPixels pixels = PixelAttachments.get(player);
        PixelForm form = pixels.getFormType();
        if (form == PixelForm.HUMAN) {
            return;
        }
        if (form == PixelForm.PUDDLE || form == PixelForm.BOAT) {
            player.fallDistance = 0.0D;
            return;
        }
        if (fallDistance >= SHATTER_FALL_DISTANCE) {
            float strength = (float) Math.min(4.0D, fallDistance / 4.0D);
            pixels.setBurst(player.getX(), player.getY(), player.getZ(), strength, 16);
            pixels.setDissolveTicks(DISSOLVE_TICKS);
            player.getEntityWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ENTITY_SHULKER_BULLET_HIT, SoundCategory.PLAYERS, 1.0F, 0.7F);
            PixelModNetworking.broadcast(player);
        }
        if (fallDistance > MAX_FALL_DAMAGE_DISTANCE) {
            // Above the threshold the swarm still takes reduced damage: it is not invulnerable.
            float excess = (float) (fallDistance - MAX_FALL_DAMAGE_DISTANCE);
            player.damage(player.getEntityWorld(), player.getEntityWorld().getDamageSources().fall(), excess * 0.5F);
        }
    }

    /** Force-reset a player (death, logout, world change). */
    public static void reset(Entity player) {
        if (player instanceof PlayerEntity playerEntity) {
            PlayerPixels pixels = PixelAttachments.peek(playerEntity);
            if (pixels != null) {
                pixels.setAbilityEnabled(false);
                pixels.reset();
            }
        }
    }

    public static String describe(PixelForm form) {
        return switch (form) {
            case HUMAN -> "human";
            case VOXEL -> "voxel swarm";
            case CUBE -> "cube";
            case SLIME -> "slime";
            case BLOCK -> "block";
            case PUDDLE -> "puddle";
            case BOAT -> "boat";
            case MOB -> "mob";
        };
    }
}
