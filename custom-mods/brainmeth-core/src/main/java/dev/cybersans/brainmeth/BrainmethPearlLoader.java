package dev.cybersans.brainmeth;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.Comparator;

/**
 * Keeps a thrown Bosses of Mass Destruction charged ender pearl ticking for the
 * whole flight. EnderPearl Chunkload only covers vanilla pearls; the BOMD pearl
 * is its own projectile, so it froze at the edge of the simulation distance.
 *
 * Each tick the pearl adds short-lived region tickets on its current chunk and
 * the chunk it will be in next tick. The tickets expire on their own a couple
 * of seconds after the pearl lands, so nothing stays loaded.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethPearlLoader {
    private static final ResourceLocation CHARGED_PEARL =
        ResourceLocation.fromNamespaceAndPath("bosses_of_mass_destruction", "charged_ender_pearl");
    private static final int RADIUS = 2;
    private static final int LIFESPAN_TICKS = 40;
    private static final TicketType<ChunkPos> TICKET =
        TicketType.create("brainmeth_charged_pearl", Comparator.comparingLong(ChunkPos::toLong), LIFESPAN_TICKS);

    private BrainmethPearlLoader() {}

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (!CHARGED_PEARL.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()))) return;

        ChunkPos here = entity.chunkPosition();
        level.getChunkSource().addRegionTicket(TICKET, here, RADIUS, here);

        Vec3 next = entity.position().add(entity.getDeltaMovement());
        ChunkPos ahead = new ChunkPos(((int) Math.floor(next.x)) >> 4, ((int) Math.floor(next.z)) >> 4);
        if (!ahead.equals(here)) {
            level.getChunkSource().addRegionTicket(TICKET, ahead, RADIUS, ahead);
        }
    }
}
