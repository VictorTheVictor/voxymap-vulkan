package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Подписи меток LTS на экране не рисуются. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.WaypointLabels"},
   remap = false
)
public abstract class LtsWaypointLabelsMixin {
   @Inject(
      method = {"extract(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/Minecraft;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(net.minecraft.client.gui.GuiGraphicsExtractor g, net.minecraft.client.Minecraft minecraft, CallbackInfo ci) {
      ci.cancel();
   }
}
