package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.bobby.VoxyImports;
import java.lang.reflect.Field;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Импорт кэша Bobby порциями: Voxy после каждой порции писал в чат «Voxy world import finished…», а фоновые порции
 * (другие измерения, пока игрок играет) ещё и показывали полоску прогресса. Свои импорты ({@link VoxyImports}) — молча;
 * фоновые — и без полоски. Чужие (запущенные игроком в Voxy) — как обычно.
 */
@Mixin(targets = "me.cortex.voxy.client.ClientImportManager$ClientImportTask", remap = false)
public abstract class VoxyImportTaskMixin {
   @Unique
   private static Field voxymapaddon$importer;

   @Unique
   private Object voxymapaddon$importer() {
      try {
         if (voxymapaddon$importer == null) {
            Field f = Class.forName("me.cortex.voxy.commonImpl.ImportManager$ImportTask").getDeclaredField("importer");
            f.setAccessible(true);
            voxymapaddon$importer = f;
         }

         return voxymapaddon$importer.get(this);
      } catch (ReflectiveOperationException | RuntimeException e) {
         return null;
      }
   }

   @Redirect(
      method = "lambda$onCompleted$0(I)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;addClientSystemMessage(Lnet/minecraft/network/chat/Component;)V"),
      require = 0
   )
   private void voxymapaddon$quietFinish(ChatComponent chat, Component message) {
      if (!VoxyImports.ours(this.voxymapaddon$importer())) {
         chat.addClientSystemMessage(message);
      }
   }

   @Inject(method = "lambda$new$0()V", at = @At("HEAD"), cancellable = true, require = 0)
   private void voxymapaddon$noBarInBackground(CallbackInfo ci) {
      if (VoxyImports.background(this.voxymapaddon$importer())) {
         ci.cancel();
      }
   }

   @Inject(method = "lambda$onUpdate$0(II)V", at = @At("HEAD"), cancellable = true, require = 0)
   private void voxymapaddon$noProgressInBackground(int done, int total, CallbackInfo ci) {
      if (VoxyImports.background(this.voxymapaddon$importer())) {
         ci.cancel();
      }
   }
}
