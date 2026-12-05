package com.nort.pixelmod.module;

import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;

/**
 * Block disguise helpers: state resolution, disguise validation and the poof particles that
 * play when a player turns into / out of a block.
 */
public final class BlockDisguise {
    private BlockDisguise() {
    }

    public static BlockState stateOf(PlayerEntity player) {
        FormData data = PixelAttachments.get(player).getForm();
        if (data.form() != PixelForm.BLOCK && data.blockState() != null && !data.blockState().isEmpty()) {
            // the player keeps the last chosen block even after leaving the form
        }
        if (data.blockState() == null || data.blockState().isEmpty()) {
            return null;
        }
        BlockState state = PlayerPhysics.blockStateFromNbt(player.getWorld(), data.blockState());
        return state == null || state.isAir() ? null : state;
    }

    public static void playTransformFx(ServerPlayerEntity player, BlockState state) {
        if (state == null) {
            return;
        }
        player.getServerWorld().spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                player.getX(), player.getY() + 0.9D, player.getZ(), 48, 0.5D, 0.8D, 0.5D, 0.05D);
        player.getServerWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
                state.getSoundGroup().getPlaceSound(), SoundCategory.PLAYERS, 0.8F, 1.0F);
    }
}
