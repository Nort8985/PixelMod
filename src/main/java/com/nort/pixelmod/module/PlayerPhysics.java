package com.nort.pixelmod.module;

import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryEntryLookup;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import net.minecraft.block.ShapeContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * All hitbox / dimension logic for every PixelMod form.
 *
 * <p>Sizes are picked so vanilla collision behaviour still applies: every permanent resize is
 * validated against the world first, so a player can never be embedded inside blocks.</p>
 */
public final class PlayerPhysics {
    /** Voxel swarm: almost vanilla footprint. */
    public static final EntityDimensions VOXEL_DIMENSIONS = EntityDimensions.changing(0.6F, 1.7F);
    /** Compressed cube: fits through 1-block holes and between iron bars. */
    public static final EntityDimensions CUBE_DIMENSIONS = EntityDimensions.changing(0.35F, 0.35F);
    /** Slime form: wide/flat so it visually hugs surfaces. */
    public static final EntityDimensions SLIME_DIMENSIONS = EntityDimensions.changing(0.7F, 0.7F);
    /** Puddle: flat, resting on top of a block face. */
    public static final EntityDimensions PUDDLE_DIMENSIONS = EntityDimensions.changing(0.6F, 0.15F);
    /** Boat: matches the vanilla boat box (1.375 x 0.5625) but a bit narrower for control. */
    public static final EntityDimensions BOAT_DIMENSIONS = EntityDimensions.changing(1.1F, 0.45F);
    /** Block disguise: exactly one cube. */
    public static final EntityDimensions BLOCK_DIMENSIONS = EntityDimensions.changing(1.0F, 1.0F);

    public static final EntityDimensions VANILLA_PLAYER = EntityDimensions.changing(0.6F, 1.8F);

    private static final double CLEARANCE = 1.0E-3;

    private PlayerPhysics() {
    }

    /** Dimensions used by a form, given its data (mob forms use the copied entity size). */
    public static EntityDimensions dimensionsFor(World world, FormData data) {
        return switch (data.form()) {
            case HUMAN -> VANILLA_PLAYER;
            case VOXEL -> VOXEL_DIMENSIONS;
            case CUBE -> CUBE_DIMENSIONS;
            case SLIME -> SLIME_DIMENSIONS;
            case BLOCK -> BLOCK_DIMENSIONS;
            case PUDDLE -> PUDDLE_DIMENSIONS;
            case BOAT -> BOAT_DIMENSIONS;
            case MOB -> mobDimensions(world, data).orElse(VOXEL_DIMENSIONS);
        };
    }

    /** Dimensions of the copied mob (scaled exactly like vanilla, including babies). */
    public static Optional<EntityDimensions> mobDimensions(World world, FormData data) {
        EntityType<?> type = MobTransformation.resolveType(data.entityType());
        if (type == null) {
            return Optional.empty();
        }
        Entity probe = null;
        try {
            probe = type.create(world);
        } catch (Throwable ignored) {
            // Some modded types need a fully initialised world.
        }
        if (probe == null) {
            return Optional.of(type.getDimensions());
        }
        try {
            return Optional.of(probe.getDimensions(net.minecraft.entity.EntityPose.STANDING));
        } catch (Throwable ignored) {
            return Optional.of(type.getDimensions());
        } finally {
            probe.discard();
        }
    }

    /**
     * Applies the correct hitbox for the player's current form.
     *
     * @param allowShrink when false, a resize that would embed the player inside blocks is rejected
     * @return true when the dimensions changed
     */
    public static boolean applyDimensions(PlayerEntity player, boolean allowShrink) {
        PlayerPixels pixels = PixelAttachments.get(player);
        FormData data = pixels.getForm();
        EntityDimensions target = dimensionsFor(player.getWorld(), data);
        if (target == null) {
            target = VANILLA_PLAYER;
        }
        EntityDimensions current = player.getDimensions(player.getPose());
        if (Math.abs(current.width() - target.width()) < CLEARANCE && Math.abs(current.height() - target.height()) < CLEARANCE) {
            return false;
        }
        if (!allowShrink && !fits(player.getWorld(), player.getX(), player.getY(), player.getZ(), target)) {
            return false;
        }
        player.refreshDimensions(); // hook in PlayerEntityMixin applies the form size
        return true;
    }

    /** True when a box of {@code dimensions} centred on the given position has no collisions. */
    public static boolean fits(World world, double x, double y, double z, EntityDimensions dimensions) {
        Box box = dimensions.getBoxAt(x, y, z);
        if (box.minY < world.getBottomY() || box.maxY > world.getTopYInclusive()) {
            return false;
        }
        return world.isSpaceEmpty(box.contract(CLEARANCE));
    }

    /**
     * Tests whether every block the player currently intersects can be passed through in this form
     * (iron bars, doors, gaps). Used to let small forms squeeze through holes.
     */
    public static boolean canPassThroughOverlappingBlocks(PlayerEntity player) {
        Box box = player.getBoundingBox().contract(0.05D);
        for (BlockPos pos : BlockPos.iterate(
                MathHelper.floor(box.minX), MathHelper.floor(box.minY), MathHelper.floor(box.minZ),
                MathHelper.floor(box.maxX), MathHelper.floor(box.maxY), MathHelper.floor(box.maxZ))) {
            BlockState state = player.getWorld().getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (!PlayerPhysics.isBarrierLike(state)) {
                return false;
            }
            VoxelShape shape = state.getCollisionShape(player.getWorld(), pos, ShapeContext.of(player));
            if (shape.isEmpty()) {
                continue;
            }
            Box blockBox = shape.getBoundingBox().offset(pos);
            Box overlap = blockBox.intersection(player.getBoundingBox());
            if (overlap.getXLength() > 0.3D && overlap.getYLength() > 0.3D && overlap.getZLength() > 0.3D) {
                return false;
            }
        }
        return true;
    }

