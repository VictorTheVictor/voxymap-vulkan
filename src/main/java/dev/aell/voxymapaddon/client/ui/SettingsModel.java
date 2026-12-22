package dev.aell.voxymapaddon.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.gui.SettingsCatalog;
import dev.aell.voxymapaddon.client.integration.LitematicaPlusBridge;
import dev.aell.voxymapaddon.client.integration.ServerMapIntegration;
import dev.aell.voxymapaddon.client.integration.SpatialGuiCompat;
import dev.aell.voxymapaddon.client.map.GraphicsBackend;
import dev.aell.voxymapaddon.client.map.MapOverlay;
import dev.aell.voxymapaddon.client.map.MapShareClient;
import dev.aell.voxymapaddon.client.map.MinimapOverlays;
import dev.aell.voxymapaddon.client.map.OreMaskController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.VoxyShaderPatcher;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.map.WaypointSyncSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Модель настроек как данные: каждая строка знает свой вид (тумблер, выбор, шаговая величина, действие, текст, статус),
 * как читать и менять значение, от чего зависит и каким цветом подсвечивается. По ней рисуют и полный экран настроек,
 * и панель поверх карты — логика одна, внешний вид общий.
 */
public final class SettingsModel {
   private SettingsModel() {
   }

   /** Что нужно от окружения: мир, действия, которым нужен экран карты. */
   public interface Host {
      String worldId();

      boolean inMap();

      void editSyncAddress();

      void editSyncPassword();

      void shareMap();

      void receiveMap();

      void openMinimapLayout();

      /** Правка команды телепорта на серверах (текст). */
      default void editTeleportCommand() {
      }

      /** Цвет сетки карт (текст «#RRGGBB»). */
      default void editMapGridColor() {
      }

      /** Карты миров сервера (VanillaSquad) — раньше отдельной кнопкой в правой колонке карты. */
      default void openWorlds() {
      }
   }

   public enum Kind {
      TOGGLE,
      CHOICE,
      STEPPER,
      ACTION,
      TEXT,
      STATUS,
      /** Клавиша мода: левый клик — ждать нажатия, правый — вернуть умолчание. */
      KEY
   }

   /** Одна строка настроек. */
   public static final class Setting {
      public final SettingsCatalog.Entry entry;
      public final Kind kind;
      public final String labelKey;
      public Accent accent = new Accent(Ui.PURPLE);
      // TOGGLE
      public BooleanSupplier on;
      public Runnable flip;
      // CHOICE
      public Supplier<List<String>> options;
      public IntSupplier selected;
      public java.util.function.IntConsumer select;
      // STEPPER / ACTION / TEXT / STATUS: текст значения
      public Supplier<String> value;
      public Runnable minus;
      public Runnable plus;
      public Runnable action;
      public Runnable rightAction;
      /** KEY: привязка, которую правит строка. */
      public net.minecraft.client.KeyMapping mapping;
      public IntSupplier valueColor;
      // логика
      public BooleanSupplier enabled = () -> true;
      public String disabledHintKey;
      public Supplier<String> hint;
      /** Подпись состояния по умолчанию (null — строку нельзя сбросить: действие, статус, текст). */
      public String defSig;
      public String defText;
      /** TEXT: значение можно сбросить; reset возвращает умолчание. */
      public Runnable reset;

      Setting(SettingsCatalog.Entry entry, Kind kind) {
         this.entry = entry;
         this.kind = kind;
         this.labelKey = entry.labelKey();
      }

      public boolean isEnabled() {
         return this.enabled.getAsBoolean();
      }
   }

   /** Цвет акцента строки/группы. */
   public record Accent(Ui.Accent colors) {
   }

   public record Group(SettingsCatalog.Group id, String titleKey, Ui.Accent accent, List<Setting> items) {
   }

   /** Подпись текущего состояния строки; по ней сравнивают с состоянием по умолчанию. */
   public static String sig(Setting s) {
      try {
         return switch (s.kind) {
            case TOGGLE -> s.on.getAsBoolean() ? "1" : "0";
            case CHOICE -> Integer.toString(s.selected.getAsInt());
            case STEPPER -> s.value.get();
            // клавиша: «d» — стоит по умолчанию, «c» — изменена
            case KEY -> s.mapping.isDefault() ? "d" : "c";
            case TEXT -> s.reset != null ? s.value.get() : null;
            default -> null;
         };
      } catch (RuntimeException e) {
         return null;
      }
   }

   public static void captureDefaults(List<Group> groups) {
      VoxyMapSettings.withDefaults(() -> {
         for (Group g : groups) {
            for (Setting s : g.items()) {
               if (s.kind == Kind.KEY) {
                  // умолчание клавиши не зависит от withDefaults: берём его у самой привязки
                  s.defSig = "d";
                  s.defText = keyName(s.mapping.getDefaultKey());
                  continue;
               }

               s.defSig = sig(s);
               s.defText = s.defSig == null ? null : switch (s.kind) {
                  case TOGGLE -> t("screen.voxymapaddon.ui." + (s.on.getAsBoolean() ? "on" : "off"));
                  case CHOICE -> s.options.get().get(Math.max(0, Math.min(s.options.get().size() - 1, s.selected.getAsInt())));
                  default -> s.value.get();
               };
            }
         }
      });
   }

   public static boolean changed(Setting s) {
      String now = s.defSig == null ? null : sig(s);
      return now != null && !now.equals(s.defSig);
   }

