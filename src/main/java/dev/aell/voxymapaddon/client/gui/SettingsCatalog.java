package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.MapOverlay;
import dev.aell.voxymapaddon.client.map.MinimapInfoLine;
import dev.aell.voxymapaddon.client.map.RadarCategory;
import java.util.ArrayList;
import java.util.List;

public final class SettingsCatalog {
   private SettingsCatalog() {
   }

   public static List<SettingsCatalog.Section> sections(boolean inWorld, boolean inMap, boolean onServer) {
      return sections(inWorld, inMap, onServer, true);
   }

   public static List<SettingsCatalog.Section> sections(boolean inWorld, boolean inMap, boolean onServer, boolean playerMarkersBuiltIn) {
      return sections(inWorld, inMap, onServer, playerMarkersBuiltIn, true);
   }

   public static List<SettingsCatalog.Section> sections(
      boolean inWorld, boolean inMap, boolean onServer, boolean playerMarkersBuiltIn, boolean schematicsInstalled
   ) {
      return sections(inWorld, inMap, onServer, playerMarkersBuiltIn, schematicsInstalled, true);
   }

   public static List<SettingsCatalog.Section> sections(
      boolean inWorld, boolean inMap, boolean onServer, boolean playerMarkersBuiltIn, boolean schematicsInstalled, boolean spatialGuiInstalled
   ) {
      List<SettingsCatalog.Section> sections = new ArrayList<>();
      // без интеграции с сервером (публичная сборка) пункты миров, флагов и чужих игроков скрыты
      boolean integrationPresent = dev.aell.voxymapaddon.client.integration.ServerMapIntegration.get().present();

      for (SettingsCatalog.Group group : SettingsCatalog.Group.values()) {
         List<SettingsCatalog.Entry> entries = new ArrayList<>();

         for (SettingsCatalog.Entry entry : SettingsCatalog.Entry.values()) {
            if (entry.group == group
               && (!entry.serverOnly || (onServer && integrationPresent))
               && (entry != SettingsCatalog.Entry.SERVER_WORLDS || integrationPresent)
               && (entry != SettingsCatalog.Entry.SERVER_PLAYERS || playerMarkersBuiltIn)
               && (entry != SettingsCatalog.Entry.SCHEMATICS || schematicsInstalled)
               && (entry != SettingsCatalog.Entry.SPATIAL_GUI_FLAT_MAP && entry != SettingsCatalog.Entry.SPATIAL_GUI_3D || spatialGuiInstalled)) {
               boolean var10000 = switch (entry.availability) {
                  case EVERYWHERE -> true;
                  case IN_WORLD -> {
                     if (!inWorld && !inMap) {
                        yield false;
                     }

                     yield true;
                  }
                  case IN_MAP -> inMap;
               };

               boolean available = var10000;
               if (available) {
                  entries.add(entry);
               }
            }
         }

         if (!entries.isEmpty()) {
            sections.add(new SettingsCatalog.Section(group, List.copyOf(entries)));
         }
      }

      return List.copyOf(sections);
   }

   public static enum Availability {
      EVERYWHERE,
      IN_WORLD,
      IN_MAP;
   }