    /** Blocks a small voxel form is allowed to occupy (thin furniture / openings). */
    public static boolean isBarrierLike(BlockState state) {
        return state.isIn(net.minecraft.registry.tag.BlockTags.BARS)
                || state.isIn(net.minecraft.registry.tag.BlockTags.DOORS)
                || state.isIn(net.minecraft.registry.tag.BlockTags.TRAPDOORS)
                || state.isIn(net.minecraft.registry.tag.BlockTags.FENCES)
                || state.isIn(net.minecraft.registry.tag.BlockTags.FENCE_GATES);
    }

    /** Finds the nearest safe position (used by teleport, un-stuck logic and mob forms). */
    public static Optional<Vec3d> findSafePosition(World world, Vec3d around, EntityDimensions dimensions, int radius) {
        Vec3d best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dy = radius; dy >= -radius; dy--) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    double x = MathHelper.floor(around.x) + 0.5D + dx;
                    double y = MathHelper.floor(around.y) + dy;
                    double z = MathHelper.floor(around.z) + 0.5D + dz;
                    if (!world.isInBuildLimit(BlockPos.ofFloored(x, y, z))) {
                        continue;
                    }
                    if (!fits(world, x, y, z, dimensions)) {
                        continue;
                    }
                    Box box = dimensions.getBoxAt(x, y, z);
                    boolean unsafe = false;
                    for (BlockPos pos : BlockPos.iterate(
                            MathHelper.floor(box.minX), MathHelper.floor(box.minY), MathHelper.floor(box.minZ),
                            MathHelper.floor(box.maxX), MathHelper.floor(box.maxY), MathHelper.floor(box.maxZ))) {
                        BlockState state = world.getBlockState(pos);
                        if (state.isOf(Blocks.LAVA) || state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE)
                                || state.isOf(Blocks.CACTUS) || state.isOf(Blocks.POWDER_SNOW) || state.isOf(Blocks.BARRIER)) {
                            unsafe = true;
                            break;
                        }
                    }
                    if (unsafe) {
                        continue;
                    }
                    double distance = around.squaredDistanceTo(x, y, z);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = new Vec3d(x, y, z);
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** Direction id of the surface the swarm is attached to, or -1 when none. */
    public static int detectSurfaceNormal(World world, Vec3d position, double reach) {
        Vec3d[] directions = {
                new Vec3d(0, -1, 0), new Vec3d(0, 1, 0), new Vec3d(0, 0, -1),
                new Vec3d(0, 0, 1), new Vec3d(-1, 0, 0), new Vec3d(1, 0, 0)
        };
        for (int i = 0; i < directions.length; i++) {
            Vec3d direction = directions[i];
            Vec3d start = position;
            Vec3d end = start.add(direction.multiply(reach));
            net.minecraft.util.hit.BlockHitResult hit = world.raycast(new RaycastContext(
                    start, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE,
                    (Entity) null));
            if (hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK && hit.getSide() == Direction.values()[i]) {
                return i;
            }
        }
        return -1;
    }

    /** True when the player stands on (or touches) a surface that can be crawled on. */
    public static boolean hasCrawlableSurface(World world, Vec3d position) {
        return detectSurfaceNormal(world, position, 0.4D) >= 0;
    }

    /** Blocks that are safe to disguise as (has collision, not a fluid, not a marker). */
    public static boolean isDisguisable(BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.hasBlockEntity()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(null, BlockPos.ORIGIN);
        return !shape.isEmpty();
    }

    public static NbtCompound blockStateToNbt(BlockState state) {
        return state == null ? new NbtCompound() : NbtHelper.fromBlockState(state);
    }

    public static BlockState blockStateFromNbt(World world, NbtCompound tag) {
        if (tag == null || tag.isEmpty()) {
            return null;
        }
        try {
            if (world != null) {
                RegistryEntryLookup<net.minecraft.block.Block> lookup = world.getRegistryManager().getOrThrow(net.minecraft.registry.RegistryKeys.BLOCK);
                return NbtHelper.toBlockState(lookup, tag);
            }
        } catch (Throwable ignored) {
            // fall through to the plain registry lookup
        }
        try {
            return Registries.BLOCK.get(net.minecraft.util.Identifier.tryParse(tag.getString("Name").orElse("")))
                    .map(net.minecraft.block.Block::getDefaultState)
                    .orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Push the player out of overlapping geometry in a single step (safe fallback). */
    public static void nudgeOutOfBlocks(PlayerEntity player) {
        if (!player.getWorld().isClient() && player.getWorld() instanceof net.minecraft.server.world.ServerWorld serverWorld) {
            Optional<Vec3d> safe = findSafePosition(serverWorld, player.getPos(), dimensionsFor(serverWorld, PixelAttachments.get(player).getForm()), 3);
            safe.ifPresent(pos -> player.requestTeleport(pos.x, pos.y, pos.z));
        }
    }

    public static List<BlockPos> freeNeighbours(World world, BlockPos pos) {
        List<BlockPos> list = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            BlockPos offset = pos.offset(direction);
            if (world.isInBuildLimit(offset) && world.getBlockState(offset).getCollisionShape(world, offset).isEmpty()) {
                list.add(offset);
            }
        }
        return list;
    }
}