   /** Вернуть строку к значению по умолчанию её же собственными действиями (шаги вперёд/назад для величин). */
   public static void resetOne(Setting s) {
      if (!changed(s)) {
         return;
      }

      switch (s.kind) {
         case TOGGLE -> s.flip.run();
         case KEY -> setKey(s.mapping, s.mapping.getDefaultKey());
         case TEXT -> s.reset.run();
         case CHOICE -> s.select.accept(Integer.parseInt(s.defSig));
         case STEPPER -> {
            // сначала вниз; если упёрлись в край, не дойдя, — назад к исходному и вверх
            int down = walk(s, s.minus);
            if (changed(s)) {
               for (int i = 0; i < down; i++) {
                  s.plus.run();
               }

               int up = walk(s, s.plus);
               if (changed(s)) {
                  for (int i = 0; i < up; i++) {
                     s.minus.run();
                  }
               }
            }
         }
         default -> {
         }
      }
   }

   /** Шаги step, пока строка не вернётся к умолчанию; шаг без изменения (край) останавливает. Возвращает число сделанных шагов. */
   private static int walk(Setting s, Runnable step) {
      int n = 0;
      while (changed(s) && n < 200) {
         String before = sig(s);
         step.run();
         if (before == null || before.equals(sig(s))) {
            break;
         }

         n++;
      }

      return n;
   }

   public static void resetAllSettings() {
      VoxyMapSettings.resetAll();
      cancelCapture();
      for (net.minecraft.client.KeyMapping m : VoxyMapClient.keyMappings()) {
         m.setKey(m.getDefaultKey());
      }

      net.minecraft.client.KeyMapping.resetMapping();
      Minecraft.getInstance().options.save();
   }

   // ------------------------------------------------------------------ клавиши

   /** Строка, которая сейчас ждёт нажатия клавиши (null — не ждёт). */
   private static Setting capturing;

   public static boolean isCapturing() {
      return capturing != null;
   }

   public static boolean isCapturing(Setting s) {
      return capturing == s;
   }

   public static void cancelCapture() {
      capturing = null;
   }

   /** Нажата клавиша в режиме ожидания: Esc и Backspace снимают привязку, остальные назначаются. Возвращает true, если клавиша съедена. */
   public static boolean captureKey(int key) {
      Setting s = capturing;
      if (s == null) {
         return false;
      }

      capturing = null;
      if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_BACKSPACE) {
         setKey(s.mapping, InputConstants.UNKNOWN);
      } else {
         setKey(s.mapping, InputConstants.Type.KEYBOARD.getOrCreate(key));
      }

