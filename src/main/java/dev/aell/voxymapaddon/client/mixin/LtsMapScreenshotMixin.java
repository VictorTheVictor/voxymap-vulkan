package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Снимки карты LTS выключены: обычный F2 остаётся ванильным. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.MapScreenshot"},
   remap = false
)
public abstract class LtsMapScreenshotMixin {
   @Inject(
      method = {"begin(ZZ)Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(boolean mapOpen, boolean keepMarkers, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }

   @Inject(
      method = {"afterGuiExtracted(Z)Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(boolean mapOpen, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }

   @Inject(
      method = {"markersOnlyFrame()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute2(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }

   @Inject(
      method = {"captureIfDue(Lnet/minecraft/client/Minecraft;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute3(net.minecraft.client.Minecraft minecraft, CallbackInfo ci) {
      ci.cancel();
   }
}
