package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Старт LTS: без кнопок, тиков, команд и HUD. Мы его заменяем. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.VoxyMapClient"},
   remap = false
)
public abstract class LtsVoxyMapClientMixin {
   @Inject(
      method = {"onInitializeClient()V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void lts$mute0(CallbackInfo ci) {
      dev.aell.voxymapaddon.client.compat.LtsPresence.logOnce();
      ci.cancel();
   }
}
