package dev.cybersans.brainmeth;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Client only: Splash Potion of a Really Stiff Neck freezes where the player is looking. */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID, value = Dist.CLIENT)
public final class BrainmethLegendariesClient {
    private static boolean locked;
    private static long lockedUntil;
    private static float yaw;
    private static float pitch;

    private BrainmethLegendariesClient() {}

    public static void lockNeck(int millis) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        if (!locked) {
            yaw = player.getYRot();
            pitch = player.getXRot();
        }
        locked = true;
        lockedUntil = System.currentTimeMillis() + millis;
    }

    private static LocalPlayer lockedPlayer() {
        if (locked && System.currentTimeMillis() > lockedUntil) locked = false;
        return locked ? Minecraft.getInstance().player : null;
    }

    private static void hold(LocalPlayer player) {
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
        player.setYHeadRot(yaw);
    }

    /** Runs every frame after mouse look, so the view never moves. */
    @SubscribeEvent
    public static void camera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer player = lockedPlayer();
        if (player == null) return;
        hold(player);
        if (Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            event.setYaw(yaw);
            event.setPitch(pitch);
        }
    }

    /** Keeps movement and attacks pointing the locked way too. */
    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre event) {
        LocalPlayer player = lockedPlayer();
        if (player != null) hold(player);
    }

    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        locked = false;
    }
}
