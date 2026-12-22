package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.integration.ServerMapIntegration;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

public final class VoxyMapSettings {
   private static final String SLIME_SEED_PREFIX = "slimeSeed.";
   private static final String NETHER_LINK_PREFIX = "netherLink.";
   private static final Pattern VOXY_WORLD_ID = Pattern.compile("[0-9a-f]{32}");
   private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon.properties");
   private static final Path BACKUP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".bak");
   private static final Path TEMP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");
   public static final double CAMERA_SPEED_MIN = 0.25;
   public static final double CAMERA_SPEED_MAX = 4.0;
   public static final double CAMERA_SPEED_STEP = 0.25;
   public static final double[] MINIMAP_ZOOM_LEVELS = new double[]{0.5, 1.0, 2.0, 4.0};
   private static final int DEFAULT_MINIMAP_ZOOM = 1;
   private static boolean loaded = false;
   private static boolean pauseSingleplayer = true;
   private static boolean classicControls = false;
   private static boolean ortho2D = false;
   private static boolean minimap3D = false;
   private static dev.aell.voxymapaddon.client.nav.Navigator.Style routeStyle = dev.aell.voxymapaddon.client.nav.Navigator.Style.SWIM;
   private static double cameraSpeedMultiplier = 1.0;
   /** Сырые настройки интеграции с сервером (ключи по префиксам {@link ServerMapIntegration#settingsKeyPrefixes()}). */
   private static final Map<String, String> integrationProps = new ConcurrentHashMap<>();
   private static boolean waypointsEnabled = true;
   private static VoxyMapSettings.WaypointLabelMode waypointLabelMode = VoxyMapSettings.WaypointLabelMode.AIMING;
   private static boolean waypointBeams = true;
   private static WaypointDisplay newWaypointDisplay = WaypointDisplay.EVERYWHERE;
   private static VoxyMapSettings.WaypointIconShape waypointIconShape = VoxyMapSettings.WaypointIconShape.SQUARE;
   private static VoxyMapSettings.WaypointIconSize waypointIconSize = VoxyMapSettings.WaypointIconSize.MEDIUM;
   private static VoxyMapSettings.WaypointLabelStyle waypointLabelStyle = VoxyMapSettings.WaypointLabelStyle.BOX;
   private static VoxyMapSettings.WaypointLabelScale waypointLabelScale = VoxyMapSettings.WaypointLabelScale.NORMAL;
   private static boolean waypointDistanceShown = true;
   private static VoxyMapSettings.WaypointRange waypointRange = VoxyMapSettings.WaypointRange.UNLIMITED;
   private static boolean minimapEnabled = true;
   private static VoxyMapSettings.TimeOfDay timeOfDayMode = VoxyMapSettings.TimeOfDay.AUTO;
   private static VoxyMapSettings.MapWeather mapWeather = VoxyMapSettings.MapWeather.CLEAR;
   private static final EnumSet<RadarCategory> radarCategories = EnumSet.copyOf(RadarCategory.defaults());
   private static final EnumSet<MinimapInfoLine> infoLines = EnumSet.copyOf(MinimapInfoLine.defaults());
   private static final EnumSet<MapOverlay> mapOverlays = EnumSet.noneOf(MapOverlay.class);
   private static final Map<String, Long> slimeSeeds = new ConcurrentHashMap<>();
   /** Игроки и NPC, скрытые с карты щелчком в списке слева (final — сброс настроек их не возвращает). */
   private static final Set<java.util.UUID> hiddenPlayers = ConcurrentHashMap.newKeySet();
   private static final Map<String, String> netherLinks = new ConcurrentHashMap<>();
      private static boolean otherDimensionWaypoints = true;
   private static VoxyMapSettings.RadarIcons radarIcons = VoxyMapSettings.RadarIcons.HEADS;
   private static boolean minimapRotates = false;
   private static VoxyMapSettings.MinimapColors minimapColors = VoxyMapSettings.MinimapColors.TEXTURES;
   private static VoxyMapSettings.MinimapShape minimapShape = VoxyMapSettings.MinimapShape.SQUARE;
   private static VoxyMapSettings.MinimapSize minimapSize = VoxyMapSettings.MinimapSize.MEDIUM;
   private static VoxyMapSettings.MinimapCorner minimapCorner = VoxyMapSettings.MinimapCorner.TOP_LEFT;
   private static int minimapZoom = 1;
   private static double minimapX = 0.0;
   private static double minimapY = 0.0;
   private static VoxyMapSettings.MinimapOpacity minimapOpacity = VoxyMapSettings.MinimapOpacity.FULL;
   private static boolean minimapNightShading = true;
   private static boolean minimapFollowsMap = true;
   /** Фокусировка на игроке в 3D: блоки между камерой и игроком становятся прозрачными. */
   private static boolean playerFocus = true;
   /** Радиус области фокуса на экране, точек интерфейса. */
   private static double focusSize = 120.0;
   private static VoxyMapSettings.CaveMode caveMode = VoxyMapSettings.CaveMode.AUTO;
   private static VoxyMapSettings.ScreenVisibility minimapScreenVisibility = VoxyMapSettings.ScreenVisibility.ALWAYS;
   private static boolean chunkGridEnabled = false;
   /** Сетка карт: границы карт-предметов (128×128, края на -64 + 128·k), как для мап-артов. */
   private static boolean mapGridEnabled = false;
   private static VoxyMapSettings.MapGridScale mapGridScale = VoxyMapSettings.MapGridScale.SCALE_1_1;
   /** Цвет сетки карт, ARGB (по умолчанию красный, чуть прозрачный). */
   public static final int MAP_GRID_DEFAULT_COLOR = 0xE6FF3030;
   private static int mapGridColor = MAP_GRID_DEFAULT_COLOR;
   /** Голограммы блоков под метками разметки карт в мире. */
   private static boolean mapMarkHolograms = true;
   /** Лёгкое пастельное мерцание золотой подсветки выделенных карт и голограмм. */
   private static boolean mapSelectShimmer = true;
   private static boolean smoothHorizon = true;
   private static boolean schematicsEnabled = true;
   private static boolean spatialGuiFlatMap = true;
   private static boolean windowMap3d = true;
   private static boolean deathPointsEnabled = true;
   private static boolean viewDirectionEnabled = true;
   private static VoxyMapSettings.ViewCones viewCones = VoxyMapSettings.ViewCones.ALL;
   private static VoxyMapSettings.UiDesign uiDesign = VoxyMapSettings.UiDesign.AELL;
   private static String objectsSort = "nearest";
   private static String objectsFilter = "all";
   private static VoxyMapSettings.ScreenshotContent screenshotContent = VoxyMapSettings.ScreenshotContent.NO_INTERFACE;
   private static VoxyMapSettings.FogSuppression fogSuppression = VoxyMapSettings.FogSuppression.ALWAYS;
   private static VoxyMapSettings.TerrainSlopes terrainSlopes = VoxyMapSettings.TerrainSlopes.DEFAULT_3D;
   private static boolean terrainDepth = true;
   private static VoxyMapSettings.BiomeBlending biomeBlending = VoxyMapSettings.BiomeBlending.NORMAL;
   private static boolean waterTransparency = true;
   private static boolean stainedGlassDisplayed = true;
   private static boolean flowersDisplayed = true;
   private static boolean adjustHeightForShortBlocks = true;
   private static int caveModeDepth = 30;
   private static boolean mapLighting = true;
   private static boolean footstepsEnabled = true;
   private static boolean detectVillages = true;
   private static boolean objectOverlay = false;
   private static VoxyMapSettings.FootstepFadeSpeed footstepFadeSpeed = VoxyMapSettings.FootstepFadeSpeed.NORMAL;
   private static boolean hoveredBiomeShown = true;
   private static boolean mapCoordinatesShown = true;
   private static boolean zoomButtonsShown = false;
   private static VoxyMapSettings.PlayerArrowMode playerArrowMode = VoxyMapSettings.PlayerArrowMode.ARROW;
   private static VoxyMapSettings.MarkerVisibility playerAvatarsMode = VoxyMapSettings.MarkerVisibility.ON_TAB;
   private static VoxyMapSettings.MarkerVisibility playerNamesMode = VoxyMapSettings.MarkerVisibility.ALWAYS;
   private static VoxyMapSettings.MobNamesMode mobNamesMode = VoxyMapSettings.MobNamesMode.OFF;
   private static VoxyMapSettings.Map3dEntities map3dEntities = VoxyMapSettings.Map3dEntities.ALL;
   private static VoxyMapSettings.MapElementScale mapUiScale = VoxyMapSettings.MapElementScale.SCALE_100;
   private static VoxyMapSettings.MapElementScale mapMarkerScale = VoxyMapSettings.MapElementScale.SCALE_100;
   private static VoxyMapSettings.MapHudPosition mapInfoPosition = VoxyMapSettings.MapHudPosition.TOP_LEFT;
   private static VoxyMapSettings.MapSidePosition mapToolsPosition = VoxyMapSettings.MapSidePosition.RIGHT;
   private static VoxyMapSettings.MapPlayerListMode mapPlayerListPosition = VoxyMapSettings.MapPlayerListMode.LEFT;
   private static VoxyMapSettings.MapCompassPosition mapCompassPosition = VoxyMapSettings.MapCompassPosition.UNDER_TOOLS;
   /** Команда телепорта на сервере; {x} {y} {z} — координаты. Пусто — кнопка телепорта скрыта. */
   private static String serverTeleportCommand = TeleportCommand.DEFAULT_SERVER_TEMPLATE;

   private VoxyMapSettings() {
   }

   // ------------------------------------------------------------------ значения по умолчанию (для «изменено» и сброса)

   private static final Map<String, Object> DEFAULTS = new java.util.LinkedHashMap<>();

   static {
      DEFAULTS.putAll(snapshotState());
   }

   private static boolean trackedField(java.lang.reflect.Field f) {
      int m = f.getModifiers();
      if (!java.lang.reflect.Modifier.isStatic(m) || f.isSynthetic() || f.getName().equals("loaded") || f.getName().equals("DEFAULTS")) {
         return false;
      }

      Class<?> t = f.getType();
      boolean plain = !java.lang.reflect.Modifier.isFinal(m) && (t.isPrimitive() || t.isEnum() || t == String.class);
      return plain || t == EnumSet.class;
   }

   private static Map<String, Object> snapshotState() {
      Map<String, Object> out = new java.util.LinkedHashMap<>();
      for (java.lang.reflect.Field f : VoxyMapSettings.class.getDeclaredFields()) {
         if (trackedField(f)) {
            try {
               f.setAccessible(true);
               Object v = f.get(null);
               out.put(f.getName(), v instanceof EnumSet<?> set ? EnumSet.copyOf(set) : v);
            } catch (ReflectiveOperationException | RuntimeException e) {
               // поле пропускаем: оно просто не считается «изменяемым»
            }
         }
      }

      return out;
   }

   @SuppressWarnings({"unchecked", "rawtypes"})
   private static void applyState(Map<String, Object> state) {
      for (java.lang.reflect.Field f : VoxyMapSettings.class.getDeclaredFields()) {
         if (trackedField(f) && state.containsKey(f.getName())) {
            try {
               f.setAccessible(true);
               Object v = state.get(f.getName());
               if (v instanceof EnumSet<?> src) {
                  EnumSet target = (EnumSet)f.get(null);
                  target.clear();
                  target.addAll(src);
               } else {
                  f.set(null, v);
               }
            } catch (ReflectiveOperationException | RuntimeException e) {
               // см. выше
            }
         }
      }
   }

   /** Выполняет r так, будто все настройки стоят по умолчанию; потом возвращает текущие значения. */
   public static synchronized void withDefaults(Runnable r) {
      Map<String, Object> current = snapshotState();
      applyState(DEFAULTS);
      try {
         r.run();
      } finally {
         applyState(current);
      }
   }

   /** Сбросить все настройки к значениям по умолчанию и сохранить. */
   public static synchronized void resetAll() {
      applyState(DEFAULTS);
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static void load() {
      if (!loaded) {
         loaded = true;
         Properties properties = AtomicPropertiesWriter.looksTruncated(CONFIG_PATH) ? null : readProperties(CONFIG_PATH);
         if (properties == null) {
            properties = readProperties(BACKUP_PATH);
            if (properties != null) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] Loaded settings from backup after the primary file failed.");
            }
         }

         if (properties == null) {
            properties = new Properties();
         }

         pauseSingleplayer = readBoolean(properties.getProperty("pauseSingleplayer"), pauseSingleplayer);
         classicControls = readBoolean(properties.getProperty("classicControls"), classicControls);
         ortho2D = readBoolean(properties.getProperty("ortho2D"), ortho2D);
         minimap3D = readBoolean(properties.getProperty("minimap3D"), minimap3D);
         try {
            routeStyle = dev.aell.voxymapaddon.client.nav.Navigator.Style.valueOf(properties.getProperty("routeStyle", routeStyle.name()));
         } catch (IllegalArgumentException ignored) {
         }
         if (routeStyle == dev.aell.voxymapaddon.client.nav.Navigator.Style.RAIL) {
            routeStyle = dev.aell.voxymapaddon.client.nav.Navigator.Style.SWIM;
         }
         cameraSpeedMultiplier = clamp(readDouble(properties.getProperty("cameraSpeedMultiplier"), cameraSpeedMultiplier), 0.25, 4.0);
         integrationProps.clear();
         List<String> integrationPrefixes = ServerMapIntegration.get().settingsKeyPrefixes();

         for (String key : properties.stringPropertyNames()) {
            for (String prefix : integrationPrefixes) {
               if (key.startsWith(prefix)) {
                  integrationProps.put(key, properties.getProperty(key));
                  break;
               }
            }
         }

         waypointsEnabled = readBoolean(properties.getProperty("waypointsEnabled"), waypointsEnabled);
         waypointLabelMode = parseEnum(
            VoxyMapSettings.WaypointLabelMode.class, properties.getProperty("waypointLabelMode"), VoxyMapSettings.WaypointLabelMode.AIMING
         );
         waypointBeams = readBoolean(properties.getProperty("waypointBeams"), waypointBeams);
         newWaypointDisplay = parseEnum(WaypointDisplay.class, properties.getProperty("newWaypointDisplay"), WaypointDisplay.EVERYWHERE);
         waypointIconShape = parseEnum(
            VoxyMapSettings.WaypointIconShape.class, properties.getProperty("waypointIconShape"), VoxyMapSettings.WaypointIconShape.SQUARE
         );
         waypointIconSize = parseEnum(
            VoxyMapSettings.WaypointIconSize.class, properties.getProperty("waypointIconSize"), VoxyMapSettings.WaypointIconSize.MEDIUM
         );
         waypointLabelStyle = parseEnum(
            VoxyMapSettings.WaypointLabelStyle.class, properties.getProperty("waypointLabelStyle"), VoxyMapSettings.WaypointLabelStyle.BOX
         );
         waypointLabelScale = parseEnum(
            VoxyMapSettings.WaypointLabelScale.class, properties.getProperty("waypointLabelScale"), VoxyMapSettings.WaypointLabelScale.NORMAL
         );
         waypointDistanceShown = readBoolean(properties.getProperty("waypointDistanceShown"), waypointDistanceShown);
         waypointRange = parseEnum(VoxyMapSettings.WaypointRange.class, properties.getProperty("waypointRange"), VoxyMapSettings.WaypointRange.UNLIMITED);
         minimapEnabled = readBoolean(properties.getProperty("minimapEnabled"), minimapEnabled);
         timeOfDayMode = VoxyMapSettings.TimeOfDay.parse(properties.getProperty("timeOfDayMode"));
         mapWeather = parseEnum(VoxyMapSettings.MapWeather.class, properties.getProperty("mapWeather"), VoxyMapSettings.MapWeather.CLEAR);
         radarCategories.clear();
         radarCategories.addAll(
            EnumFlags.parse(RadarCategory.class, properties.getProperty("radarCategories"), legacyRadarCategories(properties.getProperty("mobsEnabled")))
         );
         mapOverlays.clear();
         mapOverlays.addAll(EnumFlags.parse(MapOverlay.class, properties.getProperty("mapOverlays"), EnumSet.noneOf(MapOverlay.class)));
         radarIcons = parseEnum(VoxyMapSettings.RadarIcons.class, properties.getProperty("radarIcons"), VoxyMapSettings.RadarIcons.HEADS);
         otherDimensionWaypoints = readBoolean(properties.getProperty("otherDimensionWaypoints"), otherDimensionWaypoints);
         netherLinks.clear();

         for (String keyx : properties.stringPropertyNames()) {
            if (keyx.startsWith("netherLink.")) {
               String overworldId = keyx.substring("netherLink.".length());
               String netherId = properties.getProperty(keyx).trim();
               if (validWorldId(overworldId) && validWorldId(netherId)) {
                  netherLinks.put(overworldId, netherId);
               }
            }
         }

         hiddenPlayers.clear();
         for (String id : properties.getProperty("hiddenPlayers", "").split(",")) {
            try {
               if (!id.isBlank()) {
                  hiddenPlayers.add(java.util.UUID.fromString(id.trim()));
               }
            } catch (IllegalArgumentException ignored) {
            }
         }

         slimeSeeds.clear();

         for (String keyxxx : properties.stringPropertyNames()) {
            if (keyxxx.startsWith("slimeSeed.")) {
               String worldId = keyxxx.substring("slimeSeed.".length());

               try {
                  if (validWorldId(worldId)) {
                     slimeSeeds.put(worldId, Long.parseLong(properties.getProperty(keyxxx).trim()));
                  }
               } catch (NumberFormatException var5) {
               }
            }
         }

         infoLines.clear();
         infoLines.addAll(EnumFlags.parse(MinimapInfoLine.class, properties.getProperty("minimapInfoLines"), MinimapInfoLine.defaults()));
         minimapRotates = readBoolean(properties.getProperty("minimapRotates"), minimapRotates);
         minimapColors = parseEnum(VoxyMapSettings.MinimapColors.class, properties.getProperty("minimapColors"), VoxyMapSettings.MinimapColors.TEXTURES);
         minimapShape = parseEnum(VoxyMapSettings.MinimapShape.class, properties.getProperty("minimapShape"), VoxyMapSettings.MinimapShape.SQUARE);
         minimapSize = parseEnum(VoxyMapSettings.MinimapSize.class, properties.getProperty("minimapSize"), VoxyMapSettings.MinimapSize.MEDIUM);
         minimapCorner = parseEnum(VoxyMapSettings.MinimapCorner.class, properties.getProperty("minimapCorner"), VoxyMapSettings.MinimapCorner.TOP_LEFT);
         minimapZoom = clampZoomIndex((int)readDouble(properties.getProperty("minimapZoom"), 1.0));
         minimapX = clamp(readDouble(properties.getProperty("minimapX"), minimapX), 0.0, 1.0);
         minimapY = clamp(readDouble(properties.getProperty("minimapY"), minimapY), 0.0, 1.0);
         minimapOpacity = parseEnum(VoxyMapSettings.MinimapOpacity.class, properties.getProperty("minimapOpacity"), VoxyMapSettings.MinimapOpacity.FULL);
         minimapNightShading = readBoolean(properties.getProperty("minimapNightShading"), minimapNightShading);
         minimapFollowsMap = readBoolean(properties.getProperty("minimapFollowsMap"), minimapFollowsMap);
         playerFocus = readBoolean(properties.getProperty("playerFocus"), playerFocus);
         focusSize = clamp(readDouble(properties.getProperty("focusSize"), focusSize), FOCUS_SIZE_MIN, FOCUS_SIZE_MAX);
         caveMode = parseEnum(VoxyMapSettings.CaveMode.class, properties.getProperty("caveMode"), VoxyMapSettings.CaveMode.AUTO);
         minimapScreenVisibility = parseEnum(
            VoxyMapSettings.ScreenVisibility.class, properties.getProperty("minimapScreenVisibility"), VoxyMapSettings.ScreenVisibility.ALWAYS
         );
         chunkGridEnabled = readBoolean(properties.getProperty("chunkGridEnabled"), chunkGridEnabled);
         mapGridEnabled = readBoolean(properties.getProperty("mapGridEnabled"), mapGridEnabled);
         mapGridScale = parseEnum(VoxyMapSettings.MapGridScale.class, properties.getProperty("mapGridScale"), VoxyMapSettings.MapGridScale.SCALE_1_1);
         Integer gridColor = parseColor(properties.getProperty("mapGridColor"));
         mapGridColor = gridColor != null ? gridColor : MAP_GRID_DEFAULT_COLOR;
         mapMarkHolograms = readBoolean(properties.getProperty("mapMarkHolograms"), mapMarkHolograms);
         mapSelectShimmer = readBoolean(properties.getProperty("mapSelectShimmer"), mapSelectShimmer);
         smoothHorizon = readBoolean(properties.getProperty("smoothHorizon"), smoothHorizon);
         schematicsEnabled = readBoolean(properties.getProperty("schematicsEnabled"), schematicsEnabled);
         spatialGuiFlatMap = readBoolean(properties.getProperty("spatialGuiFlatMap"), spatialGuiFlatMap);
         windowMap3d = readBoolean(properties.getProperty("windowMap3d"), windowMap3d);
         deathPointsEnabled = readBoolean(properties.getProperty("deathPointsEnabled"), deathPointsEnabled);
         viewDirectionEnabled = readBoolean(properties.getProperty("viewDirectionEnabled"), viewDirectionEnabled);
         // раньше был только переключатель своего луча: выключенный — «только у других»
         viewCones = parseEnum(VoxyMapSettings.ViewCones.class, properties.getProperty("viewCones"),
            viewDirectionEnabled ? VoxyMapSettings.ViewCones.ALL : VoxyMapSettings.ViewCones.OTHERS);
         objectsSort = readName(properties.getProperty("objectsSort"), "nearest");
         objectsFilter = readName(properties.getProperty("objectsFilter"), "all");
         uiDesign = parseEnum(VoxyMapSettings.UiDesign.class, properties.getProperty("uiDesign"), VoxyMapSettings.UiDesign.AELL);
         screenshotContent = VoxyMapSettings.ScreenshotContent.parse(properties.getProperty("screenshotContent"));
         fogSuppression = VoxyMapSettings.FogSuppression.parse(properties.getProperty("fogSuppressionMode"), properties.getProperty("fogSuppressionEnabled"));
         terrainSlopes = parseEnum(VoxyMapSettings.TerrainSlopes.class, properties.getProperty("terrainSlopes"), VoxyMapSettings.TerrainSlopes.DEFAULT_3D);
         terrainDepth = readBoolean(properties.getProperty("terrainDepth"), terrainDepth);
         biomeBlending = parseEnum(VoxyMapSettings.BiomeBlending.class, properties.getProperty("biomeBlending"), VoxyMapSettings.BiomeBlending.NORMAL);
         waterTransparency = readBoolean(properties.getProperty("waterTransparency"), waterTransparency);
         stainedGlassDisplayed = readBoolean(properties.getProperty("stainedGlassDisplayed"), stainedGlassDisplayed);
         flowersDisplayed = readBoolean(properties.getProperty("flowersDisplayed"), flowersDisplayed);
         adjustHeightForShortBlocks = readBoolean(properties.getProperty("adjustHeightForShortBlocks"), adjustHeightForShortBlocks);
         caveModeDepth = (int)clamp(readDouble(properties.getProperty("caveModeDepth"), caveModeDepth), 10.0, 60.0);
         mapLighting = readBoolean(properties.getProperty("mapLighting"), mapLighting);
         footstepsEnabled = readBoolean(properties.getProperty("footstepsEnabled"), footstepsEnabled);
         detectVillages = readBoolean(properties.getProperty("detectVillages"), detectVillages);
         objectOverlay = readBoolean(properties.getProperty("objectOverlay"), objectOverlay);
         footstepFadeSpeed = parseEnum(VoxyMapSettings.FootstepFadeSpeed.class, properties.getProperty("footstepFadeSpeed"), VoxyMapSettings.FootstepFadeSpeed.NORMAL);
         hoveredBiomeShown = readBoolean(properties.getProperty("hoveredBiomeShown"), hoveredBiomeShown);
         mapCoordinatesShown = readBoolean(properties.getProperty("mapCoordinatesShown"), mapCoordinatesShown);
         zoomButtonsShown = readBoolean(properties.getProperty("zoomButtonsShown"), zoomButtonsShown);
         playerArrowMode = parseEnum(VoxyMapSettings.PlayerArrowMode.class, properties.getProperty("playerArrowMode"), VoxyMapSettings.PlayerArrowMode.ARROW);
         playerAvatarsMode = parseEnum(VoxyMapSettings.MarkerVisibility.class, properties.getProperty("playerAvatarsMode"), VoxyMapSettings.MarkerVisibility.ON_TAB);
         playerNamesMode = parseEnum(VoxyMapSettings.MarkerVisibility.class, properties.getProperty("playerNamesMode"), VoxyMapSettings.MarkerVisibility.ALWAYS);
         mobNamesMode = parseEnum(VoxyMapSettings.MobNamesMode.class, properties.getProperty("mobNamesMode"), VoxyMapSettings.MobNamesMode.OFF);
         map3dEntities = parseEnum(VoxyMapSettings.Map3dEntities.class, properties.getProperty("map3dEntities"), VoxyMapSettings.Map3dEntities.ALL);
         mapUiScale = parseEnum(VoxyMapSettings.MapElementScale.class, properties.getProperty("mapUiScale"), VoxyMapSettings.MapElementScale.SCALE_100);
         mapMarkerScale = parseEnum(VoxyMapSettings.MapElementScale.class, properties.getProperty("mapMarkerScale"), VoxyMapSettings.MapElementScale.SCALE_100);
         mapInfoPosition = parseEnum(VoxyMapSettings.MapHudPosition.class, properties.getProperty("mapInfoPosition"), VoxyMapSettings.MapHudPosition.TOP_LEFT);
         mapToolsPosition = parseEnum(VoxyMapSettings.MapSidePosition.class, properties.getProperty("mapToolsPosition"), VoxyMapSettings.MapSidePosition.RIGHT);
         mapPlayerListPosition = parseEnum(VoxyMapSettings.MapPlayerListMode.class, properties.getProperty("mapPlayerListPosition"), VoxyMapSettings.MapPlayerListMode.LEFT);
         mapCompassPosition = parseEnum(VoxyMapSettings.MapCompassPosition.class, properties.getProperty("mapCompassPosition"), VoxyMapSettings.MapCompassPosition.UNDER_TOOLS);
         serverTeleportCommand = TeleportCommand.normalize(properties.getProperty("serverTeleportCommand", TeleportCommand.DEFAULT_SERVER_TEMPLATE));
      }
   }

   public static void save() {
      Properties properties = new Properties();
      properties.setProperty("pauseSingleplayer", Boolean.toString(pauseSingleplayer));
      properties.setProperty("classicControls", Boolean.toString(classicControls));
      properties.setProperty("ortho2D", Boolean.toString(ortho2D));
      properties.setProperty("minimap3D", Boolean.toString(minimap3D));
      properties.setProperty("routeStyle", routeStyle.name());
      properties.setProperty("cameraSpeedMultiplier", String.format(Locale.ROOT, "%.2f", cameraSpeedMultiplier));
      integrationProps.forEach(properties::setProperty);
      properties.setProperty("waypointsEnabled", Boolean.toString(waypointsEnabled));
      properties.setProperty("waypointLabelMode", waypointLabelMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("waypointBeams", Boolean.toString(waypointBeams));
      properties.setProperty("newWaypointDisplay", newWaypointDisplay.key());
      properties.setProperty("waypointIconShape", waypointIconShape.name().toLowerCase(Locale.ROOT));
      properties.setProperty("waypointIconSize", waypointIconSize.name().toLowerCase(Locale.ROOT));
      properties.setProperty("waypointLabelStyle", waypointLabelStyle.name().toLowerCase(Locale.ROOT));
      properties.setProperty("waypointLabelScale", waypointLabelScale.name().toLowerCase(Locale.ROOT));
      properties.setProperty("waypointDistanceShown", Boolean.toString(waypointDistanceShown));
      properties.setProperty("waypointRange", waypointRange.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapEnabled", Boolean.toString(minimapEnabled));
      properties.setProperty("timeOfDayMode", timeOfDayMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapWeather", mapWeather.name().toLowerCase(Locale.ROOT));
      properties.setProperty("radarCategories", EnumFlags.format(radarCategories));
      properties.setProperty("minimapInfoLines", EnumFlags.format(infoLines));
      properties.setProperty("mapOverlays", EnumFlags.format(mapOverlays));
      properties.setProperty("radarIcons", radarIcons.name().toLowerCase(Locale.ROOT));
      slimeSeeds.forEach((worldId, seed) -> properties.setProperty("slimeSeed." + worldId, Long.toString(seed)));
      if (!hiddenPlayers.isEmpty()) {
         properties.setProperty("hiddenPlayers", String.join(",", hiddenPlayers.stream().map(java.util.UUID::toString).sorted().toList()));
      }
      properties.setProperty("otherDimensionWaypoints", Boolean.toString(otherDimensionWaypoints));
      netherLinks.forEach((overworldId, netherId) -> properties.setProperty("netherLink." + overworldId, netherId));
      properties.setProperty("minimapRotates", Boolean.toString(minimapRotates));
      properties.setProperty("minimapColors", minimapColors.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapShape", minimapShape.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapSize", minimapSize.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapCorner", minimapCorner.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapZoom", Integer.toString(minimapZoom));
      properties.setProperty("minimapX", String.format(Locale.ROOT, "%.4f", minimapX));
      properties.setProperty("minimapY", String.format(Locale.ROOT, "%.4f", minimapY));
      properties.setProperty("minimapOpacity", minimapOpacity.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapNightShading", Boolean.toString(minimapNightShading));
      properties.setProperty("minimapFollowsMap", Boolean.toString(minimapFollowsMap));
      properties.setProperty("playerFocus", Boolean.toString(playerFocus));
      properties.setProperty("focusSize", String.format(Locale.ROOT, "%.0f", focusSize));
      properties.setProperty("caveMode", caveMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("minimapScreenVisibility", minimapScreenVisibility.name().toLowerCase(Locale.ROOT));
      properties.setProperty("chunkGridEnabled", Boolean.toString(chunkGridEnabled));
      properties.setProperty("mapGridEnabled", Boolean.toString(mapGridEnabled));
      properties.setProperty("mapGridScale", mapGridScale.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapGridColor", colorHex(mapGridColor));
      properties.setProperty("mapMarkHolograms", Boolean.toString(mapMarkHolograms));
      properties.setProperty("mapSelectShimmer", Boolean.toString(mapSelectShimmer));
      properties.setProperty("smoothHorizon", Boolean.toString(smoothHorizon));
      properties.setProperty("schematicsEnabled", Boolean.toString(schematicsEnabled));
      properties.setProperty("spatialGuiFlatMap", Boolean.toString(spatialGuiFlatMap));
      properties.setProperty("windowMap3d", Boolean.toString(windowMap3d));
      properties.setProperty("deathPointsEnabled", Boolean.toString(deathPointsEnabled));
      properties.setProperty("viewDirectionEnabled", Boolean.toString(viewDirectionEnabled));
      properties.setProperty("viewCones", viewCones.name().toLowerCase(Locale.ROOT));
      properties.setProperty("objectsSort", objectsSort);
      properties.setProperty("objectsFilter", objectsFilter);
      properties.setProperty("uiDesign", uiDesign.name().toLowerCase(Locale.ROOT));
      properties.setProperty("screenshotContent", screenshotContent.name().toLowerCase(Locale.ROOT));
      properties.setProperty("fogSuppressionMode", fogSuppression.name().toLowerCase(Locale.ROOT));
      properties.setProperty("terrainSlopes", terrainSlopes.name().toLowerCase(Locale.ROOT));
      properties.setProperty("terrainDepth", Boolean.toString(terrainDepth));
      properties.setProperty("biomeBlending", biomeBlending.name().toLowerCase(Locale.ROOT));
      properties.setProperty("waterTransparency", Boolean.toString(waterTransparency));
      properties.setProperty("stainedGlassDisplayed", Boolean.toString(stainedGlassDisplayed));
      properties.setProperty("flowersDisplayed", Boolean.toString(flowersDisplayed));
      properties.setProperty("adjustHeightForShortBlocks", Boolean.toString(adjustHeightForShortBlocks));
      properties.setProperty("caveModeDepth", Integer.toString(caveModeDepth));
      properties.setProperty("mapLighting", Boolean.toString(mapLighting));
      properties.setProperty("footstepsEnabled", Boolean.toString(footstepsEnabled));
      properties.setProperty("detectVillages", Boolean.toString(detectVillages));
      properties.setProperty("objectOverlay", Boolean.toString(objectOverlay));
      properties.setProperty("footstepFadeSpeed", footstepFadeSpeed.name().toLowerCase(Locale.ROOT));
      properties.setProperty("hoveredBiomeShown", Boolean.toString(hoveredBiomeShown));
      properties.setProperty("mapCoordinatesShown", Boolean.toString(mapCoordinatesShown));
      properties.setProperty("zoomButtonsShown", Boolean.toString(zoomButtonsShown));
      properties.setProperty("playerArrowMode", playerArrowMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("playerAvatarsMode", playerAvatarsMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("playerNamesMode", playerNamesMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mobNamesMode", mobNamesMode.name().toLowerCase(Locale.ROOT));
      properties.setProperty("map3dEntities", map3dEntities.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapUiScale", mapUiScale.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapMarkerScale", mapMarkerScale.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapInfoPosition", mapInfoPosition.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapToolsPosition", mapToolsPosition.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapPlayerListPosition", mapPlayerListPosition.name().toLowerCase(Locale.ROOT));
      properties.setProperty("mapCompassPosition", mapCompassPosition.name().toLowerCase(Locale.ROOT));
      properties.setProperty("serverTeleportCommand", serverTeleportCommand);
      AtomicPropertiesWriter.save(CONFIG_PATH, BACKUP_PATH, TEMP_PATH, properties, "VoxyMap client settings");
   }

   /** Classic controls: the 2D button opens the old flat map and right-drag orbits the screen centre. */
   public static boolean classicControls() {
      load();
      return classicControls;
   }

   /** Top-down 2D through a long lens from far above, so hills do not lean (an orthographic look). */
   public static boolean ortho2D() {
      load();
      return ortho2D;
   }

   /** Experimental: the minimap shows Voxy's 3D terrain from a tilted camera above the player. */
   public static boolean minimap3D() {
      load();
      return minimap3D;
   }

   public static dev.aell.voxymapaddon.client.nav.Navigator.Style routeStyle() {
      load();
      return routeStyle;
   }

   public static void setRouteStyle(dev.aell.voxymapaddon.client.nav.Navigator.Style style) {
      load();
      routeStyle = style;
      save();
   }

   public static void toggleMinimap3D() {
      load();
      minimap3D = !minimap3D;
      save();
   }

   public static void toggleOrtho2D() {
      load();
      ortho2D = !ortho2D;
      save();
   }

   public static void toggleClassicControls() {
      load();
      classicControls = !classicControls;
      save();
   }

   public static boolean pauseSingleplayer() {
      load();
      return pauseSingleplayer;
   }

   public static void togglePauseSingleplayer() {
      load();
      pauseSingleplayer = !pauseSingleplayer;
      save();
   }

   public static double cameraSpeedMultiplier() {
      load();
      return cameraSpeedMultiplier;
   }

   public static void changeCameraSpeed(double delta) {
      load();
      cameraSpeedMultiplier = clamp(cameraSpeedMultiplier + delta, 0.25, 4.0);
      save();
   }

   public static void setCameraSpeed(double multiplier) {
      load();
      double snapped = clamp(Math.round(multiplier / 0.25) * 0.25, 0.25, 4.0);
      if (!(Math.abs(snapped - cameraSpeedMultiplier) < 1.0E-9)) {
         cameraSpeedMultiplier = snapped;
         save();
      }
   }

   /** Сырое значение настройки интеграции (null, если не задано). */
   public static String integrationProperty(String key) {
      load();
      return integrationProps.get(key);
   }

   /** Записать (или при null удалить) настройку интеграции и сохранить конфиг. */
   public static void setIntegrationProperty(String key, String value) {
      load();
      String old = value == null ? integrationProps.remove(key) : integrationProps.put(key, value);
      if (!java.util.Objects.equals(old, value)) {
         save();
      }
   }

   /** Копия всех настроек интеграции с данным префиксом ключа. */
   public static Map<String, String> integrationProperties(String prefix) {
      load();
      Map<String, String> result = new java.util.HashMap<>();
      integrationProps.forEach((key, value) -> {
         if (key.startsWith(prefix)) {
            result.put(key, value);
         }
      });
      return result;
   }

   /** Убрать из настроек интеграции все значения, у которых значение равно данному (для уникальных привязок). */
   public static void removeIntegrationValues(String prefix, String value) {
      load();
      integrationProps.entrySet().removeIf(e -> e.getKey().startsWith(prefix) && value.equals(e.getValue()));
   }

   public static boolean waypointsEnabled() {
      load();
      return waypointsEnabled;
   }

   public static void toggleWaypointsVisible() {
      load();
      waypointsEnabled = !waypointsEnabled;
      save();
   }

   public static VoxyMapSettings.WaypointLabelMode waypointLabelMode() {
      load();
      return waypointLabelMode;
   }

   public static void cycleWaypointLabelMode() {
      load();
      waypointLabelMode = next(waypointLabelMode);
      save();
   }

   public static boolean waypointBeams() {
      load();
      return waypointBeams;
   }

   public static void toggleWaypointBeams() {
      load();
      waypointBeams = !waypointBeams;
      save();
   }

   public static WaypointDisplay newWaypointDisplay() {
      load();
      return newWaypointDisplay;
   }

   public static void cycleNewWaypointDisplay() {
      load();
      newWaypointDisplay = newWaypointDisplay.next();
      save();
   }

   public static VoxyMapSettings.WaypointIconShape waypointIconShape() {
      load();
      return waypointIconShape;
   }

   public static void cycleWaypointIconShape() {
      load();
      waypointIconShape = next(waypointIconShape);
      save();
   }

   public static VoxyMapSettings.WaypointIconSize waypointIconSize() {
      load();
      return waypointIconSize;
   }

   public static void cycleWaypointIconSize() {
      load();
      waypointIconSize = next(waypointIconSize);
      save();
   }

   public static VoxyMapSettings.WaypointLabelStyle waypointLabelStyle() {
      load();
      return waypointLabelStyle;
   }

   public static void cycleWaypointLabelStyle() {
      load();
      waypointLabelStyle = next(waypointLabelStyle);
      save();
   }

   public static VoxyMapSettings.WaypointLabelScale waypointLabelScale() {
      load();
      return waypointLabelScale;
   }

   public static void cycleWaypointLabelScale() {
      load();
      waypointLabelScale = next(waypointLabelScale);
      save();
   }

   public static boolean waypointDistanceShown() {
      load();
      return waypointDistanceShown;
   }

   public static void toggleWaypointDistanceShown() {
      load();
      waypointDistanceShown = !waypointDistanceShown;
      save();
   }

   public static VoxyMapSettings.WaypointRange waypointRange() {
      load();
      return waypointRange;
   }

   public static void cycleWaypointRange() {
      load();
      waypointRange = next(waypointRange);
      save();
   }

   public static boolean minimapEnabled() {
      load();
      return minimapEnabled;
   }

   public static void toggleMinimap() {
      load();
      minimapEnabled = !minimapEnabled;
      save();
   }

   public static VoxyMapSettings.TimeOfDay timeOfDayMode() {
      load();
      return timeOfDayMode;
   }

   public static void cycleTimeOfDayMode() {
      load();
      VoxyMapSettings.TimeOfDay[] values = VoxyMapSettings.TimeOfDay.values();
      timeOfDayMode = values[(timeOfDayMode.ordinal() + 1) % values.length];
      save();
   }

   public static boolean mobsEnabled() {
      load();

      for (RadarCategory category : radarCategories) {
         if (category.mob()) {
            return true;
         }
      }

      return false;
   }

   public static boolean radarShows(RadarCategory category) {
      load();
      return radarCategories.contains(category);
   }

   public static Set<RadarCategory> radarCategories() {
      load();
      return EnumSet.copyOf(radarCategories);
   }

   public static void toggleRadarCategory(RadarCategory category) {
      load();
      if (!radarCategories.remove(category)) {
         radarCategories.add(category);
      }

      save();
   }

   public static boolean overlayShown(MapOverlay overlay) {
      load();
      return mapOverlays.contains(overlay);
   }

   public static Set<MapOverlay> mapOverlays() {
      load();
      return mapOverlays.isEmpty() ? EnumSet.noneOf(MapOverlay.class) : EnumSet.copyOf(mapOverlays);
   }

   public static void toggleOverlay(MapOverlay overlay) {
      load();
      if (!mapOverlays.remove(overlay)) {
         mapOverlays.add(overlay);
      }

      save();
   }

   public static Long slimeSeed(String worldId) {
      load();
      return worldId == null ? null : slimeSeeds.get(worldId);
   }

   public static void setSlimeSeed(String worldId, Long seed) {
      load();
      if (validWorldId(worldId)) {
         if (seed == null) {
            slimeSeeds.remove(worldId);
         } else {
            slimeSeeds.put(worldId, seed);
         }

         save();
      }
   }

   public static boolean otherDimensionWaypoints() {
      load();
      return otherDimensionWaypoints;
   }

   public static void toggleOtherDimensionWaypoints() {
      load();
      otherDimensionWaypoints = !otherDimensionWaypoints;
      save();
   }

   public static String linkedNether(String overworldId) {
      load();
      return overworldId == null ? null : netherLinks.get(overworldId);
   }

   public static String linkedOverworld(String netherId) {
      load();
      if (netherId == null) {
         return null;
      } else {
         for (Entry<String, String> link : netherLinks.entrySet()) {
            if (link.getValue().equals(netherId)) {
               return link.getKey();
            }
         }

         return null;
      }
   }

   public static void linkDimensions(String overworldId, String netherId) {
      load();
      if (validWorldId(overworldId) && validWorldId(netherId) && !netherId.equals(netherLinks.get(overworldId))) {
         netherLinks.values().removeIf(netherId::equals);
         netherLinks.put(overworldId, netherId);
         save();
      }
   }

   public static VoxyMapSettings.RadarIcons radarIcons() {
      load();
      return radarIcons;
   }

   public static void cycleRadarIcons() {
      load();
      radarIcons = next(radarIcons);
      save();
   }

   public static boolean infoLineShown(MinimapInfoLine line) {
      load();
      return infoLines.contains(line);
   }

   public static Set<MinimapInfoLine> infoLines() {
      load();
      return EnumSet.copyOf(infoLines);
   }

   public static void toggleInfoLine(MinimapInfoLine line) {
      load();
      if (!infoLines.remove(line)) {
         infoLines.add(line);
      }

      save();
   }

   private static Set<RadarCategory> legacyRadarCategories(String mobsEnabled) {
      Set<RadarCategory> categories = EnumSet.copyOf(RadarCategory.defaults());
      if ("false".equalsIgnoreCase(mobsEnabled)) {
         categories.removeIf(RadarCategory::mob);
      }

      return categories;
   }

   public static boolean minimapRotates() {
      load();
      return minimapRotates;
   }

   public static void toggleMinimapRotates() {
      load();
      minimapRotates = !minimapRotates;
      save();
   }

   public static VoxyMapSettings.MinimapColors minimapColors() {
      load();
      return minimapColors;
   }

   public static void cycleMinimapColors() {
      load();
      minimapColors = next(minimapColors);
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static VoxyMapSettings.MinimapShape minimapShape() {
      load();
      return minimapShape;
   }

   public static void cycleMinimapShape() {
      load();
      minimapShape = next(minimapShape);
      save();
   }

   public static VoxyMapSettings.MinimapSize minimapSize() {
      load();
      return minimapSize;
   }

   public static void cycleMinimapSize() {
      load();
      minimapSize = next(minimapSize);
      save();
   }

   public static VoxyMapSettings.MinimapCorner minimapCorner() {
      load();
      return minimapCorner;
   }

   public static void cycleMinimapCorner() {
      load();
      minimapCorner = next(minimapCorner);
      save();
   }

   public static double minimapX() {
      load();
      return minimapX;
   }

   public static double minimapY() {
      load();
      return minimapY;
   }

   public static void setMinimapPosition(double x, double y, boolean persist) {
      load();
      minimapX = clamp(x, 0.0, 1.0);
      minimapY = clamp(y, 0.0, 1.0);
      minimapCorner = VoxyMapSettings.MinimapCorner.CUSTOM;
      if (persist) {
         save();
      }
   }

   public static void resetMinimapPosition() {
      load();
      minimapCorner = VoxyMapSettings.MinimapCorner.TOP_LEFT;
      minimapX = 0.0;
      minimapY = 0.0;
      save();
   }

   public static VoxyMapSettings.MinimapOpacity minimapOpacity() {
      load();
      return minimapOpacity;
   }

   public static void cycleMinimapOpacity() {
      load();
      minimapOpacity = next(minimapOpacity);
      save();
   }

   public static boolean minimapNightShading() {
      load();
      return minimapNightShading;
   }

   public static void toggleMinimapNightShading() {
      load();
      minimapNightShading = !minimapNightShading;
      save();
   }

   /** Скрыт ли игрок (или NPC) с карты, миникарты и 3D-вида карты. */
   public static boolean playerHidden(java.util.UUID uuid) {
      load();
      return uuid != null && hiddenPlayers.contains(uuid);
   }

   public static void toggleHiddenPlayer(java.util.UUID uuid) {
      load();
      if (uuid != null && !hiddenPlayers.remove(uuid)) {
         hiddenPlayers.add(uuid);
      }

      save();
   }

   /** Миникарта показывает тот же режим, что большая карта: слои или пещеры с той же высотой среза. */
   /** Фокусировка на игроке в 3D-карте (блоки между камерой и игроком прозрачнее). */
   public static boolean playerFocus() {
      load();
      return playerFocus;
   }

   public static void togglePlayerFocus() {
      load();
      playerFocus = !playerFocus;
      save();
   }

   public static void setPlayerFocus(boolean on) {
      load();
      if (playerFocus != on) {
         playerFocus = on;
         save();
      }
   }

   public static final double FOCUS_SIZE_MIN = 50.0;
   public static final double FOCUS_SIZE_MAX = 140.0;

   /** Радиус области фокуса, точек интерфейса ({@link #FOCUS_SIZE_MIN}…{@link #FOCUS_SIZE_MAX}). */
   public static double focusSize() {
      load();
      return focusSize;
   }

   /** Меняет радиус сразу (видно в кадре); на диск — только если save. Ползунок сохраняет при отпускании. */
   public static void setFocusSize(double size, boolean save) {
      load();
      focusSize = clamp(Math.round(size), FOCUS_SIZE_MIN, FOCUS_SIZE_MAX);
      if (save) {
         save();
      }
   }

   public static boolean minimapFollowsMap() {
      load();
      return minimapFollowsMap;
   }

   public static void toggleMinimapFollowsMap() {
      load();
      minimapFollowsMap = !minimapFollowsMap;
      save();
   }

   public static VoxyMapSettings.CaveMode caveMode() {
      load();
      return caveMode;
   }

   public static void cycleCaveMode() {
      load();
      caveMode = next(caveMode);
      save();
   }

   public static VoxyMapSettings.ScreenVisibility minimapScreenVisibility() {
      load();
      return minimapScreenVisibility;
   }

   public static void cycleMinimapScreenVisibility() {
      load();
      minimapScreenVisibility = next(minimapScreenVisibility);
      save();
   }

   public static double minimapPixelsPerBlock() {
      load();
      return MINIMAP_ZOOM_LEVELS[minimapZoom];
   }

   public static void zoomMinimap(int steps) {
      load();
      int zoom = clampZoomIndex(minimapZoom + steps);
      if (zoom != minimapZoom) {
         minimapZoom = zoom;
         save();
      }
   }

   public static void cycleMinimapZoom() {
      load();
      minimapZoom = (minimapZoom + 1) % MINIMAP_ZOOM_LEVELS.length;
      save();
   }

   static int clampZoomIndex(int index) {
      return Math.max(0, Math.min(MINIMAP_ZOOM_LEVELS.length - 1, index));
   }

   private static <E extends Enum<E>> E next(E value) {
      E[] values = (E[])value.getDeclaringClass().getEnumConstants();
      return values[(value.ordinal() + 1) % values.length];
   }

   static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E fallback) {
      if (value != null) {
         try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
         } catch (IllegalArgumentException var4) {
         }
      }

      return fallback;
   }

   public static boolean chunkGridEnabled() {
      load();
      return chunkGridEnabled;
   }

   /** Плавный градиент неба у горизонта на полноэкранной карте вместо жёсткой линии. */
   public static boolean smoothHorizon() {
      load();
      return smoothHorizon;
   }

   public static void toggleSmoothHorizon() {
      load();
      smoothHorizon = !smoothHorizon;
      save();
   }

   public static void toggleChunkGrid() {
      load();
      chunkGridEnabled = !chunkGridEnabled;
      save();
   }

   public static boolean mapGridEnabled() {
      load();
      return mapGridEnabled;
   }

   public static void toggleMapGrid() {
      load();
      mapGridEnabled = !mapGridEnabled;
      save();
   }

   public static VoxyMapSettings.MapGridScale mapGridScale() {
      load();
      return mapGridScale;
   }

   public static void cycleMapGridScale() {
      load();
      mapGridScale = next(mapGridScale);
      save();
   }

   public static int mapGridColor() {
      load();
      return mapGridColor;
   }

   /** Цвет из строки «#RRGGBB» / «#AARRGGBB» / «#RGB»; неверная строка — false, цвет не меняется. */
   public static boolean setMapGridColor(String text) {
      load();
      Integer color = parseColor(text);
      if (color == null) {
         return false;
      }

      mapGridColor = color;
      save();
      return true;
   }

   public static boolean mapMarkHolograms() {
      load();
      return mapMarkHolograms;
   }

   public static void toggleMapMarkHolograms() {
      load();
      mapMarkHolograms = !mapMarkHolograms;
      save();
   }

   public static boolean mapSelectShimmer() {
      load();
      return mapSelectShimmer;
   }

   public static void toggleMapSelectShimmer() {
      load();
      mapSelectShimmer = !mapSelectShimmer;
      save();
   }

   public static void resetMapGridColor() {
      load();
      mapGridColor = MAP_GRID_DEFAULT_COLOR;
      save();
   }

   /** «#RRGGBB» для непрозрачного цвета, иначе «#AARRGGBB». */
   public static String colorHex(int argb) {
      return (argb >>> 24) == 0xFF ? String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF) : String.format(Locale.ROOT, "#%08X", argb);
   }

   static Integer parseColor(String text) {
      if (text == null) {
         return null;
      }

      String hex = text.trim();
      if (hex.startsWith("#")) {
         hex = hex.substring(1);
      } else if (hex.regionMatches(true, 0, "0x", 0, 2)) {
         hex = hex.substring(2);
      }

      if (!hex.matches("[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8}")) {
         return null;
      }

      if (hex.length() == 3) {
         hex = "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2);
      }

      long value = Long.parseLong(hex, 16);
      int argb = hex.length() == 6 ? 0xFF000000 | (int)value : (int)value;
      // совсем прозрачную сетку не видно — прозрачность не ниже четверти
      return (argb >>> 24) < 0x40 ? (argb & 0xFFFFFF) | 0x40000000 : argb;
   }

   public static boolean schematicsEnabled() {
      load();
      return schematicsEnabled;
   }

   public static void toggleSchematics() {
      load();
      schematicsEnabled = !schematicsEnabled;
      save();
   }

   public static boolean spatialGuiFlatMap() {
      load();
      return spatialGuiFlatMap;
   }

   public static void toggleSpatialGuiFlatMap() {
      load();
      spatialGuiFlatMap = !spatialGuiFlatMap;
      save();
   }

   public static boolean windowMap3d() {
      load();
      return windowMap3d;
   }

   public static void toggleWindowMap3d() {
      load();
      windowMap3d = !windowMap3d;
      save();
   }

   public static boolean deathPointsEnabled() {
      load();
      return deathPointsEnabled;
   }

   public static void toggleDeathPoints() {
      load();
      deathPointsEnabled = !deathPointsEnabled;
      save();
   }

   public static boolean viewDirectionEnabled() {
      load();
      return viewDirectionEnabled;
   }

   public static void toggleViewDirection() {
      load();
      viewDirectionEnabled = !viewDirectionEnabled;
      save();
   }

   public static VoxyMapSettings.ViewCones viewCones() {
      load();
      return viewCones;
   }

   public static void cycleViewCones() {
      load();
      VoxyMapSettings.ViewCones[] values = VoxyMapSettings.ViewCones.values();
      viewCones = values[(viewCones.ordinal() + 1) % values.length];
      viewDirectionEnabled = viewCones.self();
      save();
   }

   /** Луч зрения на карте: у кого рисовать. */
   public static enum ViewCones {
      ALL("screen.voxymapaddon.settings.viewcones.all", true, true),
      SELF("screen.voxymapaddon.settings.viewcones.self", true, false),
      OTHERS("screen.voxymapaddon.settings.viewcones.others", false, true),
      NONE("screen.voxymapaddon.settings.viewcones.none", false, false);

      private final String translationKey;
      private final boolean self;
      private final boolean others;

      private ViewCones(String translationKey, boolean self, boolean others) {
         this.translationKey = translationKey;
         this.self = self;
         this.others = others;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean self() {
         return this.self;
      }

      public boolean others() {
         return this.others;
      }
   }

   private static String readName(String value, String fallback) {
      return value == null || value.isBlank() || value.length() > 24 ? fallback : value.trim().toLowerCase(Locale.ROOT);
   }

   /** Порядок списка объектов (имя режима панели «Объекты»). */
   public static String objectsSort() {
      load();
      return objectsSort;
   }

   public static void setObjectsSort(String value) {
      load();
      objectsSort = readName(value, "nearest");
      save();
   }

   /** Чип-фильтр списка объектов. */
   public static String objectsFilter() {
      load();
      return objectsFilter;
   }

   public static void setObjectsFilter(String value) {
      load();
      objectsFilter = readName(value, "all");
      save();
   }

   public static VoxyMapSettings.UiDesign uiDesign() {
      load();
      return uiDesign;
   }

   public static void setUiDesign(VoxyMapSettings.UiDesign value) {
      load();
      uiDesign = value == null ? VoxyMapSettings.UiDesign.AELL : value;
      save();
   }

   public static void cycleUiDesign() {
      load();
      VoxyMapSettings.UiDesign[] values = VoxyMapSettings.UiDesign.values();
      uiDesign = values[(uiDesign.ordinal() + 1) % values.length];
      save();
   }

   /** Оформление интерфейса: наше (Aell) или ванильные виджеты Minecraft. */
   public static enum UiDesign {
      AELL("screen.voxymapaddon.settings.uidesign.aell"),
      VANILLA("screen.voxymapaddon.settings.uidesign.vanilla");

      private final String translationKey;

      private UiDesign(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static VoxyMapSettings.ScreenshotContent screenshotContent() {
      load();
      return screenshotContent;
   }

   public static void cycleScreenshotContent() {
      load();
      VoxyMapSettings.ScreenshotContent[] values = VoxyMapSettings.ScreenshotContent.values();
      screenshotContent = values[(screenshotContent.ordinal() + 1) % values.length];
      save();
   }

   public static VoxyMapSettings.FogSuppression fogSuppressionMode() {
      load();
      return fogSuppression;
   }

   public static void cycleFogSuppression() {
      load();
      VoxyMapSettings.FogSuppression[] values = VoxyMapSettings.FogSuppression.values();
      fogSuppression = values[(fogSuppression.ordinal() + 1) % values.length];
      save();
   }

   public static boolean fogSuppressionActive() {
      Minecraft minecraft = Minecraft.getInstance();
      boolean nether = minecraft != null && minecraft.level != null && "minecraft:the_nether".equals(minecraft.level.dimension().identifier().toString());
      return fogSuppressionMode().appliesIn(nether);
   }

   /** Время суток карты на шаг вперёд или назад (кнопки ‹ › в правой колонке карты). */
   public static void stepTimeOfDayMode(int dir) {
      load();
      VoxyMapSettings.TimeOfDay[] values = VoxyMapSettings.TimeOfDay.values();
      timeOfDayMode = values[Math.floorMod(timeOfDayMode.ordinal() + dir, values.length)];
      save();
   }

   public static VoxyMapSettings.MapWeather mapWeather() {
      load();
      return mapWeather;
   }

   public static void stepMapWeather(int dir) {
      load();
      VoxyMapSettings.MapWeather[] values = VoxyMapSettings.MapWeather.values();
      mapWeather = values[Math.floorMod(mapWeather.ordinal() + dir, values.length)];
      save();
   }

   /** Погода, которую показывает 3D-карта; null — как в игре (или карта закрыта). */
   public static VoxyMapSettings.MapWeather activeMapWeatherOverride() {
      if (!VoxyMapCameraController.isActive()) {
         return null;
      }

      VoxyMapSettings.MapWeather mode = mapWeather();
      return mode == VoxyMapSettings.MapWeather.AUTO ? null : mode;
   }

   /** Погода на 3D-карте: как в игре, ясно (по умолчанию — осадки не мешают смотреть), дождь, гроза. */
   public static enum MapWeather {
      AUTO("screen.voxymapaddon.weather.auto", -1.0F, -1.0F),
      CLEAR("screen.voxymapaddon.weather.clear", 0.0F, 0.0F),
      RAIN("screen.voxymapaddon.weather.rain", 1.0F, 0.0F),
      THUNDER("screen.voxymapaddon.weather.thunder", 1.0F, 1.0F);

      private final String translationKey;
      private final float rain;
      private final float thunder;

      private MapWeather(String translationKey, float rain, float thunder) {
         this.translationKey = translationKey;
         this.rain = rain;
         this.thunder = thunder;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public float rain() {
         return this.rain;
      }

      public float thunder() {
         return this.thunder;
      }
   }

   public static VoxyMapSettings.TimeOfDay activeMapLightingOverride() {
      if (!VoxyMapCameraController.isActive()) {
         return null;
      } else {
         VoxyMapSettings.TimeOfDay mode = timeOfDayMode();
         return mode == VoxyMapSettings.TimeOfDay.AUTO ? null : mode;
      }
   }

   private static double readDouble(String value, double fallback) {
      if (value == null) {
         return fallback;
      } else {
         try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : fallback;
         } catch (NumberFormatException var5) {
            return fallback;
         }
      }
   }

   private static boolean readBoolean(String value, boolean fallback) {
      if ("true".equalsIgnoreCase(value)) {
         return true;
      } else {
         return "false".equalsIgnoreCase(value) ? false : fallback;
      }
   }

   private static Properties readProperties(Path path) {
      return readProperties(path, true);
   }

   public static boolean validWorldId(String worldId) {
      return worldId != null && VOXY_WORLD_ID.matcher(worldId).matches();
   }

   private static Properties readProperties(Path path, boolean logFailure) {
      if (!Files.exists(path)) {
         return null;
      } else {
         Properties properties = new Properties();

         try {
            Properties var4;
            try (Reader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
               properties.load(reader);
               var4 = properties;
            }

            return var4;
         } catch (IllegalArgumentException | IOException var8) {
            if (logFailure) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read settings from {}", path, var8);
            }

            return null;
         }
      }
   }

   private static double clamp(double value, double min, double max) {
      return Math.max(min, Math.min(max, value));
   }

   public static enum CaveMode {
      AUTO("screen.voxymapaddon.settings.cavemode.auto"),
      OFF("screen.voxymapaddon.settings.cavemode.off"),
      ALWAYS("screen.voxymapaddon.settings.cavemode.always");

      private final String translationKey;

      private CaveMode(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum FogSuppression {
      ALWAYS("screen.voxymapaddon.settings.on"),
      NETHER_ONLY("screen.voxymapaddon.settings.fogsuppression.nether"),
      OFF("screen.voxymapaddon.settings.off");

      private final String translationKey;

      private FogSuppression(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean appliesIn(boolean nether) {
         return switch (this) {
            case ALWAYS -> true;
            case NETHER_ONLY -> nether;
            case OFF -> false;
         };
      }

      static VoxyMapSettings.FogSuppression parse(String mode, String legacy) {
         if (mode != null) {
            try {
               return valueOf(mode.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException var3) {
            }
         }

         if (legacy != null) {
            return "false".equalsIgnoreCase(legacy.trim()) ? OFF : ALWAYS;
         } else {
            return ALWAYS;
         }
      }
   }

   /** Масштаб ванильной карты: сторона 128·2^level блоков, края на k·сторона − 64 (как при создании карты в игре). */
   public static enum MapGridScale {
      SCALE_1_1(0),
      SCALE_1_2(1),
      SCALE_1_4(2),
      SCALE_1_8(3),
      SCALE_1_16(4);

      private final int level;

      private MapGridScale(int level) {
         this.level = level;
      }

      public int level() {
         return this.level;
      }

      /** Сторона карты в блоках. */
      public int blocks() {
         return 128 << this.level;
      }

      public String label() {
         return "1:" + (1 << this.level) + " (" + this.blocks() + ")";
      }
   }

   public static enum MinimapColors {
      TEXTURES("screen.voxymapaddon.settings.minimapcolors.textures"),
      CLASSIC("screen.voxymapaddon.settings.minimapcolors.classic");

      private final String translationKey;

      private MinimapColors(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum MinimapCorner {
      TOP_LEFT("screen.voxymapaddon.settings.minimapcorner.top_left", false, false),
      TOP_RIGHT("screen.voxymapaddon.settings.minimapcorner.top_right", true, false),
      BOTTOM_RIGHT("screen.voxymapaddon.settings.minimapcorner.bottom_right", true, true),
      CUSTOM("screen.voxymapaddon.settings.minimapcorner.custom", false, false);

      private final String translationKey;
      private final boolean right;
      private final boolean bottom;

      private MinimapCorner(String translationKey, boolean right, boolean bottom) {
         this.translationKey = translationKey;
         this.right = right;
         this.bottom = bottom;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean right() {
         return this.right;
      }

      public boolean bottom() {
         return this.bottom;
      }
   }

   public static enum MinimapOpacity {
      FULL("screen.voxymapaddon.settings.minimapopacity.full", 1.0F),
      HIGH("screen.voxymapaddon.settings.minimapopacity.high", 0.85F),
      MEDIUM("screen.voxymapaddon.settings.minimapopacity.medium", 0.7F),
      LOW("screen.voxymapaddon.settings.minimapopacity.low", 0.5F);

      private final String translationKey;
      private final float alpha;

      private MinimapOpacity(String translationKey, float alpha) {
         this.translationKey = translationKey;
         this.alpha = alpha;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public float alpha() {
         return this.alpha;
      }
   }

   public static enum MinimapShape {
      SQUARE("screen.voxymapaddon.settings.minimapshape.square"),
      CIRCLE("screen.voxymapaddon.settings.minimapshape.circle");

      private final String translationKey;

      private MinimapShape(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum MinimapSize {
      SMALL("screen.voxymapaddon.settings.minimapsize.small", 96),
      MEDIUM("screen.voxymapaddon.settings.minimapsize.medium", 128),
      LARGE("screen.voxymapaddon.settings.minimapsize.large", 160),
      HUGE("screen.voxymapaddon.settings.minimapsize.huge", 200);

      private final String translationKey;
      private final int pixels;

      private MinimapSize(String translationKey, int pixels) {
         this.translationKey = translationKey;
         this.pixels = pixels;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public int pixels() {
         return this.pixels;
      }
   }

   public static enum RadarIcons {
      HEADS("screen.voxymapaddon.settings.radaricons.heads"),
      HEADS_ON_TAB("screen.voxymapaddon.settings.radaricons.tab"),
      DOTS("screen.voxymapaddon.settings.radaricons.dots");

      private final String translationKey;

      private RadarIcons(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum ScreenVisibility {
      ALWAYS("screen.voxymapaddon.settings.minimapscreens.always"),
      HIDE_IN_INVENTORIES("screen.voxymapaddon.settings.minimapscreens.inventories"),
      HIDE_IN_ALL_SCREENS("screen.voxymapaddon.settings.minimapscreens.all");

      private final String translationKey;

      private ScreenVisibility(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum ScreenshotContent {
      NO_INTERFACE("screen.voxymapaddon.settings.screenshot.clean"),
      WITH_MARKERS("screen.voxymapaddon.settings.screenshot.markers");

      private final String translationKey;

      private ScreenshotContent(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }

      static VoxyMapSettings.ScreenshotContent parse(String value) {
         if (value != null) {
            try {
               return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException var2) {
            }
         }

         return NO_INTERFACE;
      }
   }

   public static enum TimeOfDay {
      AUTO("screen.voxymapaddon.settings.timeofday.auto", -1L, false),
      MORNING("screen.voxymapaddon.settings.timeofday.morning", 1000L, false),
      DAY("screen.voxymapaddon.settings.timeofday.day", 6000L, false),
      EVENING("screen.voxymapaddon.settings.timeofday.evening", 11000L, false),
      NIGHT("screen.voxymapaddon.settings.timeofday.night", 18000L, true);

      private final String translationKey;
      private final long clockTicks;
      private final boolean dark;

      private TimeOfDay(String translationKey, long clockTicks, boolean dark) {
         this.translationKey = translationKey;
         this.clockTicks = clockTicks;
         this.dark = dark;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public long clockTicks() {
         return this.clockTicks;
      }

      public boolean isDark() {
         return this.dark;
      }

      public int skyDarken() {
         return this.dark ? 11 : 0;
      }

      private static VoxyMapSettings.TimeOfDay parse(String value) {
         if (value != null) {
            try {
               return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException var2) {
            }
         }

         return AUTO;
      }
   }

   public static enum WaypointIconShape {
      SQUARE("screen.voxymapaddon.settings.waypointshape.square"),
      CIRCLE("screen.voxymapaddon.settings.waypointshape.circle"),
      DIAMOND("screen.voxymapaddon.settings.waypointshape.diamond");

      private final String translationKey;

      private WaypointIconShape(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum WaypointIconSize {
      SMALL("screen.voxymapaddon.settings.waypointsize.small", 9),
      MEDIUM("screen.voxymapaddon.settings.waypointsize.medium", 11),
      LARGE("screen.voxymapaddon.settings.waypointsize.large", 15),
      HUGE("screen.voxymapaddon.settings.waypointsize.huge", 19);

      private final String translationKey;
      private final int pixels;

      private WaypointIconSize(String translationKey, int pixels) {
         this.translationKey = translationKey;
         this.pixels = pixels;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public int pixels() {
         return this.pixels;
      }
   }

   public static enum WaypointLabelMode {
      OFF("screen.voxymapaddon.settings.waypointlabels.off"),
      ICONS("screen.voxymapaddon.settings.waypointlabels.icons"),
      AIMING("screen.voxymapaddon.settings.waypointlabels.aiming"),
      ALWAYS("screen.voxymapaddon.settings.waypointlabels.always");

      private final String translationKey;

      private WaypointLabelMode(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum WaypointLabelScale {
      SMALL("75%", 0.75F),
      NORMAL("100%", 1.0F),
      LARGE("150%", 1.5F),
      HUGE("200%", 2.0F);

      private final String label;
      private final float scale;

      private WaypointLabelScale(String label, float scale) {
         this.label = label;
         this.scale = scale;
      }

      public String label() {
         return this.label;
      }

      public float scale() {
         return this.scale;
      }
   }

   public static enum WaypointLabelStyle {
      BOX("screen.voxymapaddon.settings.waypointlabelstyle.box", 192),
      CLEAR("screen.voxymapaddon.settings.waypointlabelstyle.clear", 96),
      TEXT("screen.voxymapaddon.settings.waypointlabelstyle.text", 0);

      private final String translationKey;
      private final int backgroundAlpha;

      private WaypointLabelStyle(String translationKey, int backgroundAlpha) {
         this.translationKey = translationKey;
         this.backgroundAlpha = backgroundAlpha;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public int backgroundAlpha() {
         return this.backgroundAlpha;
      }
   }

   public static enum WaypointRange {
      UNLIMITED(0),
      BLOCKS_250(250),
      BLOCKS_500(500),
      BLOCKS_1000(1000),
      BLOCKS_2500(2500),
      BLOCKS_5000(5000);

      private final int blocks;

      private WaypointRange(int blocks) {
         this.blocks = blocks;
      }

      public int blocks() {
         return this.blocks;
      }

      public boolean unlimited() {
         return this.blocks <= 0;
      }
   }

   // ------------------------------------------------------------------ Рельеф и вид 2D-карты

   public static VoxyMapSettings.TerrainSlopes terrainSlopes() {
      load();
      return terrainSlopes;
   }

   public static void cycleTerrainSlopes() {
      load();
      terrainSlopes = next(terrainSlopes);
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static boolean terrainDepth() {
      load();
      return terrainDepth;
   }

   public static void toggleTerrainDepth() {
      load();
      terrainDepth = !terrainDepth;
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static VoxyMapSettings.BiomeBlending biomeBlending() {
      load();
      return biomeBlending;
   }

   public static void cycleBiomeBlending() {
      load();
      biomeBlending = next(biomeBlending);
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static boolean waterTransparency() {
      load();
      return waterTransparency;
   }

   public static void toggleWaterTransparency() {
      load();
      waterTransparency = !waterTransparency;
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static boolean stainedGlassDisplayed() {
      load();
      return stainedGlassDisplayed;
   }

   public static void toggleStainedGlass() {
      toggleStainedGlassDisplayed();
   }

   public static void toggleStainedGlassDisplayed() {
      load();
      stainedGlassDisplayed = !stainedGlassDisplayed;
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static boolean flowersDisplayed() {
      load();
      return flowersDisplayed;
   }

   public static void toggleFlowers() {
      toggleFlowersDisplayed();
   }

   public static void toggleFlowersDisplayed() {
      load();
      flowersDisplayed = !flowersDisplayed;
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static boolean adjustHeightForShortBlocks() {
      load();
      return adjustHeightForShortBlocks;
   }

   public static void toggleAdjustHeightForShortBlocks() {
      load();
      adjustHeightForShortBlocks = !adjustHeightForShortBlocks;
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static int caveModeDepth() {
      load();
      return caveModeDepth;
   }

   public static void changeCaveModeDepth(int delta) {
      load();
      int next = (int)clamp(caveModeDepth + delta, 10.0, 60.0);
      if (next != caveModeDepth) {
         caveModeDepth = next;
         save();
         Map2dEngine.onTerrainSettingsChanged();
      }
   }

   public static boolean mapLighting() {
      load();
      return mapLighting;
   }

   public static void toggleMapLighting() {
      load();
      mapLighting = !mapLighting;
      save();
      Map2dEngine.onTerrainSettingsChanged();
   }

   public static boolean footstepsEnabled() {
      load();
      return footstepsEnabled;
   }

   /** Villages found from the world (seed or bells) get labels with made-up names. */
   public static boolean detectVillages() {
      load();
      return detectVillages;
   }

   public static void toggleDetectVillages() {
      load();
      detectVillages = !detectVillages;
      save();
   }

   /** The traced shape of a picked or hovered river (its band of water) drawn over the map. Off: just the name. */
   public static boolean objectOverlay() {
      load();
      return objectOverlay;
   }

   public static void toggleObjectOverlay() {
      load();
      objectOverlay = !objectOverlay;
      save();
   }

   public static void toggleFootsteps() {
      load();
      footstepsEnabled = !footstepsEnabled;
      save();
   }

   public static VoxyMapSettings.FootstepFadeSpeed footstepFadeSpeed() {
      load();
      return footstepFadeSpeed;
   }

   public static void cycleFootstepFadeSpeed() {
      load();
      footstepFadeSpeed = next(footstepFadeSpeed);
      save();
   }

   public static boolean hoveredBiomeShown() {
      load();
      return hoveredBiomeShown;
   }

   public static void toggleHoveredBiomeShown() {
      toggleHoveredBiome();
   }

   public static void toggleHoveredBiome() {
      load();
      hoveredBiomeShown = !hoveredBiomeShown;
      save();
   }

   public static boolean mapCoordinatesShown() {
      load();
      return mapCoordinatesShown;
   }

   public static void toggleMapCoordinatesShown() {
      toggleMapCoordinates();
   }

   public static void toggleMapCoordinates() {
      load();
      mapCoordinatesShown = !mapCoordinatesShown;
      save();
   }

   public static boolean zoomButtonsShown() {
      load();
      return zoomButtonsShown;
   }

   public static void toggleZoomButtonsShown() {
      toggleZoomButtons();
   }

   public static void toggleZoomButtons() {
      load();
      zoomButtonsShown = !zoomButtonsShown;
      save();
   }

   // ------------------------------------------------------------------ Игроки, стрелки, аватарки, имена и мобы

   public static VoxyMapSettings.PlayerArrowMode playerArrowMode() {
      load();
      return playerArrowMode;
   }

   public static void cyclePlayerArrowMode() {
      load();
      playerArrowMode = next(playerArrowMode);
      save();
   }

   public static VoxyMapSettings.MarkerVisibility playerAvatarsMode() {
      load();
      return playerAvatarsMode;
   }

   public static void cyclePlayerAvatarsMode() {
      load();
      playerAvatarsMode = next(playerAvatarsMode);
      save();
   }

   public static VoxyMapSettings.MarkerVisibility playerNamesMode() {
      load();
      return playerNamesMode;
   }

   public static void cyclePlayerNamesMode() {
      load();
      playerNamesMode = next(playerNamesMode);
      save();
   }

   public static VoxyMapSettings.MobNamesMode mobNamesMode() {
      load();
      return mobNamesMode;
   }

   public static void cycleMobNamesMode() {
      load();
      mobNamesMode = next(mobNamesMode);
      save();
   }

   public static VoxyMapSettings.Map3dEntities map3dEntities() {
      load();
      return map3dEntities;
   }

   public static void cycleMap3dEntities() {
      load();
      map3dEntities = next(map3dEntities);
      save();
   }

   // ------------------------------------------------------------------ Масштаб и расположение элементов карты

   public static VoxyMapSettings.MapElementScale mapUiScale() {
      load();
      return mapUiScale;
   }

   public static void cycleMapUiScale() {
      load();
      mapUiScale = next(mapUiScale);
      save();
   }

   public static void stepMapUiScale(int dir) {
      load();
      VoxyMapSettings.MapElementScale[] values = VoxyMapSettings.MapElementScale.values();
      int idx = Math.max(0, Math.min(values.length - 1, mapUiScale.ordinal() + dir));
      if (values[idx] != mapUiScale) {
         mapUiScale = values[idx];
         save();
      }
   }

   public static VoxyMapSettings.MapElementScale mapMarkerScale() {
      load();
      return mapMarkerScale;
   }

   public static void cycleMapMarkerScale() {
      load();
      mapMarkerScale = next(mapMarkerScale);
      save();
   }

   public static void stepMapMarkerScale(int dir) {
      load();
      VoxyMapSettings.MapElementScale[] values = VoxyMapSettings.MapElementScale.values();
      int idx = Math.max(0, Math.min(values.length - 1, mapMarkerScale.ordinal() + dir));
      if (values[idx] != mapMarkerScale) {
         mapMarkerScale = values[idx];
         save();
      }
   }

   public static VoxyMapSettings.MapHudPosition mapInfoPosition() {
      load();
      return mapInfoPosition;
   }

   public static void cycleMapInfoPosition() {
      load();
      mapInfoPosition = next(mapInfoPosition);
      save();
   }

   public static VoxyMapSettings.MapSidePosition mapToolsPosition() {
      load();
      return mapToolsPosition;
   }

   public static void cycleMapToolsPosition() {
      load();
      mapToolsPosition = next(mapToolsPosition);
      save();
   }

   public static VoxyMapSettings.MapPlayerListMode mapPlayerListPosition() {
      load();
      return mapPlayerListPosition;
   }

   public static void cycleMapPlayerListPosition() {
      load();
      mapPlayerListPosition = next(mapPlayerListPosition);
      save();
   }

   public static String serverTeleportCommand() {
      load();
      return serverTeleportCommand;
   }

   public static void setServerTeleportCommand(String command) {
      load();
      serverTeleportCommand = TeleportCommand.normalize(command);
      save();
   }

   public static VoxyMapSettings.MapCompassPosition mapCompassPosition() {
      load();
      return mapCompassPosition;
   }

   public static void cycleMapCompassPosition() {
      load();
      mapCompassPosition = next(mapCompassPosition);
      save();
   }

   public static enum TerrainSlopes {
      DEFAULT_3D("screen.voxymapaddon.settings.terrainslopes.default_3d"),
      LEGACY("screen.voxymapaddon.settings.terrainslopes.legacy"),
      OFF("screen.voxymapaddon.settings.terrainslopes.off");

      private final String translationKey;

      private TerrainSlopes(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum BiomeBlending {
      OFF("screen.voxymapaddon.settings.biomeblending.off", 0),
      NORMAL("screen.voxymapaddon.settings.biomeblending.normal", 1),
      SMOOTH("screen.voxymapaddon.settings.biomeblending.smooth", 2);

      private final String translationKey;
      private final int radius;

      private BiomeBlending(String translationKey, int radius) {
         this.translationKey = translationKey;
         this.radius = radius;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public int radius() {
         return this.radius;
      }
   }

   public static enum PlayerArrowMode {
      ARROW("screen.voxymapaddon.settings.playerarrow.arrow"),
      ARROW_AND_HEAD("screen.voxymapaddon.settings.playerarrow.arrow_and_head"),
      HEAD("screen.voxymapaddon.settings.playerarrow.head");

      private final String translationKey;

      private PlayerArrowMode(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum MarkerVisibility {
      ALWAYS("screen.voxymapaddon.settings.markervis.always"),
      ON_TAB("screen.voxymapaddon.settings.markervis.on_tab"),
      HOVER("screen.voxymapaddon.settings.markervis.hover"),
      OFF("screen.voxymapaddon.settings.markervis.off");

      private final String translationKey;

      private MarkerVisibility(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean shown(boolean tabDown, boolean hovered) {
         return switch (this) {
            case ALWAYS -> true;
            case ON_TAB -> tabDown || hovered;
            case HOVER -> hovered;
            case OFF -> false;
         };
      }
   }

   public static enum MobNamesMode {
      OFF("screen.voxymapaddon.settings.mobnames.off"),
      ON_TAB_NAMED("screen.voxymapaddon.settings.mobnames.on_tab_named"),
      ON_TAB_ALL("screen.voxymapaddon.settings.mobnames.on_tab_all"),
      CUSTOM_NAMED("screen.voxymapaddon.settings.mobnames.custom_named"),
      HOVER("screen.voxymapaddon.settings.mobnames.hover"),
      ALWAYS("screen.voxymapaddon.settings.mobnames.always");

      private final String translationKey;

      private MobNamesMode(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean shown(boolean customNamed, boolean tabDown, boolean hovered) {
         return switch (this) {
            case OFF -> false;
            case ON_TAB_NAMED -> (tabDown && customNamed) || hovered;
            case ON_TAB_ALL -> tabDown || hovered;
            case CUSTOM_NAMED -> customNamed || hovered;
            case HOVER -> hovered;
            case ALWAYS -> true;
         };
      }
   }

   public static enum Map3dEntities {
      ALL("screen.voxymapaddon.settings.map3dentities.all", true, true),
      PLAYERS_ONLY("screen.voxymapaddon.settings.map3dentities.players_only", true, false),
      OFF("screen.voxymapaddon.settings.map3dentities.off", false, false);

      private final String translationKey;
      private final boolean players;
      private final boolean mobs;

      private Map3dEntities(String translationKey, boolean players, boolean mobs) {
         this.translationKey = translationKey;
         this.players = players;
         this.mobs = mobs;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean players() {
         return this.players;
      }

      public boolean mobs() {
         return this.mobs;
      }
   }

   public static enum MapElementScale {
      SCALE_75("75%", 0.75F),
      SCALE_85("85%", 0.85F),
      SCALE_100("100%", 1.0F),
      SCALE_115("115%", 1.15F),
      SCALE_125("125%", 1.25F),
      SCALE_150("150%", 1.5F),
      SCALE_175("175%", 1.75F),
      SCALE_200("200%", 2.0F);

      private final String label;
      private final float factor;

      private MapElementScale(String label, float factor) {
         this.label = label;
         this.factor = factor;
      }

      public String label() {
         return this.label;
      }

      public float factor() {
         return this.factor;
      }
   }

   public static enum MapHudPosition {
      TOP_LEFT("screen.voxymapaddon.settings.mapinfopos.top_left"),
      TOP_CENTER("screen.voxymapaddon.settings.mapinfopos.top_center"),
      BOTTOM_LEFT("screen.voxymapaddon.settings.mapinfopos.bottom_left"),
      BOTTOM_CENTER("screen.voxymapaddon.settings.mapinfopos.bottom_center"),
      OFF("screen.voxymapaddon.settings.mapinfopos.off");

      private final String translationKey;

      private MapHudPosition(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum MapSidePosition {
      RIGHT("screen.voxymapaddon.settings.maptoolspos.right"),
      LEFT("screen.voxymapaddon.settings.maptoolspos.left"),
      OFF("screen.voxymapaddon.settings.maptoolspos.off");

      private final String translationKey;

      private MapSidePosition(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum MapPlayerListMode {
      LEFT("screen.voxymapaddon.settings.mapplayerlistpos.left"),
      RIGHT("screen.voxymapaddon.settings.mapplayerlistpos.right"),
      ON_TAB("screen.voxymapaddon.settings.mapplayerlistpos.on_tab"),
      OFF("screen.voxymapaddon.settings.mapplayerlistpos.off");

      private final String translationKey;

      private MapPlayerListMode(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public boolean shown(boolean tabDown) {
         return switch (this) {
            case LEFT, RIGHT -> true;
            case ON_TAB -> tabDown;
            case OFF -> false;
         };
      }

      public boolean rightSide() {
         return this == RIGHT;
      }
   }

   public static enum MapCompassPosition {
      UNDER_TOOLS("screen.voxymapaddon.settings.mapcompasspos.under_tools"),
      TOP_LEFT("screen.voxymapaddon.settings.mapcompasspos.top_left"),
      TOP_RIGHT("screen.voxymapaddon.settings.mapcompasspos.top_right"),
      BOTTOM_RIGHT("screen.voxymapaddon.settings.mapcompasspos.bottom_right"),
      OFF("screen.voxymapaddon.settings.mapcompasspos.off");

      private final String translationKey;

      private MapCompassPosition(String translationKey) {
         this.translationKey = translationKey;
      }

      public String translationKey() {
         return this.translationKey;
      }
   }

   public static enum FootstepFadeSpeed {
      SLOW("screen.voxymapaddon.settings.footstepfade.slow", 300_000L),
      NORMAL("screen.voxymapaddon.settings.footstepfade.normal", 120_000L),
      FAST("screen.voxymapaddon.settings.footstepfade.fast", 45_000L),
      VERY_FAST("screen.voxymapaddon.settings.footstepfade.very_fast", 20_000L),
      OFF("screen.voxymapaddon.settings.footstepfade.off", 600_000L);

      private final String translationKey;
      private final long lifetimeMs;

      private FootstepFadeSpeed(String translationKey, long lifetimeMs) {
         this.translationKey = translationKey;
         this.lifetimeMs = lifetimeMs;
      }

      public String translationKey() {
         return this.translationKey;
      }

      public long lifetimeMs() {
         return this.lifetimeMs;
      }
   }
}
