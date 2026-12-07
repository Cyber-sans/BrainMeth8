package dev.cybersans.brainmeth;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Great rebalance legendary bounty rewards that need no placed block:
 * Gamer Girl Bathwater, Splash Potion of STD, Splash Potion of a Really
 * Stiff Neck, A Rocket, Tome of Repetition, Just Fucking Get Fucked Like and
 * Captain America's Shield (no Mending). All are tagged vanilla items.
 * The boots, hammer, magneto and sun have their own classes.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethLegendaries {
    private static final String MARKER = "brainmeth_reward";
    /** NeoForge copies this sub-tag of a player's persistent data across death. */
    private static final String PERSISTED = "PlayerPersisted";

    private static final String STD_UNTIL = "brainmeth_std_until";
    private static final String STD_IMMUNE = "brainmeth_std_immune_until";
    private static final long STD_SECONDS = 15 * 60;
    private static final long STD_IMMUNITY_SECONDS = 10 * 60;

    private static final String NECK_UNTIL = "brainmeth_stiff_neck_until_ms";
    private static final int NECK_MILLIS = 90_000;

    private static final String STUTTER_UNTIL = "brainmeth_stutter_until";
    private static final long STUTTER_SECONDS = 30L * 24 * 60 * 60;

    private static final int BATH_TICKS = 9 * 20;
    private static final int BATH_LEVITATION_TICKS = 50;
    /** ClientboundSetEntityMotionPacket clamps velocity to 3.9 blocks per tick. */
    private static final double ROCKET_SPEED = 3.9;
    /** Thrust for 2 seconds (~156 blocks), then coast (~60 more): about 215 blocks up. */
    private static final int ROCKET_BOOST_TICKS = 40;
    private static final int APPLE_LAUNCHES = 30;
    private static final int APPLE_INTERVAL_TICKS = 40;
    private static final double APPLE_SPEED = 2.5;

    private static final List<Holder<MobEffect>> BATH_EFFECTS = List.of(
        MobEffects.MOVEMENT_SLOWDOWN, MobEffects.DIG_SLOWDOWN, MobEffects.WEAKNESS, MobEffects.HUNGER,
        MobEffects.CONFUSION, MobEffects.BLINDNESS, MobEffects.DARKNESS, MobEffects.POISON,
        MobEffects.WITHER, MobEffects.GLOWING, MobEffects.INFESTED, MobEffects.OOZING,
        MobEffects.WEAVING, MobEffects.UNLUCK);

    private static MinecraftServer activeServer;
    private static final List<LivingEntity> infected = new ArrayList<>();
    /** Player -> {launches left, ticks until next launch}. */
    private static final Map<UUID, int[]> appleLaunches = new HashMap<>();
    private static final Map<UUID, Integer> rocketBoosts = new HashMap<>();
    private static final Map<UUID, Long> openedRepetition = new HashMap<>();

    private BrainmethLegendaries() {}

    public record StiffNeck(int millis) implements CustomPacketPayload {
        public static final Type<StiffNeck> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(BrainmethCore.MOD_ID, "stiff_neck"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StiffNeck> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, StiffNeck::millis, StiffNeck::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void registerPayload(PayloadRegistrar registrar) {
        registrar.playToClient(StiffNeck.TYPE, StiffNeck.CODEC, BrainmethLegendaries::receiveNeck);
    }

    private static void receiveNeck(StiffNeck message, IPayloadContext context) {
        if (context.player().level().isClientSide()) BrainmethLegendariesClient.lockNeck(message.millis());
    }

    static String kind(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getString(MARKER);
    }

    private static long now() { return Instant.now().getEpochSecond(); }

    private static CompoundTag persisted(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        if (!root.contains(PERSISTED, 10)) root.put(PERSISTED, new CompoundTag());
        return root.getCompound(PERSISTED);
    }

    // ---- Splash potions ---------------------------------------------------------

    @SubscribeEvent
    public static void onSplash(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof ThrownPotion potion)
            || !(potion.level() instanceof ServerLevel level)) return;
        String kind = kind(potion.getItem());
        if (!kind.equals("gamer_girl_bathwater") && !kind.equals("splash_std")
            && !kind.equals("splash_stiff_neck")) return;
        event.setCanceled(true);
        Vec3 impact = event.getRayTraceResult().getLocation();
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, new AABB(impact, impact).inflate(4),
                 entity -> entity.isAlive() && entity.distanceToSqr(impact) <= 16.0)) {
            switch (kind) {
                case "gamer_girl_bathwater" -> bathe(target);
                case "splash_std" -> infect(target);
                default -> { if (target instanceof ServerPlayer player) stiffen(player); }
            }
        }
        int colour = switch (kind) {
            case "gamer_girl_bathwater" -> 0xFFB6E1;
            case "splash_std" -> 0x5DA130;
            default -> 0xBBBBBB;
        };
        level.levelEvent(2002, BlockPos.containing(impact), colour);
        potion.discard();
    }

    private static void bathe(LivingEntity target) {
        for (Holder<MobEffect> effect : BATH_EFFECTS) target.addEffect(new MobEffectInstance(effect, BATH_TICKS, 0));
        target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, BATH_LEVITATION_TICKS, 0));
    }

    /** Sneak + use drinks the Bathwater instead of throwing it. */
    private static boolean drinkBathwater(ServerPlayer player, ItemStack held) {
        if (!player.isShiftKeyDown()) return false;
        bathe(player);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK, SoundSource.PLAYERS, 1.0F, 1.0F);
        if (!player.getAbilities().instabuild) held.shrink(1);
        return true;
    }

    // ---- STD --------------------------------------------------------------------

    private static void infect(LivingEntity target) {
        CompoundTag data = target.getPersistentData();
        long now = now();
        if (data.getLong(STD_UNTIL) > now || data.getLong(STD_IMMUNE) > now) return;
        data.putLong(STD_UNTIL, now + STD_SECONDS);
        data.putLong(STD_IMMUNE, now + STD_SECONDS + STD_IMMUNITY_SECONDS);
        if (!infected.contains(target)) infected.add(target);
        if (target instanceof ServerPlayer player) {
            player.sendSystemMessage(Component.literal("You feel a sudden, terrible itch.")
                .withStyle(ChatFormatting.DARK_GREEN));
        }
    }

    private static boolean isInfected(LivingEntity entity) {
        return entity.getPersistentData().getLong(STD_UNTIL) > now();
    }

    /** Any hit from an infected player or mob passes it on. */
    @SubscribeEvent
    public static void onHit(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()
            || !(event.getSource().getEntity() instanceof LivingEntity attacker)
            || attacker == victim) return;
        if (isInfected(attacker)) infect(victim);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) return;
        if (isInfected(living) && !infected.contains(living)) infected.add(living);
    }

    // ---- Stiff neck -------------------------------------------------------------

    private static void stiffen(ServerPlayer player) {
        persisted(player).putLong(NECK_UNTIL, System.currentTimeMillis() + NECK_MILLIS);
        PacketDistributor.sendToPlayer(player, new StiffNeck(NECK_MILLIS));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        long left = persisted(player).getLong(NECK_UNTIL) - System.currentTimeMillis();
        if (left > 0) PacketDistributor.sendToPlayer(player, new StiffNeck((int) Math.min(NECK_MILLIS, left)));
    }

    // ---- Use handlers: Rocket, Bathwater, Tome of Repetition ----------------------

    @SubscribeEvent
    public static void onUseItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !(event.getLevel() instanceof ServerLevel level)) return;
        ItemStack held = event.getItemStack();
        String kind = kind(held);
        if (kind.equals("legendary_rocket") && held.is(Items.FIREWORK_ROCKET)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            launchRocket(player, level, held);
        } else if (kind.equals("gamer_girl_bathwater") && held.is(Items.SPLASH_POTION)) {
            if (drinkBathwater(player, held)) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
        } else if (kind.equals("tome_of_repetition") && held.is(Items.WRITTEN_BOOK)) {
            // Do not cancel: the client must open the book. Closing it is reported by BrainmethTomesClient.
            openedRepetition.put(player.getUUID(), level.getGameTime());
        }
    }

    /** Fireworks used on a block would otherwise spawn a normal rocket there. */
    @SubscribeEvent
    public static void onUseOnBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !(event.getLevel() instanceof ServerLevel level)) return;
        ItemStack held = event.getItemStack();
        if (!held.is(Items.FIREWORK_ROCKET) || !kind(held).equals("legendary_rocket")) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        launchRocket(player, level, held);
    }

    private static void launchRocket(ServerPlayer player, ServerLevel level, ItemStack held) {
        FireworkRocketEntity rocket = new FireworkRocketEntity(level, held.copyWithCount(1), player);
        level.addFreshEntity(rocket);
        rocketBoosts.put(player.getUUID(), ROCKET_BOOST_TICKS);
        thrust(player);
        level.playSound(null, player.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 3.0F, 1.0F);
        if (!player.getAbilities().instabuild) held.shrink(1);
    }

    private static void thrust(ServerPlayer player) {
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, ROCKET_SPEED, motion.z);
        player.hurtMarked = true;
        player.resetFallDistance();
    }

    /** Called by BrainmethTomes when any player closes a book screen. No warning is given. */
    static void onBookClosed(ServerPlayer player) {
        Long opened = openedRepetition.remove(player.getUUID());
        if (opened == null || player.serverLevel().getGameTime() - opened > 20L * 60 * 15) return;
        if (!kind(player.getMainHandItem()).equals("tome_of_repetition")
            && !kind(player.getOffhandItem()).equals("tome_of_repetition")) return;
        persisted(player).putLong(STUTTER_UNTIL, now() + STUTTER_SECONDS);
    }

    /** "hey guys" becomes "hey hey hey guys": the first word repeated 2-3 extra times. */
    @SubscribeEvent
    public static void onChat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        if (persisted(player).getLong(STUTTER_UNTIL) <= now()) return;
        String text = event.getRawText().strip();
        if (text.isEmpty()) return;
        int space = text.indexOf(' ');
        String first = space < 0 ? text : text.substring(0, space);
        int extra = 2 + player.getRandom().nextInt(2);
        StringBuilder stutter = new StringBuilder();
        for (int i = 0; i < extra; i++) stutter.append(first).append(' ');
        stutter.append(text);
        event.setMessage(Component.literal(stutter.toString()));
    }

    // ---- Just Fucking Get Fucked Like ---------------------------------------------

    @SubscribeEvent
    public static void onEat(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !event.getItem().is(Items.APPLE)
            || !kind(event.getItem()).equals("get_fucked_apple")) return;
        appleLaunches.put(player.getUUID(), new int[]{APPLE_LAUNCHES, 0});
    }

    private static void launchRandomly(ServerPlayer player) {
        var random = player.getRandom();
        Vec3 direction = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
        if (direction.lengthSqr() < 1.0E-4) direction = new Vec3(0, 1, 0);
        player.setDeltaMovement(direction.normalize().scale(APPLE_SPEED));
        player.hurtMarked = true;
    }

    // ---- Captain America's Shield --------------------------------------------------

    @SubscribeEvent
    public static void onAnvil(AnvilUpdateEvent event) {
        if (!kind(event.getLeft()).equals("captain_americas_shield")) return;
        boolean mending = EnchantmentHelper.getEnchantmentsForCrafting(event.getRight()).keySet().stream()
            .anyMatch(enchantment -> enchantment.is(Enchantments.MENDING));
        if (mending) {
            event.setOutput(ItemStack.EMPTY);
            event.setCanceled(true);
        }
    }

    // ---- Tick ----------------------------------------------------------------------

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (activeServer != server) {
            activeServer = server;
            infected.clear();
            appleLaunches.clear();
            rocketBoosts.clear();
            openedRepetition.clear();
        }
        long now = now();
        boolean second = server.getTickCount() % 20 == 0;
        Iterator<LivingEntity> sick = infected.iterator();
        while (sick.hasNext()) {
            LivingEntity entity = sick.next();
            if (entity.isRemoved() || !entity.isAlive()) { sick.remove(); continue; }
            if (entity.getPersistentData().getLong(STD_UNTIL) <= now) {
                sick.remove();
                if (entity instanceof ServerPlayer player) {
                    player.sendSystemMessage(Component.literal("The itching finally stops.")
                        .withStyle(ChatFormatting.GREEN));
                }
                continue;
            }
            if (!second) continue;
            entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 0, true, false, true));
            if (entity.getRandom().nextInt(45) == 0) {
                entity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 160, 0));
            }
            if (entity.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.ITEM_SLIME, entity.getX(), entity.getY() + entity.getBbHeight() * 0.6,
                    entity.getZ(), 4, 0.3, 0.4, 0.3, 0.0);
            }
        }

        Iterator<Map.Entry<UUID, Integer>> boosts = rocketBoosts.entrySet().iterator();
        while (boosts.hasNext()) {
            Map.Entry<UUID, Integer> entry = boosts.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || !player.isAlive() || entry.getValue() <= 0) { boosts.remove(); continue; }
            thrust(player);
            entry.setValue(entry.getValue() - 1);
        }

        Iterator<Map.Entry<UUID, int[]>> launches = appleLaunches.entrySet().iterator();
        while (launches.hasNext()) {
            Map.Entry<UUID, int[]> entry = launches.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            int[] state = entry.getValue();
            if (player == null || !player.isAlive()) { launches.remove(); continue; }
            if (--state[1] > 0) continue;
            launchRandomly(player);
            state[1] = APPLE_INTERVAL_TICKS;
            if (--state[0] <= 0) launches.remove();
        }
    }
}
