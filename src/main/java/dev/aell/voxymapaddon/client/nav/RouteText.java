package dev.aell.voxymapaddon.client.nav;

import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Тексты для расстояний, времени и способа передвижения. */
public final class RouteText {
   private RouteText() {
   }

   public static Component distance(double blocks) {
      return blocks >= 1000.0
         ? Component.translatable("hud.voxymapaddon.route.unit.kilometers", String.format(Locale.ROOT, "%.1f", blocks / 1000.0))
         : Component.translatable("hud.voxymapaddon.route.unit.meters", Long.toString(roundedMeters(blocks)));
   }

   /** До 100 блоков считаем точно, дальше округляем до десятков. */
   static long roundedMeters(double blocks) {
      return blocks < 100.0 ? Math.max(0L, Math.round(blocks)) : Math.round(blocks / 10.0) * 10L;
   }

   public static Component duration(double seconds) {
      long minutes = Math.round(seconds / 60.0);
      return minutes < 1L
         ? Component.translatable("hud.voxymapaddon.route.unit.under_minute")
         : Component.translatable("hud.voxymapaddon.route.unit.minutes", Long.toString(minutes));
   }

   /** Time left for the route panel: seconds under a minute, minutes under an hour, then hours and minutes. */
   public static Component eta(double seconds) {
      long s = Math.max(0L, Math.round(seconds));
      if (s < 60L) {
         return Component.translatable("hud.voxymapaddon.route.unit.seconds", Long.toString(s));
      }
      long minutes = Math.round(s / 60.0);
      if (minutes < 60L) {
         return Component.translatable("hud.voxymapaddon.route.unit.minutes", Long.toString(minutes));
      }
      return Component.translatable("hud.voxymapaddon.route.unit.hours", Long.toString(minutes / 60L), Long.toString(minutes % 60L));
   }

   public static Component mode(TravelMode mode) {
      return Component.translatable("hud.voxymapaddon.route.mode." + mode.key());
   }
}
