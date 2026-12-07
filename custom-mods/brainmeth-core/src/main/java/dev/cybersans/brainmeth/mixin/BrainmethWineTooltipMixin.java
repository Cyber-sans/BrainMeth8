package dev.cybersans.brainmeth.mixin;

import dev.cybersans.brainmeth.BrainmethRebalance;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Client only: Vinery's wine tooltip works out "next upgrade in N days" linearly inline; replace that line. */
@Pseudo
@Mixin(targets = "net.satisfy.vinery.core.item.DrinkBlockItem")
public abstract class BrainmethWineTooltipMixin {
    @Inject(method = "appendHoverText", at = @At("TAIL"), require = 0)
    private void brainmeth$exponentialTooltip(ItemStack stack, Item.TooltipContext context,
                                              List<Component> tooltip, TooltipFlag flag, CallbackInfo ci) {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        int days = BrainmethRebalance.wineDaysToNextRaw(stack, level);
        if (days <= 0) return;
        for (int i = 0; i < tooltip.size(); i++) {
            Component line = tooltip.get(i);
            if (line.getContents() instanceof TranslatableContents translatable
                && "tooltip.vinery.next_upgrade".equals(translatable.getKey())) {
                try {
                    tooltip.set(i, Component.translatable("tooltip.vinery.next_upgrade", days).withStyle(line.getStyle()));
                } catch (UnsupportedOperationException ignored) {
                    return;
                }
            }
        }
    }
}
