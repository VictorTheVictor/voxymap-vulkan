package dev.aell.voxymapaddon.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Type;
import dev.aell.voxymapaddon.client.compat.MinecraftCompat;
import dev.aell.voxymapaddon.client.gui.MapScreen;
import dev.aell.voxymapaddon.client.gui.WaypointEditScreen;
import dev.aell.voxymapaddon.client.gui.WaypointListScreen;
import dev.aell.voxymapaddon.client.gui.WindowMapScreen;
import dev.aell.voxymapaddon.client.integration.SpatialGuiCompat;
import dev.aell.voxymapaddon.client.integration.ServerMapIntegration;
import dev.aell.voxymapaddon.client.map.AtomicPropertiesWriter;
import dev.aell.voxymapaddon.client.map.DeathWaypointTracker;
import dev.aell.voxymapaddon.client.map.DimensionLinks;
import dev.aell.voxymapaddon.client.map.MapEnvironmentRefresh;
import dev.aell.voxymapaddon.client.map.MapShareClient;
import dev.aell.voxymapaddon.client.map.MinimapOverlays;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.MobMarkerCache;
import dev.aell.voxymapaddon.client.map.OreMaskController;
import dev.aell.voxymapaddon.client.map.ServerRules;
import dev.aell.voxymapaddon.client.map.TemporaryWaypoints;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.WaypointBeaconRenderer;
import dev.aell.voxymapaddon.client.map.WaypointChatShare;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.ClientStopping;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.EndTick;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VoxyMapClient implements ClientModInitializer {
   public static final String MOD_ID = "voxymapaddon";
   public static final Logger LOGGER = LoggerFactory.getLogger("voxymap");
   private static final Category CATEGORY = Category.register(Identifier.fromNamespaceAndPath("voxymapaddon", "main"));
   private static KeyMapping openMapKey;
   private static KeyMapping minimapZoomKey;
   private static KeyMapping minimapZoomInKey;
   private static KeyMapping minimapZoomOutKey;
   private static KeyMapping addWaypointKey;
   private static boolean keysMigrated;
   private static KeyMapping waypointListKey;
   private static KeyMapping temporaryWaypointKey;
   private static final int HUD_HOOK_WATCHDOG_TICKS = 100;
   private static int ticksInWorld = -1;
   private static boolean hudHookWatchdogReported = false;

   public void onInitializeClient() {
      // данные прежнего имени мода (VoxyMap Bobby) — до чтения настроек
      DataMigration.run();
      VoxyMapSettings.load();
      if (dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         // перенос кэша Bobby и живых чанков в хранилище Voxy — только когда Voxy стоит
         dev.aell.voxymapaddon.client.bobby.BobbyToVoxy.init();
         dev.aell.voxymapaddon.client.bobby.LiveIngest.init();
      }
      dev.aell.voxymapaddon.client.map.Map2dEngine.init();
      dev.aell.voxymapaddon.client.objects.VillageDetector.init();
      net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(dev.aell.voxymapaddon.client.map.MapLayers::renderCap);
      if (System.getProperty("voxymap.selfTest") != null) {
         SelfTest.install();
      }
      openMapKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.voxymapaddon.open_map", Type.KEYBOARD, 16, CATEGORY));
      minimapZoomKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.voxymapaddon.minimap_zoom", Type.KEYBOARD, 29, CATEGORY));
      minimapZoomInKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.voxymapaddon.minimap_zoom_in", Type.KEYBOARD, 46, CATEGORY));
      minimapZoomOutKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.voxymapaddon.minimap_zoom_out", Type.KEYBOARD, 45, CATEGORY));
      addWaypointKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.voxymapaddon.add_waypoint", Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
      waypointListKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.voxymapaddon.waypoint_list", Type.KEYBOARD, 24, CATEGORY));
      temporaryWaypointKey = KeyMappingHelper.registerKeyMapping(
         new KeyMapping("key.voxymapaddon.temporary_waypoint", Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY)
      );
      WaypointBeaconRenderer.register();
      dev.aell.voxymapaddon.client.map.MapMarkRenderer.register();
      WaypointChatShare.register();
      dev.aell.voxymapaddon.client.nav.RouteCommands.register();
      MinimapOverlays.register();
      ClientTickEvents.END_CLIENT_TICK.register((EndTick)client -> {
         if (!keysMigrated) {
            keysMigrated = true;
            DataMigration.unbindOldWaypointKey(client, addWaypointKey);
         }

         while (openMapKey.consumeClick()) {
            if (MinecraftCompat.currentScreen(client) == null && client.level != null && client.player != null) {
               boolean window = SpatialGuiCompat.opensFlatMap() && dev.aell.voxymapaddon.client.map.VoxyPresence.voxy();
               MinecraftCompat.showScreen(client, (Screen)(window ? new WindowMapScreen() : new MapScreen()));
            }
         }

         while (minimapZoomInKey.consumeClick()) {
            VoxyMapSettings.zoomMinimap(1);
         }

         while (minimapZoomOutKey.consumeClick()) {
            VoxyMapSettings.zoomMinimap(-1);
         }

         while (addWaypointKey.consumeClick()) {
            String worldId = MinimapRenderer.currentWorldId(client);
            if (MinecraftCompat.currentScreen(client) == null && client.player != null && worldId != null) {
               MinecraftCompat.showScreen(client, WaypointEditScreen.create(null, worldId, client.player.getX(), client.player.getY(), client.player.getZ()));
            }
         }

         while (waypointListKey.consumeClick()) {
            if (MinecraftCompat.currentScreen(client) == null && client.player != null) {
               MinecraftCompat.showScreen(client, new WaypointListScreen(null, MinimapRenderer.currentWorldId(client)));
            }
         }

         while (temporaryWaypointKey.consumeClick()) {
            if (MinecraftCompat.currentScreen(client) == null) {
               TemporaryWaypoints.placeAtLookTarget(client);
            }
         }

         ServerRules.tick(client);
         DimensionLinks.tick(client);
         ServerMapIntegration.get().tick(client);
         TemporaryWaypoints.tick(client);
         WaypointChatShare.tick(client);
         if (dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
            MapShareClient.stopIfWorldChanged(client);
            OreMaskController.tick(client);
            dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.tick(client);
         }
         DeathWaypointTracker.tick(client);
         MobMarkerCache.tick(client);
         MapEnvironmentRefresh.tick(client);
         dev.aell.voxymapaddon.client.nav.Navigator.tick(client);
         if (client.level == null) {
            // вышли из мира: миникарта не держит старый уровень
            MinimapRenderer.forgetLevel();
         }

         watchHudHook(client);
      });
      ClientLifecycleEvents.CLIENT_STOPPING.register((ClientStopping)client -> AtomicPropertiesWriter.flush());
      LOGGER.info("[VoxyMap] Loaded. Press M to open the map.");
   }

   /** Все клавиши мода по порядку для раздела «Клавиши» в настройках (до инициализации — пусто). */
   public static java.util.List<KeyMapping> keyMappings() {
      if (openMapKey == null) {
         return java.util.List.of();
      }

      return java.util.List.of(openMapKey, minimapZoomKey, minimapZoomInKey, minimapZoomOutKey, addWaypointKey, waypointListKey, temporaryWaypointKey);
   }

   /** Нажата ли клавиша «Открыть карту» (она же закрывает карту, если её переназначили). */
   public static boolean isOpenMapKey(KeyEvent event) {
      return openMapKey != null && openMapKey.matches(event);
   }

   public static boolean isAddWaypointKey(KeyEvent event) {
      return addWaypointKey != null && addWaypointKey.matches(event);
   }

   private static void watchHudHook(Minecraft client) {
      if (client.level == null || client.player == null) {
         ticksInWorld = -1;
      } else if (!hudHookWatchdogReported && !MinimapRenderer.hudHookFired()) {
         if (ticksInWorld < 0) {
            ticksInWorld = 0;
         } else {
            ticksInWorld++;
            if (ticksInWorld >= 100) {
               hudHookWatchdogReported = true;
               LOGGER.error(
                  "[VoxyMap] Minimap HUD hook never fired after {} ticks in-world - HudMixin failed to apply (Minecraft update or mapping mismatch?); the minimap overlay will not render.",
                  100
               );
            }
         }
      }
   }

   public static boolean isMinimapZoomHeld() {
      return minimapZoomKey != null && minimapZoomKey.isDown();
   }
}
