package dev.aell.voxymapaddon.client.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;


public final class VoxyMapModMenu implements ModMenuApi {
   public ConfigScreenFactory<?> getModConfigScreenFactory() {
      return dev.aell.voxymapaddon.client.ui.VmSettingsScreen::new;
   }
}
