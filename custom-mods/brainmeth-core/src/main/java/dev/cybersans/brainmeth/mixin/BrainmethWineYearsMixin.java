package dev.cybersans.brainmeth.mixin;

import dev.cybersans.brainmeth.BrainmethRebalance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Great rebalance: Vinery wine ages exponentially (each level takes 1.5x as
 * long as the last). Runs on both sides so drinking, the wine-rack overlay and
 * /wine info all agree. Targets Let's Do Vinery 1.5.6 by name.
 */
@Pseudo
@Mixin(targets = "net.satisfy.vinery.core.wine.WineYears")
public abstract class BrainmethWineYearsMixin {
    @Inject(method = "getEffectLevel", at = @At("HEAD"), cancellable = true)
    private static void brainmeth$exponentialLevel(ItemStack wine, Level level, CallbackInfoReturnable<Integer> cir) {
        int value = BrainmethRebalance.wineEffectLevel(wine, level);
        if (value >= 0) cir.setReturnValue(value);
    }

    @Inject(method = "getDaysUntilNextLevel", at = @At("HEAD"), cancellable = true)
    private static void brainmeth$exponentialNextLevel(ItemStack wine, Level level, CallbackInfoReturnable<Integer> cir) {
        int value = BrainmethRebalance.wineDaysUntilNextLevel(wine, level);
        if (value != Integer.MIN_VALUE) cir.setReturnValue(value);
    }
}
