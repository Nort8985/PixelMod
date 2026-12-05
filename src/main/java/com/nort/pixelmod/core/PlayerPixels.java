package com.nort.pixelmod.core;

import net.minecraft.nbt.NbtCompound;

/**
 * Per-player PixelMod state, attached to every {@link net.minecraft.world.entity.player.Player}.
 * Instances are created lazily and never removed while the player exists.
 *
 * <p>The instance lives on both logical sides: the server copy is authoritative, the client
 * copy is a replica driven by {@code PixelModNetworking}.</p>
 */
public final class PlayerPixels {
    /** Whether the voxel ability is enabled at all (V toggle). */
    private boolean abilityEnabled;
    private FormData form = FormData.human();

    /** Server-side timers. */
    private int abilityCooldown;
    /** Ticks the player has been in the current form. */
    private int formTicks;
    /** Ticks remaining of the "collapse / re-assemble" animation. */
    private int dissolveTicks;
    /** True while the shape is currently dissolving (cannot transform again). */
    private boolean transitioning;

    /** Server-side: pending impact burst position (fall damage > threshold). */
    private double burstX;
    private double burstY;
    private double burstZ;
    private float burstStrength;
    private int burstTicks;

    /** Slime wall-crawling state, synchronized to the client for rendering orientation. */
    private int wallNormalSide = -1; // -1 = floor, 0..5 = Direction id of the surface normal the swarm sticks to
    private float crawlPitch;
    private float crawlYaw;

    /** Client-side helper: last known skin id so the voxel model can be rebuilt on change. */
    private long skinStamp;

    public boolean isAbilityEnabled() {
        return abilityEnabled;
    }

    public void setAbilityEnabled(boolean abilityEnabled) {
        this.abilityEnabled = abilityEnabled;
    }

    public FormData getForm() {
        return form;
    }

    public PixelForm getFormType() {
        return form.form();
    }

    public void setForm(FormData form) {
        this.form = form;
        this.formTicks = 0;
    }

    public int getFormTicks() {
        return formTicks;
    }

    public void setFormTicks(int formTicks) {
        this.formTicks = formTicks;
    }

    public void tickForm() {
        if (this.formTicks < Integer.MAX_VALUE) {
            this.formTicks++;
        }
        if (this.burstTicks > 0) {
            this.burstTicks--;
        }
    }

    public int getAbilityCooldown() {
        return abilityCooldown;
    }

    public void setAbilityCooldown(int abilityCooldown) {
        this.abilityCooldown = abilityCooldown;
    }

    public int getDissolveTicks() {
        return dissolveTicks;
    }

    public void setDissolveTicks(int dissolveTicks) {
        this.dissolveTicks = dissolveTicks;
    }

    public boolean isTransitioning() {
        return transitioning;
    }

    public void setTransitioning(boolean transitioning) {
        this.transitioning = transitioning;
    }

    public double getBurstX() {
        return burstX;
    }

    public double getBurstY() {
        return burstY;
    }

    public double getBurstZ() {
        return burstZ;
    }

    public float getBurstStrength() {
        return burstStrength;
    }

    public int getBurstTicks() {
        return burstTicks;
    }

    public void setBurst(double x, double y, double z, float strength, int ticks) {
        this.burstX = x;
        this.burstY = y;
        this.burstZ = z;
        this.burstStrength = strength;
        this.burstTicks = ticks;
    }

    public int getWallNormalSide() {
        return wallNormalSide;
    }

    public void setWallNormalSide(int wallNormalSide) {
        this.wallNormalSide = wallNormalSide;
    }

    public float getCrawlPitch() {
        return crawlPitch;
    }

    public float getCrawlYaw() {
        return crawlYaw;
    }

    public void setCrawl(float pitch, float yaw) {
        this.crawlPitch = pitch;
        this.crawlYaw = yaw;
    }

    public long getSkinStamp() {
        return skinStamp;
    }

    public void setSkinStamp(long skinStamp) {
        this.skinStamp = skinStamp;
    }

    public void reset() {
        this.form = FormData.human();
        this.formTicks = 0;
        this.dissolveTicks = 0;
        this.transitioning = false;
        this.burstTicks = 0;
        this.wallNormalSide = -1;
        this.crawlPitch = 0.0F;
        this.crawlYaw = 0.0F;
    }

    public NbtCompound toNbt() {
        NbtCompound tag = new NbtCompound();
        tag.putBoolean("Enabled", abilityEnabled);
        tag.putInt("Cooldown", abilityCooldown);
        return tag;
    }

    public void readNbt(NbtCompound tag) {
        this.abilityEnabled = tag.getBoolean("Enabled", false);
        this.abilityCooldown = tag.getInt("Cooldown", 0);
    }
}
