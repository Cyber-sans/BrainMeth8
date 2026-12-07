package dev.cybersans.brainmeth.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Great rebalance: the Raids:Enhanced player blimp flies at half speed.
 * PlayerBlimpEntity.controlBlimp (Raids:Enhanced 1.0.2) adds 0.04 per tick of
 * input to forward/back/up/down motion (0.005 drift while only turning), then
 * keeps 95% of the motion each tick, so top speed is 0.04 * 0.95 / 0.05 =
 * 0.76 blocks/tick (~15 blocks/s). Halving the thrust halves the top speed.
 * Movement is computed by the riding player's client, so this runs on both sides.
 */
@Pseudo
@Mixin(targets = "com.finderfeed.raids_enhanced.content.entities.player_blimp.PlayerBlimpEntity")
public abstract class BrainmethBlimpSpeedMixin {
    private static final float BRAINMETH_BLIMP_SPEED = 0.5F;

    @ModifyConstant(method = "controlBlimp", constant = @Constant(floatValue = 0.04F))
    private float brainmeth$halfThrust(float thrust) {
        return thrust * BRAINMETH_BLIMP_SPEED;
    }

    @ModifyConstant(method = "controlBlimp", constant = @Constant(floatValue = 0.005F))
    private float brainmeth$halfTurningDrift(float drift) {
        return drift * BRAINMETH_BLIMP_SPEED;
    }
}
