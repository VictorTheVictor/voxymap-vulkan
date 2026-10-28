package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Шестерёнка LTS в Mod Menu открывает наши настройки. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.compat.VoxyMapModMenu"},
   remap = false
)
public abstract class LtsVoxyMapModMenuMixin {
   @Inject(
      method = {"getModConfigScreenFactory()Lcom/terraformersmc/modmenu/api/ConfigScreenFactory;"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void lts$mute0(CallbackInfoReturnable<com.terraformersmc.modmenu.api.ConfigScreenFactory<?>> cir) {
      cir.setReturnValue(new dev.aell.voxymapaddon.client.compat.VoxyMapModMenu().getModConfigScreenFactory());
   }
}
