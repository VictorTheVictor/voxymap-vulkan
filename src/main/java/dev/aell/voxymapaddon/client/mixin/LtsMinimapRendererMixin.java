package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Миникарта LTS не рисуется и не копит изменения. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.MinimapRenderer"},
   remap = false
)
public abstract class LtsMinimapRendererMixin {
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

   @Inject(
      method = {"blockChanged(II)V", "markDirty(II)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(int x, int z, CallbackInfo ci) {
      ci.cancel();
   }
}
