package dev.cybersans.brainmeth;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.GrindstoneEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Anti-Gravity Boots (legendary bounty reward, tagged iron boots).
 * Worn: gravity is reversed, so the wearer falls upward at normal gravity
 * speed until they take them off, the boots break, or something overhead
 * stops them. Slamming into a ceiling hurts exactly like landing from the
 * same height. One durability point per 10 seconds worn (195 = 32.5 minutes).
 * Dropped: the item falls upward too and keeps rising until it despawns.
 * No anvil, grindstone or enchantments (including Mending and Unbreaking).
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethAntiGravity {
    private static final ResourceLocation REVERSE_GRAVITY =
        ResourceLocation.fromNamespaceAndPath(BrainmethCore.MOD_ID, "anti_gravity_boots");
    private static final int WEAR_TICKS_PER_DURABILITY = 200;
    private static final double ITEM_GRAVITY = 0.04;

    private static MinecraftServer activeServer;
    /** Player -> {last Y, distance risen since leaving a surface}. */
    private static final Map<UUID, double[]> rising = new HashMap<>();
    private static final List<ItemEntity> floating = new ArrayList<>();

    private BrainmethAntiGravity() {}

    static boolean isBoots(ItemStack stack) {
        return stack.is(Items.IRON_BOOTS) && BrainmethLegendaries.kind(stack).equals("anti_gravity_boots");
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (activeServer != server) {
            activeServer = server;
            rising.clear();
            floating.clear();
        }
        int tick = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) tickWearer(player, tick);

        Iterator<ItemEntity> items = floating.iterator();
        while (items.hasNext()) {
            ItemEntity item = items.next();
            if (item.isRemoved() || !isBoots(item.getItem())) { items.remove(); continue; }
            if (!item.isNoGravity()) item.setNoGravity(true);
            item.setDeltaMovement(item.getDeltaMovement().add(0, ITEM_GRAVITY, 0));
            item.hasImpulse = true;
        }
    }

    private static void tickWearer(ServerPlayer player, int tick) {
        AttributeInstance gravity = player.getAttribute(Attributes.GRAVITY);
        if (gravity == null) return;
        ItemStack boots = player.getItemBySlot(EquipmentSlot.FEET);
        if (!isBoots(boots) || player.isSpectator()) {
            if (gravity.getModifier(REVERSE_GRAVITY) != null) gravity.removeModifier(REVERSE_GRAVITY);
            rising.remove(player.getUUID());
            return;
        }
        if (gravity.getModifier(REVERSE_GRAVITY) == null) {
            // 0.08 * (1 - 2) = -0.08: same strength as normal gravity, pointing up.
            gravity.addTransientModifier(new AttributeModifier(REVERSE_GRAVITY, -2.0,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (!boots.getEnchantments().isEmpty()) boots.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        if (tick % WEAR_TICKS_PER_DURABILITY == 0) boots.hurtAndBreak(1, player, EquipmentSlot.FEET);

        double[] state = rising.computeIfAbsent(player.getUUID(), id -> new double[]{player.getY(), 0.0});
        double dy = player.getY() - state[0];
        state[0] = player.getY();
        if (dy > 8.0) {
            state[1] = 0.0; // teleported, not flown
        } else if (dy > 0.01) {
            state[1] += dy;
        } else {
            boolean ceiling = !player.level().noCollision(player, player.getBoundingBox().move(0, 0.2, 0));
            if (ceiling && state[1] > 3.0 && !player.getAbilities().flying) {
                player.causeFallDamage((float) state[1], 1.0F, player.damageSources().fall());
            }
            state[1] = 0.0;
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ItemEntity item)) return;
        if (!isBoots(item.getItem())) return;
        item.setNoGravity(true);
        if (!floating.contains(item)) floating.add(item);
    }

    @SubscribeEvent
    public static void onAnvil(AnvilUpdateEvent event) {
        if (isBoots(event.getLeft()) || isBoots(event.getRight())) {
            event.setOutput(ItemStack.EMPTY);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onGrindstone(GrindstoneEvent.OnPlaceItem event) {
        if (isBoots(event.getTopItem()) || isBoots(event.getBottomItem())) event.setCanceled(true);
    }
}
