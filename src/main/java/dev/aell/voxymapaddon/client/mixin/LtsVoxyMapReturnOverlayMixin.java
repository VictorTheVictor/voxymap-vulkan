package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Кнопка возврата LTS в Xaero не рисуется и не ловит клики. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.integration.VoxyMapReturnOverlay"},
   remap = false
)
public abstract class LtsVoxyMapReturnOverlayMixin {
   @Inject(
      method = {"render(Lnet/minecraft/client/gui/GuiGraphicsExtractor;III)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(net.minecraft.client.gui.GuiGraphicsExtractor g, int width, int mouseX, int mouseY, CallbackInfo ci) {
      ci.cancel();
   }

   @Inject(
      method = {"click(IDD)Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(int width, double x, double y, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
