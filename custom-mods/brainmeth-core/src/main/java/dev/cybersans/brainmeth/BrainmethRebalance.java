package dev.cybersans.brainmeth;

import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The great rebalance pieces that live in code rather than config:
 * the blimp (happy ghast) flies at half speed, and Vinery wine ages
 * exponentially instead of linearly.
 *
 * Wine maths: with B = yearsPerEffectLevel * daysPerYear game days (144 by
 * default, about 2 real days of uptime), level n is reached after
 * 2B(1.5^n - 1) days, so each level takes 1.5x as long as the one before.
 * Vinery is reached by reflection; the mixins only call into this class.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethRebalance {
    private static final ResourceLocation HAPPY_GHAST = ResourceLocation.withDefaultNamespace("happy_ghast");
    private static final ResourceLocation BLIMP_SLOW =
        ResourceLocation.fromNamespaceAndPath(BrainmethCore.MOD_ID, "blimp_half_speed");
    public static final double WINE_GROWTH = 1.5;
    private static final String WINE_COMPONENT = "net.satisfy.vinery.core.component.WineYearComponent";
    private static final String WINE_YEARS = "net.satisfy.vinery.core.wine.WineYears";
    private static final Map<String, Method> accessors = new ConcurrentHashMap<>();
    private static volatile Method ageDaysMethod;

    private BrainmethRebalance() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) return;
        if (!HAPPY_GHAST.equals(BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()))) return;
        AttributeInstance speed = living.getAttribute(Attributes.FLYING_SPEED);
        if (speed != null && speed.getModifier(BLIMP_SLOW) == null) {
            speed.addPermanentModifier(new AttributeModifier(BLIMP_SLOW, -0.5,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    // ---- Exponential wine aging -------------------------------------------------

    private static Object wineComponent(ItemStack stack) {
        for (TypedDataComponent<?> component : stack.getComponents()) {
            Object value = component.value();
            if (value != null && WINE_COMPONENT.equals(value.getClass().getName())) return value;
        }
        return null;
    }

    private static int intOf(Object component, String name) throws ReflectiveOperationException {
        Method method = accessors.get(name);
        if (method == null) {
            method = component.getClass().getMethod(name);
            accessors.put(name, method);
        }
        return ((Number) method.invoke(component)).intValue();
    }

    private static int ageDays(Object component, ItemStack stack, Level level) throws ReflectiveOperationException {
        Method method = ageDaysMethod;
        if (method == null) {
            Class<?> years = Class.forName(WINE_YEARS, true, component.getClass().getClassLoader());
            method = years.getMethod("getWineAgeDays", ItemStack.class, Level.class);
            ageDaysMethod = method;
        }
        return ((Number) method.invoke(null, stack, level)).intValue();
    }

    /** Game days of age needed to reach effect level n. */
    static long threshold(int n, int baseDays) {
        return (long) Math.ceil(2.0 * baseDays * (Math.pow(WINE_GROWTH, n) - 1.0) - 1e-9);
    }

    static int levelFor(int ageDays, int baseDays, int maxLevel) {
        int level = 0;
        while (level < maxLevel && ageDays >= threshold(level + 1, baseDays)) level++;
        return level;
    }

    private record WineState(int age, int base, int max, int storedSince, int storageRate) {
        int level() { return levelFor(age, base, max); }
    }

    private static WineState state(ItemStack wine, Level level) throws ReflectiveOperationException {
        Object component = wineComponent(wine);
        if (component == null) return null;
        int base = Math.max(1, intOf(component, "yearsPerEffectLevel")) * Math.max(1, intOf(component, "daysPerYear"));
        return new WineState(ageDays(component, wine, level), base, Math.max(0, intOf(component, "maxLevel")),
            intOf(component, "storedSince"), intOf(component, "storageRate"));
    }

    /** Replacement for WineYears.getEffectLevel; -1 means "let Vinery decide". */
    public static int wineEffectLevel(ItemStack wine, Level level) {
        try {
            WineState s = state(wine, level);
            return s == null ? -1 : s.level();
        } catch (Throwable ex) {
            return -1;
        }
    }

    /** Game days until the next level, ignoring cellar speed; -1 if fully aged, 0 if unknown. */
    public static int wineDaysToNextRaw(ItemStack wine, Level level) {
        try {
            WineState s = state(wine, level);
            if (s == null) return 0;
            int current = s.level();
            if (current >= s.max()) return -1;
            return (int) Math.max(1, threshold(current + 1, s.base()) - s.age());
        } catch (Throwable ex) {
            return 0;
        }
    }

    /** Replacement for WineYears.getDaysUntilNextLevel; Integer.MIN_VALUE means "let Vinery decide". */
    public static int wineDaysUntilNextLevel(ItemStack wine, Level level) {
        try {
            WineState s = state(wine, level);
            if (s == null) return Integer.MIN_VALUE;
            int current = s.level();
            if (current >= s.max()) return -1;
            long remaining = threshold(current + 1, s.base()) - s.age();
            int rate = s.storedSince() >= 0 ? Math.max(100, s.storageRate()) : 100;
            return (int) Math.max(1, (remaining * 100 + rate - 1) / rate);
        } catch (Throwable ex) {
            return Integer.MIN_VALUE;
        }
    }
}
