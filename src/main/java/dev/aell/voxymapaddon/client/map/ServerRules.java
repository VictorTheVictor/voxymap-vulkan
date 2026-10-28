package dev.aell.voxymapaddon.client.map;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

/**
 * Правила честной игры от сервера. Сервер прячет в MOTD или в системном сообщении метки из цветовых кодов
 * (как у Xaero и свои метки VoxyMap): «без радара», «без карты пещер», «без миникарты».
 */
public final class ServerRules {
   // метки Xaero
   private static final String XAERO_RESET = spell("resetxaero");
   private static final String XAERO_NO_MINIMAP = spell("nominimap");
   private static final String XAERO_FAIR_PLAY = spell("fairxaero");
   private static final String XAERO_MINIMAP_NETHER_FAIR = spell("xaerommnetherisfair");
   private static final String XAERO_WORLD_MAP_NETHER_FAIR = spell("xaerowmnetherisfair");
   // свои метки VoxyMap
   private static final String VOXYMAP_RESET = spell("voxymapreset");
   private static final String VOXYMAP_NO_RADAR = spell("voxymapnoradar");
   private static final String VOXYMAP_NO_CAVES = spell("voxymapnocaves");
   private static final String VOXYMAP_NO_MINIMAP = spell("voxymapnominimap");
   private static final char SECTION = '§';
   private static volatile Rules rules = Rules.NONE;
   private static ClientPacketListener lastConnection;
   private static final List<Runnable> CONNECTION_LISTENERS = new ArrayList<>();

   private ServerRules() {
   }

   /** «abc» → «§a§b§c». */
   private static String spell(String word) {
      StringBuilder out = new StringBuilder();
      for (char c : word.toCharArray()) {
         out.append(SECTION).append(c);
      }

      return out.toString();
   }

   public static Rules current() {
      return rules;
   }

   public static boolean radarAllowed() {
      return rules.radarAllowed();
   }

   /** Карта пещер в обычном мире. */
   public static boolean cavesAllowed() {
      return rules.caveMapsAllowed(false);
   }

   public static boolean cavesAllowed(boolean nether) {
      return rules.caveMapsAllowed(nether);
   }

   public static boolean minimapAllowed() {
      return rules.minimapAllowed();
   }

   /** Что сервер запретил — для подписи в окне карты. */
   public static List<Restriction> restrictions() {
      Rules snapshot = rules;
      List<Restriction> result = new ArrayList<>();
      if (!snapshot.radarAllowed()) {
         result.add(Restriction.RADAR);
      }

      if (!snapshot.caveMapsAllowed(false)) {
         result.add(Restriction.CAVES);
      }

      if (!snapshot.caveMapsAllowed(true)) {
         result.add(Restriction.NETHER);
      }

      if (!snapshot.minimapAllowed()) {
         result.add(Restriction.MINIMAP);
      }

      return result;
   }

   /** Вызывается при смене соединения (вход на сервер, выход). */
   public static void onConnectionChange(Runnable listener) {
      CONNECTION_LISTENERS.add(listener);
   }

   /** Системное сообщение чата: ищем в нём метки правил. */
   public static void onSystemMessage(Component message) {
      if (message != null) {
         syncConnection(Minecraft.getInstance());
         rules = apply(rules, message.getString());
      }
   }

   public static void tick(Minecraft minecraft) {
      syncConnection(minecraft);
   }

   private static void syncConnection(Minecraft minecraft) {
      ClientPacketListener connection = minecraft.getConnection();
      if (connection != lastConnection) {
         lastConnection = connection;
         rules = Rules.NONE;
         if (connection != null) {
            ServerData server = minecraft.getCurrentServer();
            if (server != null && server.motd != null) {
               rules = apply(rules, server.motd.getString());
            }
         }

         for (Runnable listener : CONNECTION_LISTENERS) {
            listener.run();
         }
      }
   }

   static Rules apply(Rules current, String text) {
      if (text == null || text.indexOf(SECTION) < 0) {
         return current;
      }

      Rules result = current;
      if (text.contains(XAERO_RESET) || text.contains(VOXYMAP_RESET)) {
         result = Rules.NONE;
      }

      boolean fairPlay = result.fairPlay() || text.contains(XAERO_FAIR_PLAY);
      boolean netherFair = result.netherFair() || text.contains(XAERO_MINIMAP_NETHER_FAIR) || text.contains(XAERO_WORLD_MAP_NETHER_FAIR);
      boolean noMinimap = result.noMinimap() || text.contains(XAERO_NO_MINIMAP) || text.contains(VOXYMAP_NO_MINIMAP);
      boolean noRadar = result.noRadar() || text.contains(VOXYMAP_NO_RADAR);
      boolean noCaves = result.noCaves() || text.contains(VOXYMAP_NO_CAVES);
      return new Rules(fairPlay, netherFair, noMinimap, noRadar, noCaves);
   }

   public enum Restriction {
      RADAR("screen.voxymapaddon.rules.radar"),
      CAVES("screen.voxymapaddon.rules.caves"),
      NETHER("screen.voxymapaddon.rules.nether"),
      MINIMAP("screen.voxymapaddon.rules.minimap");

      private final String translationKey;

      Restriction(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public record Rules(boolean fairPlay, boolean netherFair, boolean noMinimap, boolean noRadar, boolean noCaves) {
      public static final Rules NONE = new Rules(false, false, false, false, false);

      public boolean radarAllowed() {
         return !this.fairPlay && !this.noRadar;
      }

      /** В Нижнем мире пещеры можно, если сервер отметил его «честным». */
      public boolean caveMapsAllowed(boolean nether) {
         return !this.noCaves && (!this.fairPlay || nether && this.netherFair);
      }

      public boolean minimapAllowed() {
         return !this.noMinimap;
      }

      public boolean restricted() {
         return !this.radarAllowed() || !this.caveMapsAllowed(false) || !this.caveMapsAllowed(true) || !this.minimapAllowed();
      }
   }
}
