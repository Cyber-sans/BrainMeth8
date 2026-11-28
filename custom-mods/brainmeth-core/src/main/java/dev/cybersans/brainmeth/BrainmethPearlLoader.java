package dev.cybersans.brainmeth;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.slf4j.Logger;

import java.util.Comparator;

/**
 * Keeps a thrown Bosses of Mass Destruction charged ender pearl ticking for the
 * whole flight. EnderPearl Chunkload only covers vanilla pearls; the BOMD pearl
 * is its own projectile, so it froze at the edge of the simulation distance.
 *
 * Each tick the pearl adds short-lived region tickets on its current chunk and
 * the chunk it will be in next tick. Tickets expire on their own ~2s after the
 * pearl lands. Loading only happens while the thrower is online, so a charged
 * pearl parked in a stasis chamber cannot become a permanent chunk loader.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethPearlLoader {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation CHARGED_PEARL_ID =
        ResourceLocation.fromNamespaceAndPath("bosses_of_mass_destruction", "charged_ender_pearl");
    private static final int RADIUS = 2;
    private static final int LIFESPAN_TICKS = 40;
    private static final TicketType<ChunkPos> TICKET =
        TicketType.create("brainmeth_charged_pearl", Comparator.comparingLong(ChunkPos::toLong), LIFESPAN_TICKS);

    /** Resolved once at server start; null means BOMD's pearl is absent and the hook is a no-op. */
    private static EntityType<?> chargedPearl;

    private BrainmethPearlLoader() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        chargedPearl = BuiltInRegistries.ENTITY_TYPE.getOptional(CHARGED_PEARL_ID).orElse(null);
        if (chargedPearl == null) {
            LOGGER.warn("Charged pearl chunk loading disabled: entity {} not registered", CHARGED_PEARL_ID);
        } else {
            LOGGER.info("Charged pearl chunk loading active for {}", CHARGED_PEARL_ID);
        }
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        EntityType<?> target = chargedPearl;
        if (target == null || entity.getType() != target) return;
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (!(entity instanceof Projectile pearl)) return;
        if (!(pearl.getOwner() instanceof ServerPlayer owner) || owner.hasDisconnected()) return;

        ChunkPos here = entity.chunkPosition();
        level.getChunkSource().addRegionTicket(TICKET, here, RADIUS, here);

        Vec3 next = entity.position().add(entity.getDeltaMovement());
        ChunkPos ahead = new ChunkPos(((int) Math.floor(next.x)) >> 4, ((int) Math.floor(next.z)) >> 4);
        if (!ahead.equals(here)) {
            level.getChunkSource().addRegionTicket(TICKET, ahead, RADIUS, ahead);
        }
    }
}