      return true;
   }

   private static void setKey(net.minecraft.client.KeyMapping m, InputConstants.Key key) {
      m.setKey(key);
      net.minecraft.client.KeyMapping.resetMapping();
      Minecraft.getInstance().options.save();
   }

   private static String keyName(InputConstants.Key key) {
      return key.equals(InputConstants.UNKNOWN) ? t("screen.voxymapaddon.settings.key.unbound") : key.getDisplayName().getString();
   }

   /** Названия других привязок игры с той же клавишей (пусто — конфликта нет). */
   private static List<String> conflicts(net.minecraft.client.KeyMapping m) {
      List<String> out = new ArrayList<>();
      if (m.isUnbound()) {
         return out;
      }

      for (net.minecraft.client.KeyMapping other : Minecraft.getInstance().options.keyMappings) {
         if (other != m && m.same(other)) {
            out.add(Component.translatable(other.getName()).getString());
         }
      }

      return out;
   }

   private static Setting keyRow(SettingsCatalog.Entry entry) {
      int index = entry.ordinal() - SettingsCatalog.Entry.KEY_OPEN_MAP.ordinal();
      List<net.minecraft.client.KeyMapping> all = VoxyMapClient.keyMappings();
      if (index < 0 || index >= all.size()) {
         return null;
      }

      Setting s = new Setting(entry, Kind.KEY);
      net.minecraft.client.KeyMapping m = all.get(index);
      s.mapping = m;
      s.value = () -> {
         if (capturing == s) {
            return t("screen.voxymapaddon.settings.key.press");
         }

         return m.isUnbound() ? t("screen.voxymapaddon.settings.key.unbound") : m.getTranslatedKeyMessage().getString();
      };
      s.valueColor = () -> {
         if (capturing == s) {
            return Ui.ACCENT;
         }

         if (m.isUnbound()) {
            return Ui.TEXT_3;
         }

         return conflicts(m).isEmpty() ? Ui.ACCENT : Ui.WARN;
      };
      s.hint = () -> {
         List<String> c = conflicts(m);
         return c.isEmpty() ? null : t("screen.voxymapaddon.settings.key.conflict") + " " + String.join(", ", c);
      };
      s.action = () -> capturing = s;
      s.rightAction = () -> {
         capturing = null;
         if (!m.isDefault()) {
            setKey(m, m.getDefaultKey());
         }
      };
      return s;
   }


   public static int changedCount(List<Setting> items) {
      int n = 0;
      for (Setting s : items) {
         if (changed(s)) {
            n++;
         }
      }

      return n;
   }

   public static Ui.Accent accentOf(SettingsCatalog.Group group) {
      return switch (group) {
         case GENERAL -> Ui.PURPLE;
         case LAYERS -> Ui.BLUE;
         case WAYPOINT_LOOK -> Ui.AMBER;
         case MINIMAP -> Ui.GREEN;
         case INFO -> Ui.CYAN;
         case RADAR -> Ui.RED;
         case OVERLAYS -> Ui.AMBER;
         case MAPS -> Ui.AMBER;
         case SYNC -> Ui.PURPLE;
         case KEYS -> Ui.MOD;
         case DIAGNOSTICS -> Ui.GRAY;
      };
   }

   public static List<Group> build(Host host) {
      String worldId = host.worldId();
      List<Group> groups = new ArrayList<>();
      for (SettingsCatalog.Section section : SettingsCatalog.sections(
         worldId != null,
         host.inMap(),
         ServerMapIntegration.get().connected(),
         ServerMapIntegration.get().remotePlayersAvailable(),
         LitematicaPlusBridge.isAvailable(),
         SpatialGuiCompat.isAvailable()
      )) {
         Ui.Accent accent = accentOf(section.group());
         List<Setting> items = new ArrayList<>();
         for (SettingsCatalog.Entry entry : section.entries()) {
            Setting s = make(entry, host, worldId);
            if (s != null) {
               s.accent = new Accent(accent);
               items.add(s);
            }
         }

         if (!items.isEmpty()) {
            groups.add(new Group(section.group(), section.group().titleKey(), accent, items));
         }
      }

      captureDefaults(groups);
      return groups;
   }

   // ------------------------------------------------------------------ сборка строк

   private static String t(String key) {
      return Component.translatable(key).getString();
   }

   private static Setting toggle(SettingsCatalog.Entry e, BooleanSupplier on, Runnable flip) {
      Setting s = new Setting(e, Kind.TOGGLE);
      s.on = on;
      s.flip = flip;
      return s;
   }

   /** Выбор из значений перечисления: «выбрать i» — крутим циклическое переключение, пока не совпадёт. */
   private static <E extends Enum<E>> Setting choice(
      SettingsCatalog.Entry e, Class<E> type, Supplier<E> get, Runnable cycle, Function<E, String> label
   ) {
      Setting s = new Setting(e, Kind.CHOICE);
      E[] values = type.getEnumConstants();
      s.options = () -> {
         List<String> labels = new ArrayList<>(values.length);
         for (E v : values) {
            labels.add(label.apply(v));
         }

         return labels;
      };
      s.selected = () -> get.get().ordinal();
      s.select = index -> {
         for (int i = 0; i < values.length && get.get() != values[index]; i++) {
            cycle.run();
         }
      };
      s.value = () -> label.apply(get.get());
      return s;
   }

   private static Setting make(SettingsCatalog.Entry entry, Host host, String worldId) {
      BooleanSupplier minimapOn = VoxyMapSettings::minimapEnabled;
      BooleanSupplier waypointsOn = VoxyMapSettings::waypointsEnabled;
      Setting s;
      switch (entry) {
         case PAUSE -> s = toggle(entry, VoxyMapSettings::pauseSingleplayer, VoxyMapSettings::togglePauseSingleplayer);
         case CLASSIC_CONTROLS -> s = toggle(entry, VoxyMapSettings::classicControls, VoxyMapSettings::toggleClassicControls);
         case ORTHO_2D -> {
            s = toggle(entry, VoxyMapSettings::ortho2D, VoxyMapSettings::toggleOrtho2D);
            s.enabled = () -> !VoxyMapSettings.classicControls();
         }
         case SPEED -> {
            s = new Setting(entry, Kind.STEPPER);
            s.value = () -> String.format(Locale.ROOT, "%.2f×", VoxyMapSettings.cameraSpeedMultiplier());
            s.minus = () -> VoxyMapSettings.changeCameraSpeed(-0.25);
            s.plus = () -> VoxyMapSettings.changeCameraSpeed(0.25);
         }
         case FOOTSTEPS -> s = toggle(entry, VoxyMapSettings::footstepsEnabled, VoxyMapSettings::toggleFootsteps);
         case DETECT_VILLAGES -> s = toggle(entry, VoxyMapSettings::detectVillages, VoxyMapSettings::toggleDetectVillages);
         case OBJECT_OVERLAY -> s = toggle(entry, VoxyMapSettings::objectOverlay, VoxyMapSettings::toggleObjectOverlay);
         case FOOTSTEP_FADE -> {
            s = choice(
               entry,
               VoxyMapSettings.FootstepFadeSpeed.class,
               VoxyMapSettings::footstepFadeSpeed,
               VoxyMapSettings::cycleFootstepFadeSpeed,
               v -> t(v.translationKey())
            );
            s.enabled = VoxyMapSettings::footstepsEnabled;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.footsteps";
         }
         case HOVERED_BIOME -> s = toggle(entry, VoxyMapSettings::hoveredBiomeShown, VoxyMapSettings::toggleHoveredBiomeShown);
         case MAP_COORDINATES -> s = toggle(entry, VoxyMapSettings::mapCoordinatesShown, VoxyMapSettings::toggleMapCoordinatesShown);
         case TERRAIN_SLOPES -> s = choice(
            entry, VoxyMapSettings.TerrainSlopes.class, VoxyMapSettings::terrainSlopes, VoxyMapSettings::cycleTerrainSlopes, v -> t(v.translationKey())
         );
         case TERRAIN_DEPTH -> s = toggle(entry, VoxyMapSettings::terrainDepth, VoxyMapSettings::toggleTerrainDepth);
         case BIOME_BLENDING -> s = choice(
            entry, VoxyMapSettings.BiomeBlending.class, VoxyMapSettings::biomeBlending, VoxyMapSettings::cycleBiomeBlending, v -> t(v.translationKey())
         );
         case WATER_TRANSPARENCY -> s = toggle(entry, VoxyMapSettings::waterTransparency, VoxyMapSettings::toggleWaterTransparency);
         case STAINED_GLASS -> s = toggle(entry, VoxyMapSettings::stainedGlassDisplayed, VoxyMapSettings::toggleStainedGlass);
         case FLOWERS -> s = toggle(entry, VoxyMapSettings::flowersDisplayed, VoxyMapSettings::toggleFlowers);
         case ADJUST_SHORT_BLOCKS -> s = toggle(entry, VoxyMapSettings::adjustHeightForShortBlocks, VoxyMapSettings::toggleAdjustHeightForShortBlocks);
         case MAP_LIGHTING -> s = toggle(entry, VoxyMapSettings::mapLighting, VoxyMapSettings::toggleMapLighting);
         case CAVE_MODE_DEPTH -> {
            s = new Setting(entry, Kind.STEPPER);
            s.value = () -> Integer.toString(VoxyMapSettings.caveModeDepth());
            s.minus = () -> VoxyMapSettings.changeCaveModeDepth(-5);
            s.plus = () -> VoxyMapSettings.changeCaveModeDepth(5);
         }
         case TIME_OF_DAY -> s = choice(
            entry, VoxyMapSettings.TimeOfDay.class, VoxyMapSettings::timeOfDayMode, VoxyMapSettings::cycleTimeOfDayMode, v -> t(v.translationKey())
         );
         case FOG_SUPPRESSION -> {
            s = choice(
               entry, VoxyMapSettings.FogSuppression.class, VoxyMapSettings::fogSuppressionMode, VoxyMapSettings::cycleFogSuppression, v -> t(v.translationKey())
            );
            s.valueColor = () -> switch (VoxyMapSettings.fogSuppressionMode()) {
               case ALWAYS -> Ui.GREEN.main();
               case NETHER_ONLY -> Ui.AMBER.main();
               case OFF -> Ui.RED.main();
            };
         }
         case UI_DESIGN -> s = choice(
            entry, VoxyMapSettings.UiDesign.class, VoxyMapSettings::uiDesign, VoxyMapSettings::cycleUiDesign, v -> t(v.translationKey())
         );
         case TELEPORT_COMMAND -> {
            s = new Setting(entry, Kind.TEXT);
            s.value = () -> {
               String command = VoxyMapSettings.serverTeleportCommand();
               return command.isEmpty() ? t("screen.voxymapaddon.settings.teleportcommand.off") : command;
            };
            s.action = host::editTeleportCommand;
            s.reset = () -> VoxyMapSettings.setServerTeleportCommand(dev.aell.voxymapaddon.client.map.TeleportCommand.DEFAULT_SERVER_TEMPLATE);
         }
         case SMOOTH_HORIZON -> s = toggle(entry, VoxyMapSettings::smoothHorizon, VoxyMapSettings::toggleSmoothHorizon);
         case FOCUS_SIZE -> {
            s = new Setting(entry, Kind.STEPPER);
            s.value = () -> String.format(Locale.ROOT, "%.0f px", VoxyMapSettings.focusSize());
            s.minus = () -> VoxyMapSettings.setFocusSize(VoxyMapSettings.focusSize() - 10.0, true);
            s.plus = () -> VoxyMapSettings.setFocusSize(VoxyMapSettings.focusSize() + 10.0, true);
         }
         case SCREENSHOT -> s = choice(
            entry, VoxyMapSettings.ScreenshotContent.class, VoxyMapSettings::screenshotContent, VoxyMapSettings::cycleScreenshotContent, v -> t(v.translationKey())
         );
         case SPATIAL_GUI_FLAT_MAP -> s = toggle(entry, VoxyMapSettings::spatialGuiFlatMap, VoxyMapSettings::toggleSpatialGuiFlatMap);
         case SPATIAL_GUI_3D -> {
            s = toggle(entry, VoxyMapSettings::windowMap3d, VoxyMapSettings::toggleWindowMap3d);
            s.enabled = VoxyMapSettings::spatialGuiFlatMap;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.spatial";
         }
         case PLAYER_ARROW_MODE -> s = choice(
            entry, VoxyMapSettings.PlayerArrowMode.class, VoxyMapSettings::playerArrowMode, VoxyMapSettings::cyclePlayerArrowMode, v -> t(v.translationKey())
         );
         case PLAYER_AVATARS -> s = choice(
            entry, VoxyMapSettings.MarkerVisibility.class, VoxyMapSettings::playerAvatarsMode, VoxyMapSettings::cyclePlayerAvatarsMode, v -> t(v.translationKey())
         );
         case PLAYER_NAMES -> s = choice(
            entry, VoxyMapSettings.MarkerVisibility.class, VoxyMapSettings::playerNamesMode, VoxyMapSettings::cyclePlayerNamesMode, v -> t(v.translationKey())
         );
         case MOB_NAMES -> s = choice(
            entry, VoxyMapSettings.MobNamesMode.class, VoxyMapSettings::mobNamesMode, VoxyMapSettings::cycleMobNamesMode, v -> t(v.translationKey())
         );
         case MAP_MARKER_SCALE -> s = choice(
            entry, VoxyMapSettings.MapElementScale.class, VoxyMapSettings::mapMarkerScale, VoxyMapSettings::cycleMapMarkerScale, VoxyMapSettings.MapElementScale::label
         );
         case MAP_3D_ENTITIES -> s = choice(
            entry, VoxyMapSettings.Map3dEntities.class, VoxyMapSettings::map3dEntities, VoxyMapSettings::cycleMap3dEntities, v -> t(v.translationKey())
         );
         case MAP_UI_SCALE -> s = choice(
            entry, VoxyMapSettings.MapElementScale.class, VoxyMapSettings::mapUiScale, VoxyMapSettings::cycleMapUiScale, VoxyMapSettings.MapElementScale::label
         );
         case MAP_INFO_POS -> s = choice(
            entry, VoxyMapSettings.MapHudPosition.class, VoxyMapSettings::mapInfoPosition, VoxyMapSettings::cycleMapInfoPosition, v -> t(v.translationKey())
         );
         case MAP_TOOLS_POS -> s = choice(
            entry, VoxyMapSettings.MapSidePosition.class, VoxyMapSettings::mapToolsPosition, VoxyMapSettings::cycleMapToolsPosition, v -> t(v.translationKey())
         );
         case MAP_PLAYER_LIST_POS -> s = choice(
            entry, VoxyMapSettings.MapPlayerListMode.class, VoxyMapSettings::mapPlayerListPosition, VoxyMapSettings::cycleMapPlayerListPosition, v -> t(v.translationKey())
         );
         case MAP_COMPASS_POS -> s = choice(
            entry, VoxyMapSettings.MapCompassPosition.class, VoxyMapSettings::mapCompassPosition, VoxyMapSettings::cycleMapCompassPosition, v -> t(v.translationKey())
         );
         case MAP_ZOOM_BUTTONS -> s = toggle(entry, VoxyMapSettings::zoomButtonsShown, VoxyMapSettings::toggleZoomButtonsShown);
         case WAYPOINTS -> s = toggle(entry, waypointsOn, VoxyMapSettings::toggleWaypointsVisible);
         case WAYPOINTS_OTHER_DIMENSION -> {
            s = toggle(entry, VoxyMapSettings::otherDimensionWaypoints, VoxyMapSettings::toggleOtherDimensionWaypoints);
            s.enabled = waypointsOn;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.waypoints";
         }
         case DEATH_POINTS -> s = toggle(entry, VoxyMapSettings::deathPointsEnabled, VoxyMapSettings::toggleDeathPoints);
         case VIEW_DIRECTION -> s = choice(
            entry, VoxyMapSettings.ViewCones.class, VoxyMapSettings::viewCones, VoxyMapSettings::cycleViewCones, v -> t(v.translationKey())
         );
         case SERVER_PLAYERS -> s = toggle(entry, ServerMapIntegration.get()::playersSettingOn, ServerMapIntegration.get()::togglePlayersSetting);
         case SERVER_FLAGS -> s = toggle(entry, ServerMapIntegration.get()::flagsSettingOn, ServerMapIntegration.get()::toggleFlagsSetting);
         case SERVER_MAP -> {
            // выбор карты мира сервера: варианты и переключение даёт интеграция
            ServerMapIntegration integration = ServerMapIntegration.get();
            s = new Setting(entry, Kind.CHOICE);
            s.options = integration::mapChoiceLabels;
            s.selected = () -> integration.mapChoiceIndex(worldId);
            s.select = index -> {
               int count = integration.mapChoiceLabels().size();
               for (int i = 0; i < count && integration.mapChoiceIndex(worldId) != index; i++) {
                  integration.cycleMapChoice(worldId);
               }
            };
            s.value = () -> {
               List<String> labels = integration.mapChoiceLabels();
               int index = integration.mapChoiceIndex(worldId);
               return index >= 0 && index < labels.size() ? labels.get(index) : "";
            };
         }
         case SCHEMATICS -> s = toggle(entry, VoxyMapSettings::schematicsEnabled, VoxyMapSettings::toggleSchematics);
         case NEW_WAYPOINT_DISPLAY -> s = choice(
            entry, dev.aell.voxymapaddon.client.map.WaypointDisplay.class, VoxyMapSettings::newWaypointDisplay, VoxyMapSettings::cycleNewWaypointDisplay, v -> t(v.translationKey())
         );
         case WAYPOINT_SHAPE -> s = choice(
            entry, VoxyMapSettings.WaypointIconShape.class, VoxyMapSettings::waypointIconShape, VoxyMapSettings::cycleWaypointIconShape, v -> t(v.translationKey())
         );
         case WAYPOINT_SIZE -> s = choice(
            entry, VoxyMapSettings.WaypointIconSize.class, VoxyMapSettings::waypointIconSize, VoxyMapSettings::cycleWaypointIconSize, v -> t(v.translationKey())
         );
         case WAYPOINT_LABELS -> s = choice(
            entry, VoxyMapSettings.WaypointLabelMode.class, VoxyMapSettings::waypointLabelMode, VoxyMapSettings::cycleWaypointLabelMode, v -> t(v.translationKey())
         );
         case WAYPOINT_LABEL_STYLE -> {
            s = choice(
               entry, VoxyMapSettings.WaypointLabelStyle.class, VoxyMapSettings::waypointLabelStyle, VoxyMapSettings::cycleWaypointLabelStyle, v -> t(v.translationKey())
            );
            s.enabled = () -> VoxyMapSettings.waypointLabelMode() != VoxyMapSettings.WaypointLabelMode.OFF;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.labels";
         }
         case WAYPOINT_LABEL_SCALE -> {
            s = choice(
               entry, VoxyMapSettings.WaypointLabelScale.class, VoxyMapSettings::waypointLabelScale, VoxyMapSettings::cycleWaypointLabelScale, VoxyMapSettings.WaypointLabelScale::label
            );
            s.enabled = () -> VoxyMapSettings.waypointLabelMode() != VoxyMapSettings.WaypointLabelMode.OFF;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.labels";
         }
         case WAYPOINT_DISTANCE -> s = toggle(entry, VoxyMapSettings::waypointDistanceShown, VoxyMapSettings::toggleWaypointDistanceShown);
         case WAYPOINT_RANGE -> s = choice(entry, VoxyMapSettings.WaypointRange.class, VoxyMapSettings::waypointRange, VoxyMapSettings::cycleWaypointRange, SettingsModel::rangeLabel);
         case WAYPOINT_BEAMS -> s = toggle(entry, VoxyMapSettings::waypointBeams, VoxyMapSettings::toggleWaypointBeams);
         case MINIMAP -> s = toggle(entry, minimapOn, VoxyMapSettings::toggleMinimap);
         case MINIMAP_3D -> s = toggle(entry, VoxyMapSettings::minimap3D, VoxyMapSettings::toggleMinimap3D);
         case MINIMAP_ROTATE -> s = toggle(entry, VoxyMapSettings::minimapRotates, VoxyMapSettings::toggleMinimapRotates);
         case MINIMAP_COLORS -> s = choice(
            entry, VoxyMapSettings.MinimapColors.class, VoxyMapSettings::minimapColors, VoxyMapSettings::cycleMinimapColors, v -> t(v.translationKey())
         );
         case MINIMAP_SHAPE -> s = choice(
            entry, VoxyMapSettings.MinimapShape.class, VoxyMapSettings::minimapShape, VoxyMapSettings::cycleMinimapShape, v -> t(v.translationKey())
         );
         case MINIMAP_SIZE -> s = choice(
            entry, VoxyMapSettings.MinimapSize.class, VoxyMapSettings::minimapSize, VoxyMapSettings::cycleMinimapSize, v -> t(v.translationKey())
         );
         case MINIMAP_CORNER -> s = choice(
            entry, VoxyMapSettings.MinimapCorner.class, VoxyMapSettings::minimapCorner, VoxyMapSettings::cycleMinimapCorner, v -> t(v.translationKey())
         );
         case MINIMAP_ZOOM -> {
            s = new Setting(entry, Kind.CHOICE);
            double[] levels = VoxyMapSettings.MINIMAP_ZOOM_LEVELS;
            s.options = () -> {
               List<String> labels = new ArrayList<>();
               for (double z : levels) {
                  labels.add(z == Math.rint(z) ? "×" + (int)z : "×" + z);
               }

               return labels;
            };
            s.selected = () -> {
               double now = VoxyMapSettings.minimapPixelsPerBlock();
               int best = 0;
               for (int i = 0; i < levels.length; i++) {
                  if (Math.abs(levels[i] - now) < Math.abs(levels[best] - now)) {
                     best = i;
                  }
               }

               return best;
            };
            s.select = index -> VoxyMapSettings.zoomMinimap(index - s.selected.getAsInt());
            s.value = () -> s.options.get().get(s.selected.getAsInt());
         }
         case MINIMAP_MOVE -> {
            s = new Setting(entry, Kind.ACTION);
            s.value = () -> t("screen.voxymapaddon.settings.minimapmove.open");
            s.action = host::openMinimapLayout;
         }
         case MINIMAP_OPACITY -> s = choice(
            entry, VoxyMapSettings.MinimapOpacity.class, VoxyMapSettings::minimapOpacity, VoxyMapSettings::cycleMinimapOpacity, v -> t(v.translationKey())
         );
         case MINIMAP_NIGHT -> s = toggle(entry, VoxyMapSettings::minimapNightShading, VoxyMapSettings::toggleMinimapNightShading);
         case MINIMAP_CAVE -> s = choice(
            entry, VoxyMapSettings.CaveMode.class, VoxyMapSettings::caveMode, VoxyMapSettings::cycleCaveMode, v -> t(v.translationKey())
         );
         case MINIMAP_FOLLOW_MAP -> s = toggle(entry, VoxyMapSettings::minimapFollowsMap, VoxyMapSettings::toggleMinimapFollowsMap);
         case MINIMAP_SCREENS -> s = choice(
            entry, VoxyMapSettings.ScreenVisibility.class, VoxyMapSettings::minimapScreenVisibility, VoxyMapSettings::cycleMinimapScreenVisibility, v -> t(v.translationKey())
         );
         case CHUNK_GRID -> s = toggle(entry, VoxyMapSettings::chunkGridEnabled, VoxyMapSettings::toggleChunkGrid);
         case MAP_GRID -> s = toggle(entry, VoxyMapSettings::mapGridEnabled, VoxyMapSettings::toggleMapGrid);
         case MAP_GRID_SCALE -> {
            s = choice(entry, VoxyMapSettings.MapGridScale.class, VoxyMapSettings::mapGridScale, VoxyMapSettings::cycleMapGridScale, VoxyMapSettings.MapGridScale::label);
            s.enabled = VoxyMapSettings::mapGridEnabled;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.mapgrid";
         }
         case MAP_SELECT_SHIMMER -> s = toggle(entry, VoxyMapSettings::mapSelectShimmer, VoxyMapSettings::toggleMapSelectShimmer);
         case MAP_MARK_HOLOGRAMS -> s = toggle(entry, VoxyMapSettings::mapMarkHolograms, VoxyMapSettings::toggleMapMarkHolograms);
         case MAP_MARKS_CLEAR -> {
            s = new Setting(entry, Kind.ACTION);
            s.value = () -> Component.translatable("screen.voxymapaddon.settings.mapmarks.clear.button",
               dev.aell.voxymapaddon.client.map.MapMarks.forWorld(worldId).size()).getString();
            s.action = () -> dev.aell.voxymapaddon.client.map.MapMarks.removeAll(worldId);
            s.enabled = () -> worldId != null && !dev.aell.voxymapaddon.client.map.MapMarks.forWorld(worldId).isEmpty();
         }
         case MAP_GRID_COLOR -> {
            // подпись значения — сам цвет: «#FF3030» рисуется этим цветом
            s = new Setting(entry, Kind.TEXT);
            s.value = () -> VoxyMapSettings.colorHex(VoxyMapSettings.mapGridColor());
            s.valueColor = () -> VoxyMapSettings.mapGridColor() | 0xFF000000;
            s.action = host::editMapGridColor;
            s.reset = VoxyMapSettings::resetMapGridColor;
            s.enabled = VoxyMapSettings::mapGridEnabled;
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.mapgrid";
         }
         case INFO_COORDINATES, INFO_NETHER_COORDINATES, INFO_BIOME, INFO_LIGHT, INFO_TIME, INFO_CHUNK, INFO_FACING ->
            s = toggle(entry, () -> VoxyMapSettings.infoLineShown(entry.infoLine()), () -> VoxyMapSettings.toggleInfoLine(entry.infoLine()));
         case RADAR_HOSTILE, RADAR_NEUTRAL, RADAR_PASSIVE, RADAR_ITEMS, RADAR_PLAYERS -> {
            s = toggle(entry, () -> VoxyMapSettings.radarShows(entry.radarCategory()), () -> VoxyMapSettings.toggleRadarCategory(entry.radarCategory()));
            s.accent = new Accent(single(entry.radarCategory().color()));
         }
         case RADAR_ICONS -> s = choice(
            entry, VoxyMapSettings.RadarIcons.class, VoxyMapSettings::radarIcons, VoxyMapSettings::cycleRadarIcons, v -> t(v.translationKey())
         );
         case OVERLAY_SLIME, OVERLAY_LIGHT, OVERLAY_BIOMES -> {
            s = toggle(entry, () -> VoxyMapSettings.overlayShown(entry.mapOverlay()), () -> VoxyMapSettings.toggleOverlay(entry.mapOverlay()));
            if (entry == SettingsCatalog.Entry.OVERLAY_SLIME) {
               s.hint = () -> slimeSeedMissing() ? t("screen.voxymapaddon.settings.overlay.slime.no_seed") : null;
            }
         }
         case KEY_OPEN_MAP, KEY_MINIMAP_ZOOM, KEY_MINIMAP_ZOOM_IN, KEY_MINIMAP_ZOOM_OUT, KEY_ADD_WAYPOINT, KEY_WAYPOINT_LIST, KEY_TEMPORARY_WAYPOINT ->
            s = keyRow(entry);
         case SYNC_ADDRESS -> {
            s = new Setting(entry, Kind.TEXT);
            s.value = () -> {
               String address = worldId != null ? WaypointSyncSettings.address(worldId) : null;
               return address != null ? address : t("screen.voxymapaddon.settings.sync.not_set");
            };
            s.action = host::editSyncAddress;
         }
         case SYNC_PASSWORD -> {
            s = new Setting(entry, Kind.TEXT);
            s.value = () -> {
               String password = worldId != null ? WaypointSyncSettings.password(worldId) : null;
               return password != null ? "•".repeat(Math.min(password.length(), 12)) : t("screen.voxymapaddon.settings.sync.not_set");
            };
            s.action = host::editSyncPassword;
         }
         case SYNC_STATUS -> {
            s = new Setting(entry, Kind.STATUS);
            s.value = () -> syncLabel(worldId);
            s.valueColor = () -> syncColor(worldId);
         }
         case SERVER_WORLDS -> {
            s = new Setting(entry, Kind.ACTION);
            s.value = () -> net.minecraft.network.chat.Component.translatable("screen.voxymapaddon.settings.worlds.open").getString();
            s.action = host::openWorlds;
            s.enabled = ServerMapIntegration.get()::worldsAvailable;
            s.disabledHintKey = "screen.voxymapaddon.settings.worlds.none";
         }
         case MAP_SHARE -> {
            s = new Setting(entry, Kind.ACTION);
            s.value = () -> mapShareValue(worldId);
            s.action = host::shareMap;
            // обмен картой передаёт секции мира Voxy
            s.enabled = () -> dev.aell.voxymapaddon.client.map.VoxyPresence.voxy() && worldId != null && WaypointSyncSettings.address(worldId) != null;
            s.disabledHintKey = dev.aell.voxymapaddon.client.map.VoxyPresence.voxy() ? "screen.voxymapaddon.settings.needs.sync" : "screen.voxymapaddon.settings.needs.voxy";
         }
         case MAP_RECEIVE -> {
            s = new Setting(entry, Kind.ACTION);
            s.value = () -> mapReceiveValue(worldId);
            s.action = host::receiveMap;
            s.rightAction = () -> {
               if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                  return;
               }

               if (MapShareClient.receiveStatus() == MapShareClient.ReceiveStatus.AWAITING_CONFIRMATION) {
                  MapShareClient.declineReceive();
               } else if (MapShareClient.receiveStatus() == MapShareClient.ReceiveStatus.RECEIVING
                  || MapShareClient.receiveStatus() == MapShareClient.ReceiveStatus.CONNECTING) {
                  MapShareClient.stopReceiving();
               }
            };
            s.enabled = () -> dev.aell.voxymapaddon.client.map.VoxyPresence.voxy() && worldId != null && WaypointSyncSettings.address(worldId) != null;
            s.disabledHintKey = dev.aell.voxymapaddon.client.map.VoxyPresence.voxy() ? "screen.voxymapaddon.settings.needs.sync" : "screen.voxymapaddon.settings.needs.voxy";
         }
         case DIAGNOSTICS -> {
            s = new Setting(entry, Kind.STATUS);
            s.value = () -> t(diagnosticsKey());
            s.valueColor = () -> diagnosticsKey().endsWith(".ok") ? Ui.GREEN.main() : Ui.AMBER.main();
         }
         default -> s = null;
      }

      if (s != null) {
         applyDependencies(entry, s, minimapOn);
      }

      return s;
   }

   /** Зависимости: всё про миникарту живёт только при включённой миникарте (радар работает и на большой карте). */
   private static void applyDependencies(SettingsCatalog.Entry entry, Setting s, BooleanSupplier minimapOn) {
      boolean needsMinimap = (entry.group() == SettingsCatalog.Group.MINIMAP && entry != SettingsCatalog.Entry.MINIMAP)
         || entry.group() == SettingsCatalog.Group.INFO
         || entry == SettingsCatalog.Entry.MINIMAP_MOVE;
      if (needsMinimap) {
         BooleanSupplier own = s.enabled;
         s.enabled = () -> minimapOn.getAsBoolean() && own.getAsBoolean();
         if (s.disabledHintKey == null) {
            s.disabledHintKey = "screen.voxymapaddon.settings.needs.minimap";
         }
      }
   }

   private static Ui.Accent single(int argb) {
      return new Ui.Accent(Ui.lighten(argb, 0.35F), argb, Ui.darken(argb, 0.3F));
   }

   // ------------------------------------------------------------------ тексты значений

   static String rangeLabel(VoxyMapSettings.WaypointRange range) {
      return range.unlimited()
         ? t("screen.voxymapaddon.settings.waypointrange.unlimited")
         : Component.translatable("screen.voxymapaddon.waypoints.distance", new Object[]{range.blocks()}).getString();
   }

   private static boolean slimeSeedMissing() {
      return VoxyMapSettings.overlayShown(MapOverlay.SLIME_CHUNKS) && !MinimapOverlays.slimeSeedKnown(Minecraft.getInstance());
   }

   private static String diagnosticsKey() {
      if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return "screen.voxymapaddon.diagnostics.no_voxy";
      } else if (!GraphicsBackend.rawGl()) {
         return "screen.voxymapaddon.diagnostics.vulkan";
      } else if (!VoxyShaderPatcher.isSupported()) {
         return "screen.voxymapaddon.diagnostics.shader_unsupported";
      } else {
         return !OreMaskController.isSupported() ? "screen.voxymapaddon.diagnostics.ore_mask_unsupported" : "screen.voxymapaddon.diagnostics.ok";
      }
   }

   private static WaypointManager.SyncStatus syncStatus(String worldId) {
      return worldId != null ? WaypointManager.syncStatus(worldId) : WaypointManager.SyncStatus.DISABLED;
   }

   private static String syncLabel(String worldId) {
      return t(switch (syncStatus(worldId)) {
         case DISABLED -> "screen.voxymapaddon.settings.sync.status.disabled";
         case READ_ONLY -> "screen.voxymapaddon.settings.sync.status.read_only";
         case SYNCING -> "screen.voxymapaddon.settings.sync.status.syncing";
         case OK -> "screen.voxymapaddon.settings.sync.status.ok";
         case ERROR -> "screen.voxymapaddon.settings.sync.status.error";
      });
   }

   private static int syncColor(String worldId) {
      return switch (syncStatus(worldId)) {
         case DISABLED -> Ui.TEXT_3;
         case READ_ONLY -> Ui.AMBER.main();
         case SYNCING -> Ui.BLUE.main();
         case OK -> Ui.GREEN.main();
         case ERROR -> Ui.RED.main();
      };
   }

   private static String size(long bytes) {
      double megabytes = bytes / 1048576.0;
      return String.format(Locale.ROOT, megabytes < 10.0 ? "%.1f" : "%.0f", megabytes);
   }

   private static String mapShareValue(String worldId) {
      String notSet = t("screen.voxymapaddon.settings.sync.not_set");
      String address = worldId != null ? WaypointSyncSettings.address(worldId) : null;
      if (address == null || !dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return notSet;
      } else if (!MapShareClient.isSharing()) {
         return t("screen.voxymapaddon.mapshare.start");
      } else {
         return MapShareClient.shareCode()
            + ": "
            + switch (MapShareClient.shareStatus()) {
               case WAITING -> Component.translatable("screen.voxymapaddon.mapshare.waiting", new Object[]{MapShareClient.shareCompletedCount()}).getString();
               case AWAITING_CONFIRMATION -> Component.translatable("screen.voxymapaddon.mapshare.awaiting_confirmation", new Object[]{size(MapShareClient.shareEstimatedBytes())}).getString();
               case SENDING -> {
                  int sent = MapShareClient.shareSectionsSentThisAttempt();
                  int total = MapShareClient.shareSectionsTotalThisAttempt();
                  yield total > 0
                     ? Component.translatable("screen.voxymapaddon.mapshare.sending", new Object[]{sent, total, (int)Math.min(100L, 100L * sent / total)}).getString()
                     : Component.translatable("screen.voxymapaddon.mapshare.sending_unknown", new Object[]{sent}).getString();
               }
               case ERROR -> t("screen.voxymapaddon.mapshare.error");
               case IDLE -> "";
            };
      }
   }

   private static String mapReceiveValue(String worldId) {
      String notSet = t("screen.voxymapaddon.settings.sync.not_set");
      String address = worldId != null ? WaypointSyncSettings.address(worldId) : null;
      if (address == null || !dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return notSet;
      }

      return switch (MapShareClient.receiveStatus()) {
         case IDLE -> t("screen.voxymapaddon.mapshare.get");
         case CONNECTING -> t("screen.voxymapaddon.mapshare.connecting");
         case AWAITING_CONFIRMATION -> Component.translatable("screen.voxymapaddon.mapshare.confirm_receive", new Object[]{size(MapShareClient.receiveEstimatedBytes())}).getString();
         case RECEIVING -> {
            int done = MapShareClient.receiveImportedCount() + MapShareClient.receiveSkippedCount();
            int total = MapShareClient.receiveTotalCount();
            yield total > 0
               ? Component.translatable("screen.voxymapaddon.mapshare.receiving", new Object[]{done, total, (int)Math.min(100L, 100L * done / total)}).getString()
               : Component.translatable("screen.voxymapaddon.mapshare.receiving_unknown", new Object[]{done}).getString();
         }
         case DONE -> Component.translatable("screen.voxymapaddon.mapshare.done", new Object[]{MapShareClient.receiveImportedCount(), MapShareClient.receiveSkippedCount()}).getString();
         case ERROR -> t("screen.voxymapaddon.mapshare.error");
      };
   }
}
