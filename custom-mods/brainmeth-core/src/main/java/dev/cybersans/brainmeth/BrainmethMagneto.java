package dev.cybersans.brainmeth;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.Explosion;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Magneto Repulsion Device (legendary bounty reward, tagged lightning rod).
 * Once placed it pushes every mob and player (the placer too) away from it
 * for one minute with a force of 2.5x normal gravity, fading to nothing at
 * 48 blocks. Players get additive knockback impulses (like wind charges) so
 * their own movement is not overridden. With the rod at the centre of a 5x5x5 copper cube (every block
 * of the outer shell is a full copper block: any oxidation, waxed, cut or
 * chiseled) the strength and range double to 96 blocks. Then it breaks for
 * good. A device that is broken early is spent and drops nothing.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethMagneto {
    private static final int LIFETIME_TICKS = 60 * 20;
    private static final double RADIUS = 48.0;
    /** Push per tick at the rod, in blocks/tick^2: 2.5x normal gravity (0.08). */
    private static final double STRENGTH = 0.2;
    /** Players are pushed with an additive impulse every few ticks (see push()). */
    private static final int PLAYER_IMPULSE_TICKS = 2;
    private static final Pattern COPPER =
        Pattern.compile("(waxed_)?((exposed|weathered|oxidized)_)?(cut_|chiseled_)?copper(_block)?");

    private static final class Device {
        final ServerLevel level;
        final BlockPos pos;
        final long endTick;
        boolean cube;

        Device(ServerLevel level, BlockPos pos, long endTick) {
            this.level = level;
            this.pos = pos;
            this.endTick = endTick;
        }
    }

    private record Pending(ServerLevel level, long tick) {}

    private static MinecraftServer activeServer;
    private static final List<Device> devices = new ArrayList<>();
    private static final Map<UUID, Pending> pending = new HashMap<>();

    private BrainmethMagneto() {}

    @SubscribeEvent
    public static void onUseOnBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !(event.getLevel() instanceof ServerLevel level)) return;
        ItemStack held = event.getItemStack();
        if (!held.is(Items.LIGHTNING_ROD) || !BrainmethLegendaries.kind(held).equals("magneto_repulsion_device")) return;
        pending.put(player.getUUID(), new Pending(level, level.getGameTime()));
        // Do not cancel: vanilla placement checks support and protection.
    }

    @SubscribeEvent
    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !(event.getLevel() instanceof ServerLevel level)
            || !event.getPlacedBlock().is(Blocks.LIGHTNING_ROD)) return;
        Pending placed = pending.remove(player.getUUID());
        if (placed == null || placed.level() != level || placed.tick() != level.getGameTime()) return;
        Device device = new Device(level, event.getPos().immutable(), level.getGameTime() + LIFETIME_TICKS);
        device.cube = inCopperCube(level, device.pos);
        devices.add(device);
        level.playSound(null, device.pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 2.0F, 0.6F);
    }

    @SubscribeEvent
    public static void onDrops(BlockDropsEvent event) {
        if (!event.getState().is(Blocks.LIGHTNING_ROD)) return;
        for (Device device : devices) {
            if (device.level == event.getLevel() && device.pos.equals(event.getPos())) {
                event.getDrops().clear();
                return;
            }
        }
    }

    static boolean isCopper(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("minecraft") && COPPER.matcher(id.getPath()).matches();
    }

    static boolean inCopperCube(ServerLevel level, BlockPos centre) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != 2) continue;
                    if (!isCopper(level.getBlockState(centre.offset(dx, dy, dz)))) return false;
                }
            }
        }
        return true;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (activeServer != server) {
            activeServer = server;
            devices.clear();
            pending.clear();
        }
        Iterator<Device> it = devices.iterator();
        while (it.hasNext()) {
            Device device = it.next();
            ServerLevel level = device.level;
            if (!level.hasChunkAt(device.pos)) continue;
            if (!level.getBlockState(device.pos).is(Blocks.LIGHTNING_ROD)) { it.remove(); continue; }
            long now = level.getGameTime();
            if (now >= device.endTick) {
                level.destroyBlock(device.pos, false);
                level.playSound(null, device.pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 2.0F, 0.6F);
                it.remove();
                continue;
            }
            if (now % 20 == 0) {
                device.cube = inCopperCube(level, device.pos);
                Vec3 c = Vec3.atCenterOf(device.pos);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y + 0.5, c.z, 12, 0.3, 0.6, 0.3, 0.1);
            }
            push(device);
        }
    }

    private static void push(Device device) {
        double radius = device.cube ? RADIUS * 2 : RADIUS;
        double strength = device.cube ? STRENGTH * 2 : STRENGTH;
        Vec3 centre = Vec3.atCenterOf(device.pos);
        boolean playerTick = device.level.getGameTime() % PLAYER_IMPULSE_TICKS == 0;
        for (LivingEntity entity : device.level.getEntitiesOfClass(LivingEntity.class,
                 new AABB(device.pos).inflate(radius), e -> e.isAlive() && !e.isSpectator())) {
            Vec3 away = entity.position().add(0, entity.getBbHeight() / 2, 0).subtract(centre);
            double distance = away.length();
            if (distance > radius || distance < 0.01) continue;
            // Square-root falloff keeps it strong most of the way out, fading to nothing at the edge.
            double force = strength * Math.sqrt(1.0 - distance / radius);
            Vec3 push = away.scale(force / distance);
            if (entity instanceof ServerPlayer player) {
                // A player's own client owns their movement, so setting their velocity from the
                // server's stale copy fights their input (it felt like being slowed down).
                // An explosion packet's knockback is ADDED to the client's real velocity instead,
                // the same way wind charges push players.
                if (playerTick) sendImpulse(player, centre, push.scale(PLAYER_IMPULSE_TICKS));
            } else {
                entity.setDeltaMovement(entity.getDeltaMovement().add(push));
                entity.hurtMarked = true;
            }
        }
    }

    private static void sendImpulse(ServerPlayer player, Vec3 centre, Vec3 impulse) {
        Holder<SoundEvent> silent = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.EMPTY);
        player.connection.send(new ClientboundExplodePacket(centre.x, centre.y, centre.z, 0.0F, List.of(),
            impulse, Explosion.BlockInteraction.KEEP, ParticleTypes.ELECTRIC_SPARK, ParticleTypes.ELECTRIC_SPARK, silent));
    }
}
