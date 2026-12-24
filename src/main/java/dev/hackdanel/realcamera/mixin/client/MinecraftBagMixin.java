package dev.hackdanel.realcamera.mixin.client;

import dev.hackdanel.realcamera.item.CameraBagItem;
import dev.hackdanel.realcamera.network.Payloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sneak + right-click opens the camera bag worn in the chest slot, but only when the click did nothing else
 * (air, a non-interactive block or a hand item without a right-click action). {@code startUseItem} only reaches
 * its final return after neither hand consumed the click, so injecting at TAIL is exactly that case.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftBagMixin {
    @Inject(method = "startUseItem", at = @At("TAIL"))
    private void realcamera$openWornBagIfIdle(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null || mc.gameMode.isDestroying()) return;
        if (player.isHandsBusy() || player.isUsingItem() || player.isSpectator()) return;
        if (!player.isShiftKeyDown() || !CameraBagItem.isWorn(player)) return;
        PacketDistributor.sendToServer(new Payloads.OpenBag());
    }
}
