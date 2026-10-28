package dev.aell.voxymapaddon.client.ui.style;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Ванильные звуки интерфейса (щелчок кнопки). Играет только ванильный дизайн, через UiStyle.click(). */
public final class UiSound {
   private UiSound() {
   }

   /** Щелчок кнопки, как у ванильного AbstractButton.playDownSound. */
   public static void click() {
      Minecraft mc = Minecraft.getInstance();
      if (mc != null) {
         mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
      }
   }
}
