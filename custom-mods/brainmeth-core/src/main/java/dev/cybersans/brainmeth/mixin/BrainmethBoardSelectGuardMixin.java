package dev.cybersans.brainmeth.mixin;

import com.mojang.logging.LogUtils;
import dev.cybersans.brainmeth.BrainmethBountyTakeLimit;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Close the Bountiful decree duplication hole.
 *
 * The server handles Bountiful's SelectBounty packet by calling
 * BoardInventory.select(index) with whatever index the client sent. select()
 * puts the very same ItemStack object from that slot into the hidden active
 * slot (-1), and taking from slot -1 is never checked. With an index in the
 * decree range (21-23) a modified client walks away with a decree that is still
 * on the board. Refuse every index outside the 21 bounty slots, including -1.
 */
@Pseudo
@Mixin(targets = "io.ejekta.bountiful.content.board.BoardInventory")
public abstract class BrainmethBoardSelectGuardMixin {
    @Unique private static final Logger brainmeth$LOGGER = LogUtils.getLogger();

    @Inject(method = "select(I)V", at = @At("HEAD"), cancellable = true)
    private void brainmeth$onlyBountySlots(int index, CallbackInfo ci) {
        if (!BrainmethBountyTakeLimit.mayBeSelected(index)) {
            brainmeth$LOGGER.warn("Refused Bountiful board selection of non-bounty slot {}", index);
            ci.cancel();
        }
    }
}
