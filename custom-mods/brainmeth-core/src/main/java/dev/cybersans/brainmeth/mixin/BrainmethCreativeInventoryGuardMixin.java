package dev.cybersans.brainmeth.mixin;

import dev.cybersans.brainmeth.BrainmethConsumables;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.server.level.ServerPlayer;

/**
 * Creative inventory packets can manufacture arbitrary items without opening
 * the vanilla GUI. Refuse those packets during the potion's single second;
 * the potion also turns off instabuild, so placing blocks uses them up.
 *
 * Middle-clicking a slot (ClickType.CLONE) is handled entirely on the server:
 * in Creative it copies the clicked stack onto the cursor at full stack size.
 * That copied the Creative Potion itself, so refuse it during the potion too.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class BrainmethCreativeInventoryGuardMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void brainmeth$blockCreativeMenuItems(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (BrainmethConsumables.isPotionCreative(player)) ci.cancel();
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void brainmeth$blockCreativeClone(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (packet.getClickType() == ClickType.CLONE && BrainmethConsumables.isPotionCreative(player)) {
            org.slf4j.LoggerFactory.getLogger("brainmeth_core")
                .warn("Blocked Creative Potion clone click by {}", player.getGameProfile().getName());
            ci.cancel();
        }
    }
}
