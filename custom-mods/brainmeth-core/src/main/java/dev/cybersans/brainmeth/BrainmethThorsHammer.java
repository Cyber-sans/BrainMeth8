package dev.cybersans.brainmeth;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Thor's Hammer (legendary bounty reward, tagged mace "God of Thunder").
 * 40 attack damage comes from the item's attribute modifiers (the mace's
 * fall-smash bonus still adds). Worthy = XP level (including the bar's
 * fill) above the hammer's requirement, which starts at 15 and rises by
 * half a level with every thunder hit. The requirement is stored on the
 * hammer. Unworthy holders cannot walk, jump or sprint (they can look
 * around, drop it or put it away, and physics still apply) and cannot attack
 * with it. A worthy hit on an entity or block causes a one-TNT explosion
 * that breaks blocks and three lightning bolts: one on the wielder, two on
 * other nearby entities, or random nearby blocks if there are none.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethThorsHammer {
    private static final String REQUIREMENT = "thor_requirement";
    private static final double START_REQUIREMENT = 15.0;
    private static final double REQUIREMENT_STEP = 0.5;
    private static final int STRIKE_COOLDOWN_TICKS = 20;
    private static final ResourceLocation FREEZE_WALK =
        ResourceLocation.fromNamespaceAndPath(BrainmethCore.MOD_ID, "thor_unworthy_walk");
    private static final ResourceLocation FREEZE_JUMP =
        ResourceLocation.fromNamespaceAndPath(BrainmethCore.MOD_ID, "thor_unworthy_jump");

    private record Strike(ServerLevel level, ServerPlayer player, Vec3 at) {}

    private static MinecraftServer activeServer;
    private static final List<Strike> strikes = new ArrayList<>();
    private static final Map<UUID, Long> lastStrike = new HashMap<>();
    private static final Set<UUID> carrying = new HashSet<>();

    private BrainmethThorsHammer() {}

    static boolean isHammer(ItemStack stack) {
        return stack.is(Items.MACE) && BrainmethLegendaries.kind(stack).equals("thors_hammer");
    }

    static double requirement(ItemStack hammer) {
        CustomData data = hammer.get(DataComponents.CUSTOM_DATA);
        if (data == null) return START_REQUIREMENT;
        CompoundTag tag = data.copyTag();
        return tag.contains(REQUIREMENT) ? tag.getDouble(REQUIREMENT) : START_REQUIREMENT;
    }

    static boolean worthy(ServerPlayer player, ItemStack hammer) {
        return player.experienceLevel + player.experienceProgress > requirement(hammer);
    }

    private static boolean exempt(ServerPlayer player) {
        return player.isCreative() || player.isSpectator();
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack hammer = player.getMainHandItem();
        if (!isHammer(hammer)) return;
        if (!worthy(player, hammer) && !exempt(player)) {
            event.setCanceled(true);
            return;
        }
        if (player.getAttackStrengthScale(0.5F) < 0.9F) return;
        strike(player, hammer, event.getTarget().position());
    }

    @SubscribeEvent
    public static void onHitBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
            || !(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack hammer = player.getMainHandItem();
        if (!isHammer(hammer) || (!worthy(player, hammer) && !exempt(player))) return;
        strike(player, hammer, Vec3.atCenterOf(event.getPos()));
    }

    private static void strike(ServerPlayer player, ItemStack hammer, Vec3 at) {
        long now = player.serverLevel().getGameTime();
        Long last = lastStrike.get(player.getUUID());
        if (last != null && now - last < STRIKE_COOLDOWN_TICKS) return;
        lastStrike.put(player.getUUID(), now);
        double next = requirement(hammer) + REQUIREMENT_STEP;
        CustomData.update(DataComponents.CUSTOM_DATA, hammer, tag -> tag.putDouble(REQUIREMENT, next));
        // Resolve next tick so the hit itself lands before the blast.
        strikes.add(new Strike(player.serverLevel(), player, at));
    }

    private static void resolve(Strike strike) {
        ServerLevel level = strike.level();
        Vec3 at = strike.at();
        level.explode(strike.player(), at.x, at.y, at.z, 4.0F, Level.ExplosionInteraction.TNT);
        bolt(level, strike.player().position(), strike.player());
        List<LivingEntity> nearby = new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class,
            new AABB(at, at).inflate(16), entity -> entity != strike.player() && entity.isAlive()));
        Collections.shuffle(nearby);
        int placed = 0;
        for (LivingEntity target : nearby) {
            if (placed == 2) break;
            bolt(level, target.position(), strike.player());
            placed++;
        }
        var random = level.getRandom();
        for (; placed < 2; placed++) {
            int x = (int) Math.floor(at.x) + random.nextInt(17) - 8;
            int z = (int) Math.floor(at.z) + random.nextInt(17) - 8;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            bolt(level, new Vec3(x + 0.5, y, z + 0.5), strike.player());
        }
    }

    private static void bolt(ServerLevel level, Vec3 pos, ServerPlayer cause) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt == null) return;
        bolt.moveTo(pos.x, pos.y, pos.z);
        bolt.setCause(cause);
        level.addFreshEntity(bolt);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (activeServer != server) {
            activeServer = server;
            strikes.clear();
            lastStrike.clear();
            carrying.clear();
        }
        if (!strikes.isEmpty()) {
            List<Strike> due = new ArrayList<>(strikes);
            strikes.clear();
            for (Strike strike : due) {
                if (strike.player().isRemoved()) continue;
                resolve(strike);
            }
        }
        boolean check = server.getTickCount() % 10 == 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ItemStack held = isHammer(player.getMainHandItem()) ? player.getMainHandItem()
                : isHammer(player.getOffhandItem()) ? player.getOffhandItem() : ItemStack.EMPTY;
            setFrozen(player, !held.isEmpty() && !exempt(player) && !worthy(player, held));
            if (check) announcePickup(player);
        }
    }

    private static void setFrozen(ServerPlayer player, boolean frozen) {
        freeze(player.getAttribute(Attributes.MOVEMENT_SPEED), FREEZE_WALK, frozen);
        freeze(player.getAttribute(Attributes.JUMP_STRENGTH), FREEZE_JUMP, frozen);
        if (frozen && player.isSprinting()) player.setSprinting(false);
    }

    private static void freeze(AttributeInstance attribute, ResourceLocation id, boolean frozen) {
        if (attribute == null) return;
        boolean has = attribute.getModifier(id) != null;
        if (frozen && !has) {
            attribute.addTransientModifier(new AttributeModifier(id, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        } else if (!frozen && has) {
            attribute.removeModifier(id);
        }
    }

    /** Private message whenever the hammer arrives in a player's inventory. The rule itself is never shown. */
    private static void announcePickup(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        ItemStack found = ItemStack.EMPTY;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (isHammer(stack)) { found = stack; break; }
        }
        UUID id = player.getUUID();
        if (found.isEmpty()) {
            carrying.remove(id);
            return;
        }
        if (!carrying.add(id)) return;
        player.sendSystemMessage(Component.literal("Only an experienced warrior can wield this.")
            .withStyle(ChatFormatting.YELLOW, ChatFormatting.ITALIC));
        player.sendSystemMessage(worthy(player, found)
            ? Component.literal("You are worthy.").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            : Component.literal("You are not worthy.").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
    }
}
