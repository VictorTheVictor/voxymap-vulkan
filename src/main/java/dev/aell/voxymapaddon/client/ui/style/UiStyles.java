package dev.aell.voxymapaddon.client.ui.style;

import dev.aell.voxymapaddon.client.map.VoxyMapSettings;

/** Выбор действующего оформления по настройке «Дизайн интерфейса». */
public final class UiStyles {
   public static final UiStyle AELL = new AellStyle();
   public static final UiStyle VANILLA = new VanillaStyle();

   private UiStyles() {
   }

   public static UiStyle current() {
      return VoxyMapSettings.uiDesign() == VoxyMapSettings.UiDesign.VANILLA ? VANILLA : AELL;
   }
}