   public static enum Entry {
      // 1. Карта: поведение, подсказки, оформление интерфейса
      PAUSE(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.pause", SettingsCatalog.Availability.EVERYWHERE, false),
      SPEED(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.speed", SettingsCatalog.Availability.EVERYWHERE, false),
      CLASSIC_CONTROLS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.classiccontrols", SettingsCatalog.Availability.EVERYWHERE, false),
      ORTHO_2D(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.ortho2d", SettingsCatalog.Availability.EVERYWHERE, false),
      FOOTSTEPS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.footsteps", SettingsCatalog.Availability.EVERYWHERE, false),
      DETECT_VILLAGES(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.detect_villages", SettingsCatalog.Availability.EVERYWHERE, false),
      OBJECT_OVERLAY(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.object_overlay", SettingsCatalog.Availability.EVERYWHERE, false),
      FOOTSTEP_FADE(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.footstepfade", SettingsCatalog.Availability.EVERYWHERE, false),
      HOVERED_BIOME(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.hoveredbiome", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_COORDINATES(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.mapcoordinates", SettingsCatalog.Availability.EVERYWHERE, false),
      SCREENSHOT(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.screenshot", SettingsCatalog.Availability.EVERYWHERE, false),
      SPATIAL_GUI_FLAT_MAP(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.spatialgui", SettingsCatalog.Availability.EVERYWHERE, false),
      SPATIAL_GUI_3D(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.spatialgui3d", SettingsCatalog.Availability.EVERYWHERE, false),
      UI_DESIGN(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.uidesign", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_UI_SCALE(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.mapuiscale", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_INFO_POS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.mapinfopos", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_TOOLS_POS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.maptoolspos", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_PLAYER_LIST_POS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.mapplayerlistpos", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_COMPASS_POS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.mapcompasspos", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_ZOOM_BUTTONS(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.zoombuttons", SettingsCatalog.Availability.EVERYWHERE, false),
      TELEPORT_COMMAND(SettingsCatalog.Group.GENERAL, "screen.voxymapaddon.settings.teleportcommand", SettingsCatalog.Availability.EVERYWHERE, false),

      // 2. Рельеф: вид поверхности, свет, пещеры
      TERRAIN_SLOPES(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.terrainslopes", SettingsCatalog.Availability.EVERYWHERE, false),
      TERRAIN_DEPTH(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.terraindepth", SettingsCatalog.Availability.EVERYWHERE, false),
      BIOME_BLENDING(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.biomeblending", SettingsCatalog.Availability.EVERYWHERE, false),
      WATER_TRANSPARENCY(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.watertransparency", SettingsCatalog.Availability.EVERYWHERE, false),
      STAINED_GLASS(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.stainedglass", SettingsCatalog.Availability.EVERYWHERE, false),
      FLOWERS(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.flowers", SettingsCatalog.Availability.EVERYWHERE, false),
      ADJUST_SHORT_BLOCKS(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.shortblocks", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_LIGHTING(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.maplighting", SettingsCatalog.Availability.EVERYWHERE, false),
      CAVE_MODE_DEPTH(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.cavemodedepth", SettingsCatalog.Availability.EVERYWHERE, false),
      TIME_OF_DAY(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.timeofday", SettingsCatalog.Availability.EVERYWHERE, false),
      FOG_SUPPRESSION(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.fogsuppression", SettingsCatalog.Availability.EVERYWHERE, false),
      SMOOTH_HORIZON(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.smoothhorizon", SettingsCatalog.Availability.EVERYWHERE, false),
      FOCUS_SIZE(SettingsCatalog.Group.LAYERS, "screen.voxymapaddon.settings.focus_size", SettingsCatalog.Availability.EVERYWHERE, false),

      // 3. Метки
      WAYPOINTS(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypoints", SettingsCatalog.Availability.EVERYWHERE, false),
      DEATH_POINTS(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.deathpoints", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINTS_OTHER_DIMENSION(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.otherdimension", SettingsCatalog.Availability.EVERYWHERE, false),
      NEW_WAYPOINT_DISPLAY(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.newwaypointdisplay", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_SHAPE(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointshape", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_SIZE(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointsize", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_LABELS(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointlabels", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_LABEL_STYLE(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointlabelstyle", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_LABEL_SCALE(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointlabelscale", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_DISTANCE(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointdistance", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_RANGE(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointrange", SettingsCatalog.Availability.EVERYWHERE, false),
      WAYPOINT_BEAMS(SettingsCatalog.Group.WAYPOINT_LOOK, "screen.voxymapaddon.settings.waypointbeams", SettingsCatalog.Availability.EVERYWHERE, false),

      // 4. Миникарта
      MINIMAP(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimap", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_3D(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimap3d", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_ROTATE(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimaprotate", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_SHAPE(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapshape", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_SIZE(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapsize", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_CORNER(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapcorner", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_MOVE(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapmove", SettingsCatalog.Availability.IN_WORLD, false),
      MINIMAP_ZOOM(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapzoom", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_OPACITY(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapopacity", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_COLORS(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapcolors", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_NIGHT(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapnight", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_CAVE(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.cavemode", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_FOLLOW_MAP(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapfollowsmap", SettingsCatalog.Availability.EVERYWHERE, false),
      MINIMAP_SCREENS(SettingsCatalog.Group.MINIMAP, "screen.voxymapaddon.settings.minimapscreens", SettingsCatalog.Availability.EVERYWHERE, false),

      // 5. Под миникартой: строки сведений
      INFO_COORDINATES(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.coordinates", MinimapInfoLine.COORDINATES),
      INFO_NETHER_COORDINATES(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.nether_coordinates", MinimapInfoLine.NETHER_COORDINATES),
      INFO_BIOME(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.biome", MinimapInfoLine.BIOME),
      INFO_LIGHT(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.light", MinimapInfoLine.LIGHT),
      INFO_TIME(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.time", MinimapInfoLine.TIME),
      INFO_CHUNK(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.chunk", MinimapInfoLine.CHUNK),
      INFO_FACING(SettingsCatalog.Group.INFO, "screen.voxymapaddon.settings.info.facing", MinimapInfoLine.FACING),

      // 6. Радар: игроки, мобы, значки
      PLAYER_ARROW_MODE(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.playerarrow", SettingsCatalog.Availability.EVERYWHERE, false),
      PLAYER_AVATARS(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.playeravatars", SettingsCatalog.Availability.EVERYWHERE, false),
      PLAYER_NAMES(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.playernames", SettingsCatalog.Availability.EVERYWHERE, false),
      MOB_NAMES(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.mobnames", SettingsCatalog.Availability.EVERYWHERE, false),
      RADAR_ICONS(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.radaricons", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_MARKER_SCALE(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.markerscale", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_3D_ENTITIES(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.map3dentities", SettingsCatalog.Availability.EVERYWHERE, false),
      VIEW_DIRECTION(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.viewdirection", SettingsCatalog.Availability.EVERYWHERE, false),
      RADAR_PLAYERS(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.radar.players", RadarCategory.PLAYERS),
      RADAR_HOSTILE(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.radar.hostile", RadarCategory.HOSTILE),
      RADAR_NEUTRAL(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.radar.neutral", RadarCategory.NEUTRAL),
      RADAR_PASSIVE(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.radar.passive", RadarCategory.PASSIVE),
      RADAR_ITEMS(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.radar.items", RadarCategory.ITEMS),
      SERVER_PLAYERS(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.serverplayers", SettingsCatalog.Availability.EVERYWHERE, true),
      SERVER_FLAGS(SettingsCatalog.Group.RADAR, "screen.voxymapaddon.settings.serverflags", SettingsCatalog.Availability.EVERYWHERE, true),

      // 7. Наложения на карту
      CHUNK_GRID(SettingsCatalog.Group.OVERLAYS, "screen.voxymapaddon.settings.chunkgrid", SettingsCatalog.Availability.EVERYWHERE, false),
      OVERLAY_SLIME(SettingsCatalog.Group.OVERLAYS, "screen.voxymapaddon.settings.overlay.slime", MapOverlay.SLIME_CHUNKS),
      OVERLAY_LIGHT(SettingsCatalog.Group.OVERLAYS, "screen.voxymapaddon.settings.overlay.light", MapOverlay.SPAWN_LIGHT),
      OVERLAY_BIOMES(SettingsCatalog.Group.OVERLAYS, "screen.voxymapaddon.settings.overlay.biomes", MapOverlay.BIOMES),
      SCHEMATICS(SettingsCatalog.Group.OVERLAYS, "screen.voxymapaddon.settings.schematics", SettingsCatalog.Availability.EVERYWHERE, false),

      // 7½. Карты: сетка ванильных карт и разметка мап-артов
      MAP_GRID(SettingsCatalog.Group.MAPS, "screen.voxymapaddon.settings.mapgrid", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_GRID_SCALE(SettingsCatalog.Group.MAPS, "screen.voxymapaddon.settings.mapgrid.scale", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_GRID_COLOR(SettingsCatalog.Group.MAPS, "screen.voxymapaddon.settings.mapgrid.color", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_SELECT_SHIMMER(SettingsCatalog.Group.MAPS, "screen.voxymapaddon.settings.mapgrid.shimmer", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_MARK_HOLOGRAMS(SettingsCatalog.Group.MAPS, "screen.voxymapaddon.settings.mapmarks.holograms", SettingsCatalog.Availability.EVERYWHERE, false),
      MAP_MARKS_CLEAR(SettingsCatalog.Group.MAPS, "screen.voxymapaddon.settings.mapmarks.clear", SettingsCatalog.Availability.EVERYWHERE, false),

      // 8. Клавиши (бинды мода; порядок = порядок VoxyMapClient.keyMappings())
      KEY_OPEN_MAP(SettingsCatalog.Group.KEYS, "key.voxymapaddon.open_map", SettingsCatalog.Availability.EVERYWHERE, false),
      KEY_MINIMAP_ZOOM(SettingsCatalog.Group.KEYS, "key.voxymapaddon.minimap_zoom", SettingsCatalog.Availability.EVERYWHERE, false),
      KEY_MINIMAP_ZOOM_IN(SettingsCatalog.Group.KEYS, "key.voxymapaddon.minimap_zoom_in", SettingsCatalog.Availability.EVERYWHERE, false),
      KEY_MINIMAP_ZOOM_OUT(SettingsCatalog.Group.KEYS, "key.voxymapaddon.minimap_zoom_out", SettingsCatalog.Availability.EVERYWHERE, false),
      KEY_ADD_WAYPOINT(SettingsCatalog.Group.KEYS, "key.voxymapaddon.add_waypoint", SettingsCatalog.Availability.EVERYWHERE, false),
      KEY_WAYPOINT_LIST(SettingsCatalog.Group.KEYS, "key.voxymapaddon.waypoint_list", SettingsCatalog.Availability.EVERYWHERE, false),
      KEY_TEMPORARY_WAYPOINT(SettingsCatalog.Group.KEYS, "key.voxymapaddon.temporary_waypoint", SettingsCatalog.Availability.EVERYWHERE, false),

      // 9. Сеть: синхронизация меток, обмен картой, карты серверных миров
      SYNC_ADDRESS(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.sync_address", SettingsCatalog.Availability.IN_WORLD, false),
      SYNC_PASSWORD(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.sync_password", SettingsCatalog.Availability.IN_WORLD, false),
      SYNC_STATUS(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.sync_status", SettingsCatalog.Availability.IN_WORLD, false),
      MAP_SHARE(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.map_share", SettingsCatalog.Availability.IN_MAP, false),
      MAP_RECEIVE(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.map_receive", SettingsCatalog.Availability.IN_MAP, false),
      SERVER_WORLDS(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.worlds", SettingsCatalog.Availability.IN_MAP, false),
      SERVER_MAP(SettingsCatalog.Group.SYNC, "screen.voxymapaddon.settings.servermap", SettingsCatalog.Availability.IN_WORLD, true),

      // 10. Диагностика
      DIAGNOSTICS(SettingsCatalog.Group.DIAGNOSTICS, "screen.voxymapaddon.settings.diagnostics", SettingsCatalog.Availability.EVERYWHERE, false);

      private final SettingsCatalog.Group group;
      private final String labelKey;
      private final SettingsCatalog.Availability availability;
      private final boolean serverOnly;
      private final MinimapInfoLine infoLine;
      private final RadarCategory radarCategory;
      private final MapOverlay mapOverlay;

      private Entry(SettingsCatalog.Group group, String labelKey, SettingsCatalog.Availability availability, boolean serverOnly) {
         this(group, labelKey, availability, serverOnly, null, null);
      }

      private Entry(SettingsCatalog.Group group, String labelKey, MapOverlay mapOverlay) {
         this(group, labelKey, SettingsCatalog.Availability.EVERYWHERE, false, null, null, mapOverlay);
      }

      private Entry(SettingsCatalog.Group group, String labelKey, MinimapInfoLine infoLine) {
         this(group, labelKey, SettingsCatalog.Availability.EVERYWHERE, false, infoLine, null);
      }

      private Entry(SettingsCatalog.Group group, String labelKey, RadarCategory radarCategory) {
         this(group, labelKey, SettingsCatalog.Availability.EVERYWHERE, false, null, radarCategory);
      }

      private Entry(
         SettingsCatalog.Group group,
         String labelKey,
         SettingsCatalog.Availability availability,
         boolean serverOnly,
         MinimapInfoLine infoLine,
         RadarCategory radarCategory
      ) {
         this(group, labelKey, availability, serverOnly, infoLine, radarCategory, null);
      }

      private Entry(
         SettingsCatalog.Group group,
         String labelKey,
         SettingsCatalog.Availability availability,
         boolean serverOnly,
         MinimapInfoLine infoLine,
         RadarCategory radarCategory,
         MapOverlay mapOverlay
      ) {
         this.mapOverlay = mapOverlay;
         this.group = group;
         this.labelKey = labelKey;
         this.availability = availability;
         this.serverOnly = serverOnly;
         this.infoLine = infoLine;
         this.radarCategory = radarCategory;
      }

      public SettingsCatalog.Group group() {
         return this.group;
      }

      public String labelKey() {
         return this.labelKey;
      }

      public SettingsCatalog.Availability availability() {
         return this.availability;
      }

      public boolean serverOnly() {
         return this.serverOnly;
      }

      public MinimapInfoLine infoLine() {
         return this.infoLine;
      }

      public RadarCategory radarCategory() {
         return this.radarCategory;
      }

      public MapOverlay mapOverlay() {
         return this.mapOverlay;
      }
   }

   public static enum Group {
      GENERAL("screen.voxymapaddon.settings.group.general"),
      LAYERS("screen.voxymapaddon.settings.group.layers"),
      WAYPOINT_LOOK("screen.voxymapaddon.settings.group.waypointlook"),
      MINIMAP("screen.voxymapaddon.settings.group.minimap"),
      INFO("screen.voxymapaddon.settings.group.info"),
      RADAR("screen.voxymapaddon.settings.group.radar"),
      OVERLAYS("screen.voxymapaddon.settings.group.overlays"),
      MAPS("screen.voxymapaddon.settings.group.maps"),
      KEYS("screen.voxymapaddon.settings.group.keys"),
      SYNC("screen.voxymapaddon.settings.group.sync"),
      DIAGNOSTICS("screen.voxymapaddon.settings.group.diagnostics");

      private final String titleKey;

      private Group(String titleKey) {
         this.titleKey = titleKey;
      }

      public String titleKey() {
         return this.titleKey;
      }
   }

   public record Section(SettingsCatalog.Group group, List<SettingsCatalog.Entry> entries) {
   }
}
