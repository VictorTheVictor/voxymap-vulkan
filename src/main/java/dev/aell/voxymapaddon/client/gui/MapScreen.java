package dev.aell.voxymapaddon.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.ServerRules;
import dev.aell.voxymapaddon.client.map.TeleportCommand;
import dev.aell.voxymapaddon.client.compat.MinecraftCompat;
import dev.aell.voxymapaddon.client.integration.LitematicaPlusBridge;
import dev.aell.voxymapaddon.client.integration.SpatialGuiCompat;
import dev.aell.voxymapaddon.client.integration.ServerMapIntegration;
import dev.aell.voxymapaddon.client.integration.XaeroWorldMapBridge;
import dev.aell.voxymapaddon.client.map.MapOverlay;
import dev.aell.voxymapaddon.client.map.MapRenderSettingsGuard;
import dev.aell.voxymapaddon.client.map.MapScreenshot;
import dev.aell.voxymapaddon.client.map.MapShareBounds;
import dev.aell.voxymapaddon.client.map.MapShareClient;
import dev.aell.voxymapaddon.client.map.MinimapOverlays;
import dev.aell.voxymapaddon.client.map.NetherRoofController;
import dev.aell.voxymapaddon.client.map.PlayerViewConeGeometry;
import dev.aell.voxymapaddon.client.map.TemporaryWaypoints;
import dev.aell.voxymapaddon.client.map.VoxyBridge;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.VoxyMapGuiRenderer;
import dev.aell.voxymapaddon.client.map.VoxyMapPicker;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.WaypointDisplay;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.map.WaypointSyncSettings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

public class MapScreen extends Screen implements dev.aell.voxymapaddon.client.ui.SettingsModel.Host, dev.aell.voxymapaddon.client.ui.MapModeBar.Host, dev.aell.voxymapaddon.client.ui.ShapesPanel.Host, dev.aell.voxymapaddon.client.ui.MapDimensionBar.Host {
   private static final Component TITLE = Component.translatable("screen.voxymapaddon.title");
   private static final long OPEN_ANIMATION_NANOS = 850000000L;
   private static final long XAERO_TRANSITION_NANOS = 380000000L;
   private static final double MAX_KEYBOARD_CAMERA_SPEED = 640.0;
   private static final double MAX_DRAG_STEP_BLOCKS = 1536.0;
   private static final double PLAYER_VIEW_CONE_HALF_ANGLE = 32.0;
   private static final double LOCAL_VIEW_SCREEN_LENGTH = 90.0;
   private static final double PLAYER_VIEW_CONE_SCREEN_LENGTH = 34.0;
   private static final double PLAYER_VIEW_CONE_CROWD_DISTANCE = 52.0;
   private static final double PLAYER_MARKER_HOVER_DISTANCE = 12.0;
   private static final int PLAYER_CLUSTER_Y_DISTANCE = 24;
   private static final int PLAYER_CLUSTER_MIN_X_DISTANCE = 42;
   private static final int PLAYER_CLUSTER_LABEL_GAP = 8;
   private static final int PLAYER_CLUSTER_MAX_EXPANDED_ROWS = 18;
   private static final long SKIN_RETRY_INTERVAL_NANOS = 5000000000L;
   private static final double WAYPOINT_HOVER_DISTANCE = 10.0;
   private static final double CLICK_MOVE_TOLERANCE = 4.0;
   private static final long DOUBLE_CLICK_NANOS = 350000000L;
   private static final double DOUBLE_CLICK_DISTANCE = 6.0;
   private double viewCenterX;
   private double viewCenterY;
   private double viewCenterZ;
   private double blocksPerPixel = 4.0;
   private double viewYaw = Math.toRadians(45.0);
   private double viewPitch = 0.68;
   // по умолчанию карта открывается в 2D (быстрая, из своего кэша), 3D — по кнопке
   private boolean layerMode;
   private boolean mode2D;
   /**
    * New controls (classic controls off): the 2D button turns the Voxy camera to look straight down through a long lens,
    * which reads as an orthographic map and shows everything Voxy holds. The old flat 2D map stays for classic controls.
    */
   private boolean topDown;
   /** 0 = tilted 3D, 1 = top-down; eased by the camera (VoxyMapCameraController.topDown). */
   private double topDownBlend;
   /** The turn to top-down waits for the ground point under the screen centre (to pivot on it), at most this long. */
   private long topDownPickUntil;
   /** Right-drag pivot: the ground point grabbed under the mouse and where on screen it is held; NaN — none. */
   private double pivotX = Double.NaN;
   private double pivotY;
   private double pivotZ;
   private double pivotScreenX;
   private double pivotScreenY;
   private boolean pivotTurned;
   private long pivotPress;
   private boolean surfacePickQuiet;
   private double yaw3D = Math.toRadians(45.0);
   private boolean caveMap;
   private int sliceY = 64;
   private boolean sliceAuto = true;
   private final dev.aell.voxymapaddon.client.ui.MapModeBar modeBar = new dev.aell.voxymapaddon.client.ui.MapModeBar(this);
   private final dev.aell.voxymapaddon.client.ui.MapDimensionBar dimensionBar = new dev.aell.voxymapaddon.client.ui.MapDimensionBar(this);
   /** Карта какого измерения показана: null — текущее измерение игрока (иначе Незер из обычного мира, другой мир сервера). */
   private dev.aell.voxymapaddon.client.map.MapWorlds.Entry viewedEntry;
   /** Выбранное ранее измерение уже восстановлено (или его нет в списке). */
   private boolean viewRestored;
   /** Когда выбрали измерение без карты: надпись «Карта отсутствует» гаснет за 10 с; 0 — надписи нет. */
   private long missingMapAt;
   /** Когда последний раз включали пещеры или меняли их высоту: подсветка высоты гаснет за 10 с. */
   private long caveHintAt;
   private static final long HINT_NANOS = 10_000_000_000L;
   private final dev.aell.voxymapaddon.client.ui.ShapesPanel shapes = new dev.aell.voxymapaddon.client.ui.ShapesPanel(this);
   private boolean shapeDragging;
   private double camForwardX;
   private double camForwardY;
   private double camForwardZ;
   private double camRightX;
   private double camRightZ;
   private double camUpX;
   private double camUpY;
   private double camUpZ;
   private double camTanX;
   private double camTanY;
   private boolean dragging = false;
   private boolean rightDragging = false;
   /** Middle button held: turning the view (Google Maps style); right button now zooms. */
   private boolean middleDragging = false;
   /** Upward middle-drag gathered while in 2D: past {@link #TILT_RESIST} it tilts the view out to 3D. */
   private double tiltOut;
   /** The 2D↔3D blend follows the middle-drag (tilting out of 2D) instead of its timed animation. */
   private boolean blendDriven;
   private static final double TILT_RESIST = 20.0;
   private static final double TILT_SPAN = 45.0;
   private long lastLeftPressNanos = 0L;
   private double lastLeftPressX = Double.NaN;
   private double lastLeftPressY = Double.NaN;
   private double lastMouseX = Double.NaN;
   private double lastMouseY = Double.NaN;
   private double moveVelocityX = 0.0;
   private double moveVelocityZ = 0.0;
   private List<MapScreen.PlayerMarker> playerMarkers = List.of();
   private String hoveredPlayerClusterKey = null;
   /** Кластеры маркеров игроков прошлого кадра: по ним ищется игрок под курсором для меню. */
   private List<MapScreen.PlayerMarkerCluster> lastPlayerClusters = List.of();
   private final Map<UUID, Identifier> skinTextureCache = new HashMap<>();
   private final Map<UUID, Long> missingSkinRetryNanos = new HashMap<>();
   private long lastFrameNanos = 0L;
   private long openedAtNanos = 0L;
   private boolean openLogged = false;
   private boolean firstInitDone = false;
   private boolean xaeroTransitionActive = false;
   private boolean xaeroOpenScheduled = false;
   private long xaeroTransitionStartedAt = 0L;
   private int xaeroButtonX = -1;
   private int xaeroButtonY = -1;
   private int xaeroButtonW = 0;
   private int xaeroButtonH = 0;
   private boolean settingsOpen = false;
   private int settingsButtonX = -1;
   private int settingsButtonY = -1;
   private int settingsButtonW = 0;
   private int settingsButtonH = 0;
   private int worldsButtonX = -1;
   private int worldsButtonY = -1;
   private int worldsButtonW = 0;
   private int worldsButtonH = 0;
   private int settingsPanelX = -1;
   private int settingsPanelY = -1;
   private int settingsPanelW = 0;
   private int settingsPanelH = 0;
   private dev.aell.voxymapaddon.client.ui.SettingsPanel settingsPanel;
   /** Значки справа над 3D/2D (настройки, миры, Xaero, клавиши) и справка по клавишам (H). */
   private final dev.aell.voxymapaddon.client.ui.MapToolbar toolbar = new dev.aell.voxymapaddon.client.ui.MapToolbar();
   private boolean helpOpen = false;
   private long settingsOpenedAt;
   private String selectedObjectId;
   private String followingPlayerId;
   private List<MapScreen.ProjectedWaypoint> lastProjectedWaypoints = List.of();
   private String selectedWaypointId;
   private WaypointManager.Waypoint deletedWaypoint;
   private String deletedWaypointWorldId;
   private long undoDeleteUntilNanos;
   private long pickFailureUntilNanos;
   private boolean surfacePickPending;
   private long surfacePickRequest;
   private VoxyMapPicker.Hit hoverCursorHit;
   private boolean hoverCursorPickPending;
   private long hoverCursorPickRequest;
   private long lastHoverCursorPickNanos;
   private double lastHoverCursorPickMouseX = Double.NaN;
   private double lastHoverCursorPickMouseY = Double.NaN;
   private MapScreen.TextInputKind textInputKind = null;
   private MapForm waypointForm;
   private final MapObjectLayer objectLayer = new MapObjectLayer();
   private final WaypointPanel waypointPanel = new WaypointPanel(this.waypointPanelHost());
   private int waypointsButtonX = -1;
   private int waypointsButtonY = -1;
   private int waypointsButtonW = 0;
   private int waypointsButtonH = 0;

   private boolean isInsideWaypointsButton(double mouseX, double mouseY) {
      return this.waypointsButtonX >= 0
         && mouseX >= this.waypointsButtonX
         && mouseX < this.waypointsButtonX + this.waypointsButtonW
         && mouseY >= this.waypointsButtonY
         && mouseY < this.waypointsButtonY + this.waypointsButtonH;
   }

   private WaypointManager.Waypoint waypointToRename;
   private final List<Object[]> waypointCardButtons = new ArrayList<>();
   private int waypointCardX = -1;
   private int waypointCardY = -1;
   private int waypointCardW = 0;
   private int waypointCardH = 0;

   private boolean isInsideWaypointCard(double mouseX, double mouseY) {
      return this.waypointCardW > 0
         && mouseX >= this.waypointCardX
         && mouseX < this.waypointCardX + this.waypointCardW
         && mouseY >= this.waypointCardY
         && mouseY < this.waypointCardY + this.waypointCardH;
   }

   private WaypointPanel.Host waypointPanelHost() {
      return new WaypointPanel.Host() {
         public String worldId() {
            return MapScreen.this.currentVoxyWorldId();
         }

         public double playerX() {
            return MapScreen.this.minecraft.player != null ? MapScreen.this.minecraft.player.getX() : MapScreen.this.viewCenterX;
         }

         public double playerY() {
            return MapScreen.this.minecraft.player != null ? MapScreen.this.minecraft.player.getY() : MapScreen.this.viewCenterY;
         }

         public double playerZ() {
            return MapScreen.this.minecraft.player != null ? MapScreen.this.minecraft.player.getZ() : MapScreen.this.viewCenterZ;
         }

         public void centerOn(double x, double z) {
            MapScreen.this.viewCenterX = x;
            MapScreen.this.viewCenterZ = z;
            MapScreen.this.stopFollowing();
         }

         public void editWaypoint(WaypointManager.Waypoint waypoint) {
            MapScreen.this.beginEditWaypoint(waypoint);
         }

         public void deleteWaypoint(WaypointManager.Waypoint waypoint) {
            String wId = MapScreen.this.currentVoxyWorldId();
            if (wId != null) {
               WaypointManager.remove(wId, waypoint.id());
               MapScreen.this.deletedWaypoint = waypoint;
               MapScreen.this.deletedWaypointWorldId = wId;
               MapScreen.this.undoDeleteUntilNanos = System.nanoTime() + 10_000_000_000L;
            }
         }

         public void deleteMapMark(String groupId) {
            var group = dev.aell.voxymapaddon.client.map.MapMarks.byId(groupId);
            if (group != null) {
               dev.aell.voxymapaddon.client.map.MapMarks.remove(group);
               MapScreen.this.showTransientMessage(Component.translatable("screen.voxymapaddon.mapmark.removed", group.name));
            }
         }

         public void addWaypointHere() {
            if (MapScreen.this.minecraft.player != null) {
               MapScreen.this.beginAddWaypoint(
                  MapScreen.this.minecraft.player.getX(),
                  MapScreen.this.minecraft.player.getY(),
                  MapScreen.this.minecraft.player.getZ()
               );
            }
         }

         public List<WaypointPanel.Entry> collectObjects() {
            return MapScreen.this.collectObjects();
         }

         public String selectedObjectId() {
            return MapScreen.this.selectedObjectId;
         }

         public void selectObject(WaypointPanel.Entry entry) {
            MapScreen.this.selectedObjectId = entry.id();
            MapScreen.this.selectedWaypointId = entry.waypoint() != null ? entry.waypoint().id() : null;
         }

         public void centerEntry(WaypointPanel.Entry entry) {
            if (entry.kind() == WaypointPanel.Kind.PLAYER && entry.uuid() != null) {
               MapScreen.this.stopFollowing();
               MapScreen.this.centerOnPlayerUuid(entry.uuid());
            } else {
               this.centerOn(entry.x(), entry.z());
            }
         }

         public boolean following(String objectId) {
            return objectId.equals(MapScreen.this.followingPlayerId);
         }

         public void toggleFollow(String objectId) {
            MapScreen.this.selectedObjectId = objectId;
            MapScreen.this.followingPlayerId = objectId.equals(MapScreen.this.followingPlayerId) ? null : objectId;
         }

         public boolean focusAvailable() {
            return dev.aell.voxymapaddon.client.map.VoxyPresence.voxy();
         }

         public void focusPlayer(UUID uuid, String name) {
            dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(uuid, name);
            if (MapScreen.this.mode2D) {
               MapScreen.this.set2D(false);
            }
         }

         public void toggleHidden(UUID uuid) {
            VoxyMapSettings.toggleHiddenPlayer(uuid);
            MapScreen.this.capturePlayerMarkers();
         }

         public void selectSchematic(String placementId) {
            MapScreen.this.selectedObjectId = "schematic:" + placementId;
            MapScreen.this.selectedWaypointId = null;
            LitematicaPlusBridge.select(placementId);
         }

         public void editSchematic(String placementId) {
            MapScreen.this.closeMapView();
            LitematicaPlusBridge.openEditor(placementId);
         }

         public boolean routeAvailable() {
            return dev.aell.voxymapaddon.client.nav.Navigator.available() && !MapScreen.this.foreignView();
         }

         public void editPlace(String placeId) {
            dev.aell.voxymapaddon.client.objects.MapObject place = dev.aell.voxymapaddon.client.objects.MapObjectStore.get(placeId);
            if (place != null) {
               MapScreen.this.beginEditObject(place);
            }
         }

         public void deletePlace(String placeId) {
            dev.aell.voxymapaddon.client.objects.MapObject place = dev.aell.voxymapaddon.client.objects.MapObjectStore.get(placeId);
            if (place != null) {
               dev.aell.voxymapaddon.client.objects.MapObjectStore.remove(place);
               MapScreen.this.showTransientMessage(Component.translatable("screen.voxymapaddon.object.deleted", place.name));
            }
         }

         public void addPlacePart(String parentId) {
            dev.aell.voxymapaddon.client.objects.MapObject parent = dev.aell.voxymapaddon.client.objects.MapObjectStore.get(parentId);
            String worldId = MapScreen.this.currentVoxyWorldId();
            if (parent != null && worldId != null) {
               // starts on the parent's point: a map click moves it where it belongs
               MapScreen.this.openWaypointForm(ObjectForm.create(worldId, parent.x, parent.y, parent.z, parentId, MapScreen.this.objectFormListener()));
            }
         }

         public void addPlaceHere() {
            if (MapScreen.this.minecraft.player != null) {
               MapScreen.this.beginAddObject(MapScreen.this.minecraft.player.getX(), MapScreen.this.minecraft.player.getY(), MapScreen.this.minecraft.player.getZ());
            }
         }

         public void routeToPlace(WaypointPanel.Entry entry) {
            String wId = MapScreen.this.currentVoxyWorldId();
            dev.aell.voxymapaddon.client.objects.MapObject place = dev.aell.voxymapaddon.client.objects.MapObjectStore.get(entry.ref());
            if (wId != null && place != null) {
               MapScreen.this.startRoute(new dev.aell.voxymapaddon.client.nav.Navigator.Target(place.name, place.x, place.y, place.z, wId));
            }
         }

         public void routeTo(WaypointManager.Waypoint waypoint) {
            String wId = MapScreen.this.currentVoxyWorldId();
            if (wId != null) {
               MapScreen.this.startRoute(dev.aell.voxymapaddon.client.nav.RouteCommands.toWaypoint(waypoint, wId));
            }
         }
      };
   }
   private final MapContextMenu contextMenu = new MapContextMenu();
   private boolean pinPressPending;
   private double pinPressX;
   private double pinPressY;
   private double rightPressX;
   private double rightPressY;
   private boolean rightPressMoved;
   private String transientMessage;
   private long transientMessageUntilNanos;
   private boolean mapShareSelectionActive = false;
   private MapScreen.GroundPoint mapShareFirstCorner = null;
   private MapShareBounds mapShareBounds = null;
   private String pendingMapShareAddress = null;
   private final StringBuilder nameInputBuffer = new StringBuilder();
   private static final int SETTINGS_ROW_HEIGHT = 24;
   private static final int SETTINGS_HEADER_HEIGHT = 18;
   private static final int SETTINGS_TITLE_HEIGHT = 30;
   private static final int SETTINGS_BOTTOM_PADDING = 8;
   private static final int SETTINGS_ERROR_DETAIL_HEIGHT = 12;
   private static final int SPEED_BUTTON_SIZE = 18;
   private static final int HUD_MARGIN = 12;
   private static final int HUD_GAP = 6;
   private static final int HUD_BUTTON_HEIGHT = 24;
   private static final int KEY_HINT_HEIGHT = 22;
   private static final double GRID_MAX_BLOCKS_PER_PIXEL = 2.0;
   private static final double SLIME_MAX_BLOCKS_PER_PIXEL = 8.0;
   private static final int MAX_GRID_LINES = 160;
   private static final long MAX_SLIME_CHUNKS = 6400L;
   private static final int CHUNK_GRID_COLOR = 1157627903;
   /** Сетка карт рисуется, пока сторона карты на экране не меньше 16 точек. */
   private static final double MAP_GRID_MIN_SIDE_PX = 16.0;
   /** Период пунктира сетки карт на экране (штрих 6 + пробел 4), подгоняется так, чтобы ровно делить сторону карты. */
   private static final double MAP_GRID_DASH_PX = 10.0;
   private static final int SLIME_OUTLINE_COLOR = -581566635;
   private static final int SLIME_INNER_COLOR = -2007629995;
   private static final String SCHEMATIC_PREFIX = "schematic:";
   private static final int SCHEMATIC_COLOR = -13645825;
   private static final int SCHEMATIC_SELECTED_COLOR = -16718337;
   private static final int SCHEMATIC_HIDDEN_COLOR = -7362625;
   private List<MapScreen.ScreenRect> schematicLabelRects = List.of();
   private List<String> schematicLabelIds = List.of();
   private static final double NEAREST_MARKER_EARLY_EXIT_DISTANCE = 21.428571428571427;

   public MapScreen() {
      super(TITLE);
   }

   protected void init() {
      super.init();
      if (!this.firstInitDone) {
         this.firstInitDone = true;
         this.openedAtNanos = System.nanoTime();
         this.lastFrameNanos = 0L;
         if (this.minecraft.player != null) {
            this.centerOnPlayer();
         }

         VoxyMapGuiRenderer.open(this.minecraft);
         // режим и срез — как при прошлом закрытии карты (высота среза — только в том же мире)
         this.caveMap = dev.aell.voxymapaddon.client.map.MapViewState.cave;
         this.layerMode = dev.aell.voxymapaddon.client.map.MapViewState.layers;
         if (dev.aell.voxymapaddon.client.map.MapViewState.sliceFor(this.minecraft.level)) {
            this.sliceY = dev.aell.voxymapaddon.client.map.MapViewState.sliceY;
            this.sliceAuto = dev.aell.voxymapaddon.client.map.MapViewState.sliceAuto;
         } else if (this.layerMode && this.minecraft.player != null) {
            this.sliceY = Mth.floor(this.minecraft.player.getY()) + 1;
         }

         dev.aell.voxymapaddon.client.map.Map2dEngine.setMapOpen(true);
         this.restoreViewedDimension();
         // изменения в чанках отслеживаются постоянно — при открытии карты ничего заново не перерисовывается

         if (dev.aell.voxymapaddon.client.map.MapViewState.twoD || !dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
            this.set2D(true);
            if (this.topDown) {
               // opening straight into top-down: no turn to watch
               this.topDownBlend = 1.0;
               this.topDownPickUntil = 0L;
            }
         }
      }

      this.capturePlayerMarkers();
      if (this.waypointForm != null) {
         this.installWaypointForm();
      }

      VoxyBridge.suppressEnvironmentalFogForMap();
      MapRenderSettingsGuard.applyForMap(this.minecraft);
      this.syncWorldCamera();
      if (!this.openLogged) {
         VoxyMapClient.LOGGER.info("[VoxyMap] Map opened.");
         this.openLogged = true;
      }
   }

   public void extractRenderState(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      this.lastMouseX = mouseX;
      this.lastMouseY = mouseY;
      this.publishFocusTarget();
      this.updateSmoothControls();
      this.updateSlice();
      this.syncForeign3D();
      VoxyBridge.suppressEnvironmentalFogForMap();
      MapRenderSettingsGuard.applyForMap(this.minecraft);
      this.syncWorldCamera();
      if (MapScreenshot.markersOnlyFrame()) {
         this.drawFlagMarkers(g);
         this.drawMapObjects(g);
         this.drawWaypoints(g, -1, -1);
         this.drawMobMarkers(g, -1, -1);
         this.drawPlayerMarkers(g, -1, -1);
      } else {
         if (this.mode2D) {
            this.draw2D(g);
         } else if (VoxyMapCameraController.isActive()) {
            // осадки поверх 3D-карты; ванильные отменены миксином, камера карты далеко от игрока
            dev.aell.voxymapaddon.client.map.MapWeatherOverlay.extract(g, this.minecraft, this.width, this.height, this.viewCenterX, this.viewCenterY, this.viewCenterZ);
         }

         if (this.uiHidden) {
            // F1: только сама карта, без панелей, кнопок, подсказок и меток
            return;
         }

         this.drawWorldViewerOverlay(g, mouseX, mouseY);
         this.drawSelection(g, mouseX, mouseY);
         this.drawWaypointCard(g, mouseX, mouseY);
         this.drawOpeningAnimation(g);
         this.drawTextInputOverlay(g);
         this.drawWaypointForm(g, mouseX, mouseY, delta);
         this.drawTransientMapMessage(g);
         this.contextMenu.render(g, this.minecraft.font, mouseX, mouseY);
         if (this.helpOpen) {
            g.nextStratum();
            dev.aell.voxymapaddon.client.ui.MapHelpOverlay.draw(g, this.width, this.height, 1.0F);
         }

         this.syncTextInput();
         if (this.xaeroTransitionActive) {
            this.drawXaeroTransition(g);
            if (!this.xaeroOpenScheduled && System.nanoTime() - this.xaeroTransitionStartedAt >= 380000000L) {
               this.xaeroOpenScheduled = true;
               this.minecraft.execute(() -> {
                  if (this.xaeroTransitionActive) {
                     this.openXaeroWorldMap();
                  } else {
                     this.xaeroOpenScheduled = false;
                  }
               });
            }
         }
      }
   }

   private double openingProgress() {
      if (this.openedAtNanos == 0L || ui().vanilla()) {
         return 1.0;
      } else {
         double raw = (System.nanoTime() - this.openedAtNanos) / 8.5E8;
         raw = dev.aell.voxymapaddon.client.compat.Clamp.clamp(raw, 0.0, 1.0);
         return 1.0 - Math.pow(1.0 - raw, 3.0);
      }
   }

   private void updateSmoothControls() {
      if (this.minecraft != null && this.minecraft.getWindow() != null) {
         long now = System.nanoTime();
         double dt = this.lastFrameNanos == 0L ? 0.016666666666666666 : Math.min(0.08, (now - this.lastFrameNanos) / 1.0E9);
         this.lastFrameNanos = now;
         this.followControlStyle();
         double blendGoal = this.topDown ? 1.0 : 0.0;
         if (this.topDownBlend != blendGoal && now >= this.topDownPickUntil && !this.blendDriven) {
            double step = dt / 0.7;
            this.topDownBlend = blendGoal > this.topDownBlend ? Math.min(blendGoal, this.topDownBlend + step) : Math.max(blendGoal, this.topDownBlend - step);
         }
         if (!Double.isNaN(this.yawTarget)) {
            if (this.mode2D) {
               this.yawTarget = Double.NaN;
            } else {
               double diff = this.yawTarget - this.viewYaw;
               if (Math.abs(diff) < 0.002) {
                  this.viewYaw = this.yawTarget;
                  this.yawTarget = Double.NaN;
               } else {
                  this.viewYaw += diff * (1.0 - Math.exp(-dt * 9.0));
               }
            }
         }

         if (!Double.isNaN(this.zoomTarget)) {
            this.syncWorldCamera();
            MapScreen.GroundPoint anchor = this.mapPointAt(this.zoomMouseX, this.zoomMouseY);
            double a = Math.log(this.blocksPerPixel);
            double b = Math.log(this.zoomTarget);
            double next = Math.abs(b - a) < 0.002 ? b : a + (b - a) * (1.0 - Math.exp(-dt * 16.0));
            this.blocksPerPixel = Math.exp(next);
            if (next == b) {
               this.zoomTarget = Double.NaN;
            }

            this.syncWorldCamera();
            this.keepMapPointUnderMouse(anchor, this.zoomMouseX, this.zoomMouseY);
            this.syncWorldCamera();
         }
         boolean focusFollow = this.focusFollowing();
         if (focusFollow) {
            // фокус: центр карты всегда на цели, ручное движение выключено
            this.stopFollowing();
            double focusResponse = 1.0 - Math.exp(-dt * 8.0);
            this.viewCenterX = Mth.lerp(focusResponse, this.viewCenterX, dev.aell.voxymapaddon.client.map.PlayerFocus.x());
            this.viewCenterY = Mth.lerp(focusResponse, this.viewCenterY, dev.aell.voxymapaddon.client.map.PlayerFocus.y());
            this.viewCenterZ = Mth.lerp(focusResponse, this.viewCenterZ, dev.aell.voxymapaddon.client.map.PlayerFocus.z());
         }

         if (this.textInputKind == null && !this.settingsSearchTyping() && (this.waypointForm == null || !this.waypointForm.typing(this.getFocused()))) {
            double forwardInput = !keyDown(26) && !keyDown(82) ? 0.0 : 1.0;
            forwardInput -= !keyDown(22) && !keyDown(81) ? 0.0 : 1.0;
            double strafeInput = !keyDown(4) && !keyDown(80) ? 0.0 : 1.0;
            strafeInput -= !keyDown(7) && !keyDown(79) ? 0.0 : 1.0;
            double horizontalInput = Math.hypot(forwardInput, strafeInput);
            if (horizontalInput > 1.0) {
               forwardInput /= horizontalInput;
               strafeInput /= horizontalInput;
            }

            if (focusFollow) {
               // выше уже следуем за целью фокуса
            } else if (horizontalInput > 0.0 || this.dragging) {
               this.stopFollowing();
            } else if (this.followingPlayerId != null) {
               MapScreen.PlayerMarker target = this.playerByObjectId(this.followingPlayerId);
               if (target != null) {
                  double followResponse = 1.0 - Math.exp(-dt * 8.0);
                  this.viewCenterX = Mth.lerp(followResponse, this.viewCenterX, target.x);
                  this.viewCenterY = Mth.lerp(followResponse, this.viewCenterY, target.y);
                  this.viewCenterZ = Mth.lerp(followResponse, this.viewCenterZ, target.z);
               }
            }

            double speedBoost = !keyDown(225) && !keyDown(229) ? 1.0 : 2.5;
            double moveSpeed = Math.max(12.0, this.blocksPerPixel * 76.0) * speedBoost * VoxyMapSettings.cameraSpeedMultiplier();
            moveSpeed = Math.min(moveSpeed, 640.0 * speedBoost);
            double forwardX = -Math.sin(this.viewYaw);
            double forwardZ = Math.cos(this.viewYaw);
            double rightX = Math.cos(this.viewYaw);
            double rightZ = Math.sin(this.viewYaw);
            boolean noMove = this.dragging || focusFollow;
            double targetVX = noMove ? 0.0 : (forwardX * forwardInput + rightX * strafeInput) * moveSpeed;
            double targetVZ = noMove ? 0.0 : (forwardZ * forwardInput + rightZ * strafeInput) * moveSpeed;
            double response = 1.0 - Math.exp(-dt * 10.0);
            this.moveVelocityX = Mth.lerp(response, this.moveVelocityX, targetVX);
            this.moveVelocityZ = Mth.lerp(response, this.moveVelocityZ, targetVZ);
            if (!noMove) {
               this.viewCenterX = this.viewCenterX + this.moveVelocityX * dt;
               this.viewCenterZ = this.viewCenterZ + this.moveVelocityZ * dt;
            }
         } else {
            this.moveVelocityX = 0.0;
            this.moveVelocityZ = 0.0;
         }
      }
   }

   /** Фокус сейчас держит камеру на цели (3D, цель видна в показанном измерении). */
   private boolean focusFollowing() {
      return !this.mode2D && dev.aell.voxymapaddon.client.map.PlayerFocus.active();
   }

   /** Сообщает фокусу, где цель в показанном измерении (каждый кадр и в тике). */
   /**
    * Высота пола под целью фокуса — по ней идёт срез. Сидящий игрок (на ступеньке, в седле, «сиденье» плагина) бывает ниже
    * верха блока, на котором сидит: срез по его координате срезал сам пол. Берётся верх ближайшего твёрдого блока под
    * целью (до двух блоков вниз); в чужом измерении или без загруженного чанка — координата цели.
    */
   private double focusFloor(net.minecraft.world.phys.Vec3 at) {
      if (this.minecraft.level == null || this.foreignView()) {
         return at.y;
      }

      int bx = Mth.floor(at.x);
      int bz = Mth.floor(at.z);
      int top = Mth.floor(at.y + 0.6);
      if (!this.minecraft.level.hasChunk(bx >> 4, bz >> 4)) {
         return at.y;
      }

      net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
      for (int y = top; y >= top - 2; y--) {
         pos.set(bx, y, bz);
         net.minecraft.world.level.block.state.BlockState state = this.minecraft.level.getBlockState(pos);
         net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(this.minecraft.level, pos);
         if (!shape.isEmpty()) {
            return y + shape.max(net.minecraft.core.Direction.Axis.Y);
         }
      }

      return at.y;
   }

   private void publishFocusTarget() {
      if (this.minecraft == null || this.minecraft.level == null) {
         dev.aell.voxymapaddon.client.map.PlayerFocus.publish(false, 0.0, 0.0, 0.0);
         return;
      }

      float partial = this.minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      UUID target = dev.aell.voxymapaddon.client.map.PlayerFocus.target();
      boolean foreign = this.foreignView();
      if (target == null) {
         Player self = this.minecraft.player;
         if (foreign || self == null) {
            dev.aell.voxymapaddon.client.map.PlayerFocus.publish(false, 0.0, 0.0, 0.0);
         } else {
            net.minecraft.world.phys.Vec3 at = self.getPosition(partial);
            dev.aell.voxymapaddon.client.map.PlayerFocus.publish(true, at.x, at.y + self.getBbHeight() * 0.5, at.z, this.focusFloor(at));
         }

         return;
      }

      if (!foreign) {
         Player entity = this.minecraft.level.getPlayerByUUID(target);
         if (entity != null) {
            net.minecraft.world.phys.Vec3 at = entity.getPosition(partial);
            dev.aell.voxymapaddon.client.map.PlayerFocus.publish(true, at.x, at.y + entity.getBbHeight() * 0.5, at.z, this.focusFloor(at));
            return;
         }
      }

      // чужих ищем напрямую: скрытие с карты не должно ставить фокус на паузу
      if (ServerMapIntegration.get().remotePlayersActive()) {
         Set<UUID> knownUuids = new HashSet<>();
         Set<String> knownNames = new HashSet<>();
         if (!foreign) {
            for (Player player : this.minecraft.level.players()) {
               knownUuids.add(player.getUUID());
               knownNames.add(player.getName().getString().toLowerCase(Locale.ROOT));
            }
         }

         for (ServerMapIntegration.RemotePlayer remote : ServerMapIntegration.get().remotePlayers(this.viewedDimension().toString(), knownUuids, knownNames)) {
            if (target.equals(remote.uuid())) {
               dev.aell.voxymapaddon.client.map.PlayerFocus.publish(true, remote.x(), remote.y() + 0.9, remote.z(), this.focusFloor(new net.minecraft.world.phys.Vec3(remote.x(), remote.y(), remote.z())));
               return;
            }
         }
      }

      dev.aell.voxymapaddon.client.map.PlayerFocus.publish(false, 0.0, 0.0, 0.0);
   }

   private static boolean keyDown(int key) {
      return InputConstants.isKeyDown(key);
   }

   /** Поле поиска настроек в фокусе: все клавиши идут в поиск, а не в карту. */
   @Override
   public boolean isInputCaptured() {
      return this.textInputKind != null
         || this.settingsSearchTyping()
         || this.waypointPanel.isOpen() && this.waypointPanel.typing()
         || this.waypointForm != null && this.waypointForm.typing(this.getFocused());
   }

   private boolean settingsSearchTyping() {
      return this.settingsOpen && this.settingsPanel != null && (this.settingsPanel.searchFocused() || dev.aell.voxymapaddon.client.ui.SettingsModel.isCapturing());
   }

   private MapScreen.GroundPoint mapPointAt(double mouseX, double mouseY) {
      if (this.mode2D) {
         return new MapScreen.GroundPoint(
            this.viewCenterX + (mouseX - this.width / 2.0) * this.blocksPerPixel, this.viewCenterZ + (mouseY - this.height / 2.0) * this.blocksPerPixel
         );
      }

      if (this.width > 0 && this.height > 0 && VoxyMapCameraController.isActive()) {
         VoxyMapPicker.Ray ray = this.mapRayAt(mouseX, mouseY);
         if (ray == null) {
            return null;
         } else {
            double cameraX = ray.originX();
            double cameraY = ray.originY();
            double cameraZ = ray.originZ();
            double planeY = this.viewCenterY;
            double rayX = ray.directionX();
            double rayY = ray.directionY();
            double rayZ = ray.directionZ();
            if (Math.abs(rayY) < 1.0E-6) {
               return null;
            } else {
               double t = (planeY - cameraY) / rayY;
               return !(t <= 0.0) && Double.isFinite(t) ? new MapScreen.GroundPoint(cameraX + rayX * t, cameraZ + rayZ * t) : null;
            }
         }
      } else {
         return null;
      }
   }

   private VoxyMapPicker.Ray mapRayAt(double mouseX, double mouseY) {
      if (this.mode2D) {
         return null;
      }

      if (this.width > 0 && this.height > 0 && VoxyMapCameraController.isActive()) {
         double ndcX = 1.0 - mouseX / this.width * 2.0;
         double ndcY = 1.0 - mouseY / this.height * 2.0;
         return new VoxyMapPicker.Ray(
            VoxyMapCameraController.cameraX(),
            VoxyMapCameraController.cameraY(),
            VoxyMapCameraController.cameraZ(),
            this.camForwardX + this.camRightX * ndcX * this.camTanX + this.camUpX * ndcY * this.camTanY,
            this.camForwardY + this.camUpY * ndcY * this.camTanY,
            this.camForwardZ + this.camRightZ * ndcX * this.camTanX + this.camUpZ * ndcY * this.camTanY
         );
      } else {
         return null;
      }
   }

   private VoxyMapPicker.Hit hit2D(double mouseX, double mouseY) {
      MapScreen.GroundPoint p = this.mapPointAt(mouseX, mouseY);
      if (p == null) {
         return null;
      }

      dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.engine2D();
      double top = engine == null ? Double.NaN : engine.topAt(p.x, p.z);
      if (Double.isNaN(top)) {
         return null;
      }

      return new VoxyMapPicker.Hit(p.x, top, p.z, Mth.floor(p.x), Mth.floor(top) - 1, Mth.floor(p.z), net.minecraft.core.Direction.UP);
   }

   /** Internal pick (pivot, centring): no "Finding the visible surface" notice. */
   private void pickQuietly(double mouseX, double mouseY, Consumer<VoxyMapPicker.Hit> resultConsumer) {
      boolean wasPending = this.surfacePickPending;
      this.pickSurfaceAt(mouseX, mouseY, resultConsumer);
      if (!wasPending && this.surfacePickPending) {
         this.surfacePickQuiet = true;
      }
   }

   private void pickSurfaceAt(double mouseX, double mouseY, Consumer<VoxyMapPicker.Hit> resultConsumer) {
      if (!this.surfacePickPending) {
         this.surfacePickQuiet = false;
      }

      if (this.mode2D) {
         resultConsumer.accept(this.hit2D(mouseX, mouseY));
         return;
      }

      if (!this.surfacePickPending && this.minecraft != null && this.minecraft.level != null) {
         VoxyMapPicker.Ray ray = this.mapRayAt(mouseX, mouseY);
         dev.aell.voxymapaddon.client.bobby.WorldId world = dev.aell.voxymapaddon.client.bobby.WorldId.of(this.minecraft.level);
         if (ray != null && world != null) {
            String expectedWorldId = world.getWorldId();
            long request = ++this.surfacePickRequest;
            this.surfacePickPending = true;
            VoxyMapPicker.pickAsync(world, ray, this.pickReach(), this.minecraft.level.getMinY(), this.minecraft.level.getMinY() + this.minecraft.level.getHeight())
               .whenComplete((hit, throwable) -> this.minecraft.execute(() -> {
                  if (request == this.surfacePickRequest) {
                     this.surfacePickPending = false;
                     if (expectedWorldId.equals(this.currentVoxyWorldId())) {
                        if (throwable != null) {
                           VoxyMapClient.LOGGER.warn("[VoxyMap] Asynchronous surface pick failed.", throwable);
                           resultConsumer.accept(null);
                        } else {
                           resultConsumer.accept(hit);
                        }
                     }
                  }
               }));
         } else {
            resultConsumer.accept(null);
         }
      }
   }

   private void updateHoverCursorHit(double mouseX, double mouseY) {
      if (this.mode2D) {
         this.hoverCursorHit = mouseX < 0.0 || mouseY < 0.0 || mouseX >= this.width || mouseY >= this.height ? null : this.hit2D(mouseX, mouseY);
         return;
      }

      if (this.minecraft != null
         && this.minecraft.level != null
         && this.width > 0
         && this.height > 0
         && VoxyMapCameraController.isActive()
         && !(mouseX < 0.0)
         && !(mouseY < 0.0)
         && !(mouseX >= this.width)
         && !(mouseY >= this.height)) {
         boolean moved = Math.abs(mouseX - this.lastHoverCursorPickMouseX) > 0.5 || Math.abs(mouseY - this.lastHoverCursorPickMouseY) > 0.5;
         long now = System.nanoTime();
         if (!this.hoverCursorPickPending && (moved || now - this.lastHoverCursorPickNanos >= 100000000L)) {
            VoxyMapPicker.Ray ray = this.mapRayAt(mouseX, mouseY);
            dev.aell.voxymapaddon.client.bobby.WorldId world = dev.aell.voxymapaddon.client.bobby.WorldId.of(this.minecraft.level);
            if (ray != null && world != null) {
               this.lastHoverCursorPickMouseX = mouseX;
               this.lastHoverCursorPickMouseY = mouseY;
               this.lastHoverCursorPickNanos = now;
               String expectedWorldId = world.getWorldId();
               long request = ++this.hoverCursorPickRequest;
               this.hoverCursorPickPending = true;
               VoxyMapPicker.pickAsync(world, ray, this.pickReach(), this.minecraft.level.getMinY(), this.minecraft.level.getMinY() + this.minecraft.level.getHeight())
                  .whenComplete((hit, throwable) -> this.minecraft.execute(() -> {
                     if (request == this.hoverCursorPickRequest) {
                        this.hoverCursorPickPending = false;
                        if (throwable == null && expectedWorldId.equals(this.currentVoxyWorldId())) {
                           this.hoverCursorHit = hit;
                        }
                     }
                  }));
            } else {
               this.hoverCursorHit = null;
            }
         }
      } else {
         this.hoverCursorHit = null;
      }
   }

   private void keepMapPointUnderMouse(MapScreen.GroundPoint anchor, double mouseX, double mouseY) {
      MapScreen.GroundPoint current = this.mapPointAt(mouseX, mouseY);
      if (anchor != null && current != null) {
         this.viewCenterX = this.viewCenterX + (anchor.x - current.x);
         this.viewCenterZ = this.viewCenterZ + (anchor.z - current.z);
      }
   }

   public void tick() {
      this.syncWorldCamera();
      NetherRoofController.tick(this.minecraft);
      if (this.minecraft != null && this.minecraft.level != null) {
         String dimensionId = this.minecraft.level.dimension().identifier().toString();
         ServerMapIntegration.get().tickMap(this.minecraft, dimensionId, this.liveVoxyWorldId());
      }

      this.capturePlayerMarkers();
      this.publishFocusTarget();
   }

   public void extractBackground(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
   }

   private void syncWorldCamera() {
      if (this.mode2D) {
         VoxyMapCameraController.deactivate();
         return;
      }

      NetherRoofController.updateViewContext(
         this.minecraft, this.viewCenterX, this.viewCenterY, this.viewCenterZ, this.blocksPerPixel, Math.min(this.width, this.height)
      );
      if (this.minecraft != null && this.minecraft.level != null && this.minecraft.player != null) {
         // вплотную — только в фокусе; вышли из фокуса глубже обычного предела — возвращаемся к нему
         VoxyMapCameraController.closeUp(!this.mode2D && dev.aell.voxymapaddon.client.map.PlayerFocus.active());
         double minBpp = VoxyMapCameraController.minBlocksPerPixel();
         if (!this.mode2D && this.blocksPerPixel < minBpp) {
            this.blocksPerPixel = minBpp;
            if (!Double.isNaN(this.zoomTarget) && this.zoomTarget < minBpp) {
               this.zoomTarget = minBpp;
            }
         }

         VoxyMapCameraController.topDown(this.topDownBlend);
         VoxyMapCameraController.collision(!this.foreignView());
         VoxyMapCameraController.update(this.minecraft, this.viewCenterX, this.viewCenterY, this.viewCenterZ, this.viewYaw, this.viewPitch, this.blocksPerPixel);
         this.updateCameraBasis();
      } else {
         VoxyMapCameraController.deactivate();
      }
   }

   private void updateCameraBasis() {
      double pitch = Math.toRadians(VoxyMapCameraController.cameraPitch());
      this.camForwardX = -Math.sin(this.viewYaw) * Math.cos(pitch);
      this.camForwardY = -Math.sin(pitch);
      this.camForwardZ = Math.cos(this.viewYaw) * Math.cos(pitch);
      this.camRightX = Math.cos(this.viewYaw);
      this.camRightZ = Math.sin(this.viewYaw);
      this.camUpX = -Math.sin(this.viewYaw) * Math.sin(pitch);
      this.camUpY = Math.cos(pitch);
      this.camUpZ = Math.cos(this.viewYaw) * Math.sin(pitch);
      this.camTanY = Math.tan(Math.toRadians(VoxyMapCameraController.fov()) * 0.5);
      this.camTanX = this.camTanY * this.width / this.height;
   }


   private String onOff(boolean enabled) {
      return Component.translatable(enabled ? "screen.voxymapaddon.settings.on" : "screen.voxymapaddon.settings.off").getString();
   }

   private static String formatEstimatedSize(long bytes) {
      double megabytes = bytes / 1048576.0;
      return String.format(Locale.ROOT, megabytes < 10.0 ? "%.1f" : "%.0f", megabytes);
   }

   private boolean isInsideXaeroButton(double mouseX, double mouseY) {
      return this.xaeroButtonW > 0
         && mouseX >= this.xaeroButtonX
         && mouseX <= this.xaeroButtonX + this.xaeroButtonW
         && mouseY >= this.xaeroButtonY
         && mouseY <= this.xaeroButtonY + this.xaeroButtonH;
   }

   private boolean isInsideSettingsButton(double mouseX, double mouseY) {
      return this.settingsButtonW > 0
         && mouseX >= this.settingsButtonX
         && mouseX <= this.settingsButtonX + this.settingsButtonW
         && mouseY >= this.settingsButtonY
         && mouseY <= this.settingsButtonY + this.settingsButtonH;
   }

   private boolean isInsideSettingsPanel(double mouseX, double mouseY) {
      return this.settingsOpen
         && this.settingsPanelW > 0
         && mouseX >= this.settingsPanelX
         && mouseX <= this.settingsPanelX + this.settingsPanelW
         && mouseY >= this.settingsPanelY
         && mouseY <= this.settingsPanelY + this.settingsPanelH;
   }

   private boolean handleSettingsClick(double mouseX, double mouseY) {
      return this.handleSettingsClick(mouseX, mouseY, 1);
   }

   private boolean handleSettingsClick(double mouseX, double mouseY, int button) {
      // открытая панель лежит поверх значков справа: щелчок по ней — панели, а не шестерёнке под ней
      if (this.isInsideSettingsButton(mouseX, mouseY) && !this.isInsideSettingsPanel(mouseX, mouseY)) {
         ui().click();
         this.settingsOpen = !this.settingsOpen;
         if (this.settingsOpen) {
            this.settingsPanel().reopen();
            this.settingsOpenedAt = System.nanoTime();
         }

         return true;
      } else if (!this.isInsideSettingsPanel(mouseX, mouseY)) {
         if (this.settingsOpen) {
            this.settingsOpen = false;
            return true;
         } else {
            return false;
         }
      } else {
         this.settingsPanel().mouseClicked(mouseX, mouseY, button);
         return true;
      }
   }

   private dev.aell.voxymapaddon.client.ui.SettingsPanel settingsPanel() {
      if (this.settingsPanel == null) {
         this.settingsPanel = new dev.aell.voxymapaddon.client.ui.SettingsPanel(this);
         this.settingsPanel.setOnClose(() -> this.settingsOpen = false);
      }

      return this.settingsPanel;
   }

   private void drawSettingsPanel(GuiGraphicsExtractor g) {
      float t = ui().vanilla() ? 1.0F : Math.min(1.0F, (System.nanoTime() - this.settingsOpenedAt) / 2.4E8F);
      float e = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
      this.settingsPanelW = Math.min(440, this.width);
      this.settingsPanelH = this.height;
      this.settingsPanelX = this.width - this.settingsPanelW;
      this.settingsPanelY = 0;
      float s = 0.96F + 0.04F * e;
      float pivotX = this.settingsPanelX + this.settingsPanelW;
      float pivotY = this.settingsPanelY;
      g.pose().pushMatrix();
      g.pose().translate(pivotX, pivotY);
      g.pose().scale(s, s);
      g.pose().translate(-pivotX, -pivotY);
      this.settingsPanel().render(g, (int)this.lastMouseX, (int)this.lastMouseY, this.settingsPanelX, this.settingsPanelY, this.settingsPanelW, this.settingsPanelH, e);
      g.pose().popMatrix();
   }

   // ------------------------------------------------------------------ фигуры из меток

   @Override
   public int playerY() {
      return this.minecraft.player != null ? Mth.floor(this.minecraft.player.getY()) : 64;
   }

   @Override
   public void message(String text) {
      this.showTransientMessage(Component.literal(text));
   }

   @Override
   public boolean shapesOpen() {
      return this.shapes.isOpen();
   }

   @Override
   public void toggleShapes() {
      this.shapes.toggle(Mth.floor(this.viewCenterX), Mth.floor(this.viewCenterZ));
   }

   /** Предпросмотр фигуры на карте: метки цветом, центр крестом, подпись. */
   /** Линия маршрута: тёмная подложка и цвет способа передвижения; неизвестная местность и запасной путь — пунктиром. */
   private void drawRoute(GuiGraphicsExtractor g) {
      if (!this.markersVisible() || !dev.aell.voxymapaddon.client.nav.Navigator.active()) {
         return;
      }

      List<dev.aell.voxymapaddon.client.nav.Route.Point> alt = dev.aell.voxymapaddon.client.nav.Navigator.alternativePolyline();
      for (int i = 0; i + 1 < alt.size(); i++) {
         dev.aell.voxymapaddon.client.nav.Route.Point a = alt.get(i);
         dev.aell.voxymapaddon.client.nav.Route.Point b = alt.get(i + 1);
         this.draw3DLine(g, a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.nav.RouteHud.color(a), 0.6F), 1, true);
      }

      List<dev.aell.voxymapaddon.client.nav.Route.Point> line = dev.aell.voxymapaddon.client.nav.Navigator.polyline();
      for (int i = 0; i + 1 < line.size(); i++) {
         dev.aell.voxymapaddon.client.nav.Route.Point a = line.get(i);
         dev.aell.voxymapaddon.client.nav.Route.Point b = line.get(i + 1);
         this.draw3DLine(g, a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_CASING, 4, false);
      }

      for (int i = 0; i + 1 < line.size(); i++) {
         dev.aell.voxymapaddon.client.nav.Route.Point a = line.get(i);
         dev.aell.voxymapaddon.client.nav.Route.Point b = line.get(i + 1);
         this.draw3DLine(g, a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), dev.aell.voxymapaddon.client.nav.RouteHud.color(a), 2, a.unknown());
      }

      // every stop of the trip, numbered in visiting order
      List<dev.aell.voxymapaddon.client.nav.Navigator.Target> stops = dev.aell.voxymapaddon.client.nav.Navigator.stops();
      for (int i = 0; i < stops.size(); i++) {
         dev.aell.voxymapaddon.client.nav.Navigator.Target target = stops.get(i);
         double ty = Double.isNaN(target.y()) ? this.viewCenterY : target.y();
         MapScreen.ScreenPoint end = this.projectToScreen(target.x(), ty, target.z());
         if (end != null) {
            drawDiamond(g, end.x, end.y, 5, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_CASING);
            drawDiamond(g, end.x, end.y, 4, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_WALK);
            if (stops.size() > 1) {
               String number = Integer.toString(i + 1);
               g.text(this.minecraft.font, number, end.x + 7, end.y - 4, 0xFFFFFFFF);
            }
         }
      }
   }

   private void drawShapePreview(GuiGraphicsExtractor g) {
      if (!this.shapes.isOpen() || this.shapes.draft() == null || this.shapes.draft().sampled == null) {
         return;
      }

      var draft = this.shapes.draft();
      var points = draft.sampled.points();
      int n = points.size();
      for (int i = 0; i < n; i++) {
         var p = points.get(i);
         MapScreen.ScreenPoint sp = this.projectToScreen(p.x() + 0.5, this.viewCenterY, p.z() + 0.5);
         if (sp != null && sp.x() > -8 && sp.x() < this.width + 8 && sp.y() > -8 && sp.y() < this.height + 8) {
            int color = draft.colorFor(i, n);
            if (dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla()) {
               g.fill(sp.x() - 3, sp.y() - 3, sp.x() + 3, sp.y() + 3, 0xFF000000);
               g.fill(sp.x() - 2, sp.y() - 2, sp.x() + 2, sp.y() + 2, color);
            } else {
               dev.aell.voxymapaddon.client.ui.Shape.fill(g, sp.x() - 3, sp.y() - 3, 6, 6, 2.0F, 0xFF101018);
               dev.aell.voxymapaddon.client.ui.Shape.fill(g, sp.x() - 2, sp.y() - 2, 4, 4, 1.5F, color);
            }
         }
      }

      MapScreen.ScreenPoint c = this.projectToScreen(draft.centerX + 0.5, this.viewCenterY, draft.centerZ + 0.5);
      if (c != null) {
         g.fill(c.x() - 5, c.y(), c.x() + 6, c.y() + 1, 0xFFFFFFFF);
         g.fill(c.x(), c.y() - 5, c.x() + 1, c.y() + 6, 0xFFFFFFFF);
         String label = Component.translatable(
            "voxymap.shapes.map.label",
            new Object[]{draft.symbol, draft.effectiveName(), Math.round(draft.width), Math.round(draft.height), n}
         ).getString();
         int lw = this.minecraft.font.width(label);
         if (ui().vanilla()) {
            ui().popup(g, c.x() - lw / 2 - 8, c.y() - 28, lw + 16, 18, 1.0F);
         } else {
            dev.aell.voxymapaddon.client.ui.Shape.glass(g, c.x() - lw / 2 - 8, c.y() - 28, lw + 16, 18, 9, dev.aell.voxymapaddon.client.ui.Ui.PANEL_GLASS, dev.aell.voxymapaddon.client.ui.Shape.KIND_CONTROL);
         }

         g.text(this.minecraft.font, label, c.x() - lw / 2, c.y() - 23, 0xFFFFFFFF);
      }
   }

   // ------------------------------------------------------------------ 2D-режим и слои

   /** Фон 2D-карты по показанному измерению. */
   private int dimensionBackground() {
      String path = this.viewedDimension().getPath();
      return "the_nether".equals(path) ? 0xFF1C0907 : "the_end".equals(path) ? 0xFF0D0A12 : 0xFF0B0E16;
   }

   private void draw2D(GuiGraphicsExtractor g) {
      g.fill(0, 0, this.width, this.height, this.dimensionBackground());
      dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.engine2D();
      if (engine == null) {
         return;
      }

      int variant = dev.aell.voxymapaddon.client.map.Map2dEngine.SURFACE;
      if (this.layerMode) {
         variant = this.sliceY;
      } else if (this.caveMap) {
         variant = dev.aell.voxymapaddon.client.map.Map2dEngine.caveVariant(this.sliceY);
      }

      engine.tiles().draw(g, this.width, this.height, this.viewCenterX, this.viewCenterZ, this.blocksPerPixel, variant);
   }

   // ------------------------------------------------------------------ колонка справа: время, погода, сетка, высота

   @Override
   public void setSlice(int y) {
      dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.mode2D ? this.engine2D() : null;
      int min = engine != null ? engine.dim().minY() : this.minecraft.level != null ? this.minecraft.level.getMinY() : -64;
      int max = engine != null ? engine.dim().maxY() : this.minecraft.level != null ? this.minecraft.level.getMaxY() : 320;
      this.sliceY = dev.aell.voxymapaddon.client.compat.Clamp.clamp(y, min, max);
      if (this.cave()) {
         this.caveHintAt = System.nanoTime();
      }
   }

   @Override
   public boolean chunkGrid() {
      return VoxyMapSettings.chunkGridEnabled();
   }

   @Override
   public void toggleChunkGrid() {
      VoxyMapSettings.toggleChunkGrid();
   }

   @Override
   public boolean mapGrid() {
      return VoxyMapSettings.mapGridEnabled();
   }

   @Override
   public void toggleMapGrid() {
      VoxyMapSettings.toggleMapGrid();
   }

   @Override
   public String timeLabel() {
      return Component.translatable(VoxyMapSettings.timeOfDayMode().translationKey()).getString();
   }

   @Override
   public void stepTime(int dir) {
      VoxyMapSettings.stepTimeOfDayMode(dir);
   }

   @Override
   public String weatherLabel() {
      return Component.translatable(VoxyMapSettings.mapWeather().translationKey()).getString();
   }

   @Override
   public void stepWeather(int dir) {
      VoxyMapSettings.stepMapWeather(dir);
   }

   /** Значки на карте (метки, игроки, флаги, схемы) — и в 3D, и в 2D. */
   private boolean markersVisible() {
      return this.mode2D || VoxyMapCameraController.isActive();
   }

   // ------------------------------------------------------------------ список игроков слева

   private final java.util.List<Object[]> playerListRows = new java.util.ArrayList<>();

   /**
    * Игроки в зоне видимости (загруженные клиентом) — постоянно слева под панелью координат: голова, ник, расстояние,
    * ближние сверху. Щелчок по строке скрывает игрока (или NPC) с карты — ник зачёркнут, повторный щелчок возвращает;
    * правый щелчок — карта к игроку.
    */
   private int drawPlayerList(GuiGraphicsExtractor g, int mouseX, int mouseY, int anchorX, int y, boolean alignRight) {
      this.playerListRows.clear();
      if (this.minecraft.level == null || this.minecraft.player == null) {
         return y;
      }

      var self = this.minecraft.player;
      java.util.List<Player> players = new java.util.ArrayList<>(this.minecraft.level.players());
      players.removeIf(p -> p.isSpectator() && p != self);
      players.sort(Comparator.comparingDouble(p -> p == self ? -1.0 : p.distanceTo(self)));
      int rowH = 13;
      int shown = Math.min(players.size(), Math.max(1, (this.height - y - 40) / rowH - 1));
      int w = 150;
      for (int i = 0; i < shown; i++) {
         w = Math.max(w, this.minecraft.font.width(players.get(i).getName().getString()) + 64);
      }

      w = Math.min(w, 220);
      int x = alignRight ? anchorX - w : anchorX;
      int h = 16 + shown * rowH + 4;
      if (ui().vanilla()) {
         ui().popup(g, x, y, w, h, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, 6, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, w, h, 6, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE);
      }

      g.text(this.minecraft.font, Component.translatable("screen.voxymapaddon.players.title", players.size()).getString(), x + 8, y + 5, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.MUTED));
      for (int i = 0; i < shown; i++) {
         Player p = players.get(i);
         int ry = y + 16 + i * rowH;
         boolean over = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + rowH;
         if (over) {
            if (ui().vanilla()) {
               ui().rowHover(g, x + 3, ry, w - 6, rowH, 1.0F, 1.0F);
            } else {
               g.fill(x + 3, ry, x + w - 3, ry + rowH, dev.aell.voxymapaddon.client.ui.Ui.ROW_HOVER);
            }
         }

         Identifier skin = this.resolveCachedSkin(p.getUUID());
         if (skin != null) {
            int headOutline = PlayerHeadPalette.playerHeadOutline(this.minecraft, p.getUUID(), p.getName().getString(), p == self);
            g.fill(x + 7, ry + 1, x + 18, ry + 12, headOutline);
            PlayerHeadIcon.draw(g, skin, x + 8, ry + 2, 9);
         }

         String name = p.getName().getString();
         boolean hidden = VoxyMapSettings.playerHidden(p.getUUID());
         int color = hidden ? tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.FAINT) : p == self ? (ui().vanilla() ? tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.ACCENT) : dev.aell.voxymapaddon.client.ui.Ui.MOD.top()) : tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT);
         g.text(this.minecraft.font, name, x + 21, ry + 3, color);
         if (hidden) {
            g.fill(x + 20, ry + 6, x + 22 + this.minecraft.font.width(name), ry + 7, color);
         }
         if (p != self) {
            String dist = Math.round(p.distanceTo(self)) + "m";
            g.text(this.minecraft.font, dist, x + w - 8 - this.minecraft.font.width(dist), ry + 3, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.FAINT));
         }

         this.playerListRows.add(new Object[]{p.getUUID(), x, ry, w, rowH});
      }

      return y + h;
   }

   // ------------------------------------------------------------------ route modes under the player list

   private static final int ROUTE_BUTTON = 22;
   private static final dev.aell.voxymapaddon.client.nav.Navigator.Style[] ROUTE_STYLES = dev.aell.voxymapaddon.client.nav.Navigator.Style.values();
   private final int[] routeButtonX = new int[ROUTE_STYLES.length];
   private int routeButtonY = Integer.MIN_VALUE;
   private int routeTipIndex = -1;
   private final dev.aell.voxymapaddon.client.ui.Fx routeFx = new dev.aell.voxymapaddon.client.ui.Fx();

   private static dev.aell.voxymapaddon.client.ui.style.Icons routeIcon(dev.aell.voxymapaddon.client.nav.Navigator.Style style) {
      return switch (style) {
         case WALK -> dev.aell.voxymapaddon.client.ui.style.Icons.WALK;
         case SWIM -> dev.aell.voxymapaddon.client.ui.style.Icons.SWIM;
         case RAIL -> dev.aell.voxymapaddon.client.ui.style.Icons.RAIL;
      };
   }

   /** Walk / swim / rail buttons and the time left; only while a route is being followed. */
   private void drawRouteModes(GuiGraphicsExtractor g, int mouseX, int mouseY, int anchorX, int y, boolean alignRight) {
      this.routeButtonY = Integer.MIN_VALUE;
      this.routeTipIndex = -1;
      this.routeStopButtons.clear();
      if (!dev.aell.voxymapaddon.client.nav.Navigator.active()) {
         return;
      }

      this.routeFx.frame();
      var st = ui();
      var font = this.minecraft.font;
      int gap = 4;
      int pad = 8;
      // the box keeps one size: "ETA: <time>" (dots while it is worked out); what is going on is written under it
      String eta;
      String note = null;
      var status = dev.aell.voxymapaddon.client.nav.Navigator.status();
      var progress = dev.aell.voxymapaddon.client.nav.Navigator.progress();
      var route = dev.aell.voxymapaddon.client.nav.Navigator.current();
      String etaLabel = Component.translatable("screen.voxymapaddon.route.eta_label").getString();
      if (status == dev.aell.voxymapaddon.client.nav.Navigator.Status.PLANNING || route == null) {
         eta = etaLabel + " " + ".".repeat(1 + (int)(System.currentTimeMillis() / 400L % 3L));
         note = Component.translatable("screen.voxymapaddon.route.planning").getString();
      } else {
         double seconds = progress != null ? progress.remainingSeconds() : route.seconds();
         eta = Component.translatable("screen.voxymapaddon.route.eta", dev.aell.voxymapaddon.client.nav.RouteText.eta(seconds)).getString();
         if (dev.aell.voxymapaddon.client.nav.Navigator.landFallback() && dev.aell.voxymapaddon.client.nav.Navigator.style() == dev.aell.voxymapaddon.client.nav.Navigator.Style.WALK) {
            note = Component.translatable("screen.voxymapaddon.route.no_land").getString();
         }
      }
      int buttonsW = ROUTE_STYLES.length * ROUTE_BUTTON + (ROUTE_STYLES.length - 1) * gap;
      String widest = Component.translatable("screen.voxymapaddon.route.eta", dev.aell.voxymapaddon.client.nav.RouteText.eta(99 * 3600 + 59 * 60)).getString();
      int w = Math.max(buttonsW, Math.max(font.width(widest), font.width(etaLabel + " ..."))) + pad * 2;
      int h = pad + ROUTE_BUTTON + 6 + 9 + pad - 2;
      int x = alignRight ? anchorX - w : anchorX;
      if (st.vanilla()) {
         st.popup(g, x, y, w, h, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, 6, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, w, h, 6, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE);
      }

      int bx = x + (w - buttonsW) / 2;
      int by = y + pad;
      this.routeButtonY = by;
      var current = dev.aell.voxymapaddon.client.nav.Navigator.style();
      for (int i = 0; i < ROUTE_STYLES.length; i++) {
         var style = ROUTE_STYLES[i];
         int cx = bx + i * (ROUTE_BUTTON + gap);
         this.routeButtonX[i] = cx;
         boolean over = mouseX >= cx && mouseX < cx + ROUTE_BUTTON && mouseY >= by && mouseY < by + ROUTE_BUTTON;
         if (over) {
            this.routeTipIndex = i;
         }
         float hv = st.ease(this.routeFx, style, over ? 1.0F : 0.0F, dev.aell.voxymapaddon.client.ui.Ui.HOVER_MS);
         float act = st.ease(this.routeFx, "a-" + style, style == current ? 1.0F : 0.0F, dev.aell.voxymapaddon.client.ui.Ui.SLIDE_MS);
         boolean enabled = style != dev.aell.voxymapaddon.client.nav.Navigator.Style.RAIL;
         var icon = routeIcon(style);
         if (st.vanilla()) {
            st.iconButton(g, cx, by, ROUTE_BUTTON, ROUTE_BUTTON, icon, hv, act, enabled, 1.0F);
         } else {
            st.button(g, cx, by, ROUTE_BUTTON, ROUTE_BUTTON, hv, act, enabled, 1.0F);
            int size = dev.aell.voxymapaddon.client.ui.style.Icons.SIZE;
            icon.draw(g, cx + (ROUTE_BUTTON - size) / 2, by + (ROUTE_BUTTON - size) / 2, st.labelColor(hv, act, enabled));
         }
      }

      int ty = by + ROUTE_BUTTON + 6;
      // dots grow from a fixed start, so the label does not shuffle sideways as they tick
      int ex = route == null || status == dev.aell.voxymapaddon.client.nav.Navigator.Status.PLANNING
         ? x + (w - font.width(etaLabel + " ...")) / 2
         : x + (w - font.width(eta)) / 2;
      g.text(font, eta, ex, ty, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
      if (note != null) {
         int nx = alignRight ? x + w - font.width(note) : x;
         g.text(font, note, nx, y + h + 4, 0xFFE8E8E8);
      }
      // the stops window keeps its place whether or not a note is showing
      this.drawRouteStops(g, mouseX, mouseY, x, y, w, h, alignRight);
   }

   private void drawRouteModeTip(GuiGraphicsExtractor g) {
      if (this.routeTipIndex < 0) {
         return;
      }
      var style = ROUTE_STYLES[this.routeTipIndex];
      String text = Component.translatable("screen.voxymapaddon.route.style." + style.name().toLowerCase(java.util.Locale.ROOT)).getString();
      var st = ui();
      var font = this.minecraft.font;
      int pad = st.vanilla() ? 4 : 5;
      int w = font.width(text) + pad * 2;
      int h = 16;
      int tx = Math.max(4, Math.min(this.width - w - 4, this.routeButtonX[this.routeTipIndex] + ROUTE_BUTTON / 2 - w / 2));
      int ty = this.routeButtonY + ROUTE_BUTTON + 4;
      if (st.vanilla()) {
         st.popup(g, tx, ty, w, h, 1.0F);
      } else {
         st.tooltip(g, tx, ty, w, h, 1.0F);
      }
      st.text(g, font, text, tx + pad, ty + 4, st.color(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT), 1.0F);
   }

   /** Clickable buttons of the stops window this frame: {x, y, size, stop index, action (0 up, 1 down, 2 remove)}. */
   private final List<int[]> routeStopButtons = new ArrayList<>();
   private static final int STOP_ROW = 14;

   /** The trip's stops in visiting order, each with its ETA and buttons to move it up, down or drop it. */
   private void drawRouteStops(GuiGraphicsExtractor g, int mouseX, int mouseY, int modesX, int modesY, int modesW, int modesH, boolean alignRight) {
      this.routeStopButtons.clear();
      List<dev.aell.voxymapaddon.client.nav.Navigator.Target> stops = dev.aell.voxymapaddon.client.nav.Navigator.stops();
      if (stops.isEmpty()) {
         return;
      }
      var st = ui();
      var font = this.minecraft.font;
      int pad = 6;
      int buttons = 3 * 11;
      int etaW = font.width("99 h 59 min");
      int nameW = 90;
      int w = pad + font.width("9.") + 4 + nameW + 6 + etaW + 4 + buttons + pad;
      String title = Component.translatable("screen.voxymapaddon.route.stops").getString();
      int h = pad + 10 + stops.size() * STOP_ROW + pad - 2;
      // under the ETA box (below the line of text it keeps room for); beside it when the screen is too short
      int x = alignRight ? modesX + modesW - w : modesX;
      int y = modesY + modesH + 16;
      if (y + h > this.height - 4) {
         x = alignRight ? modesX - 6 - w : modesX + modesW + 6;
         y = modesY;
      }
      if (st.vanilla()) {
         st.popup(g, x, y, w, h, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, 6, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, w, h, 6, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE);
      }
      g.text(font, title, x + pad, y + pad, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.MUTED));
      int faint = tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.FAINT);
      int text = tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT);
      for (int i = 0; i < stops.size(); i++) {
         int ry = y + pad + 10 + i * STOP_ROW;
         int tx = x + pad;
         String number = (i + 1) + ".";
         g.text(font, number, tx, ry + 3, faint);
         tx += font.width("9.") + 4;
         String name = stops.get(i).name();
         if (font.width(name) > nameW) {
            name = font.plainSubstrByWidth(name, nameW - font.width("…")) + "…";
         }
         g.text(font, name, tx, ry + 3, text);
         double seconds = dev.aell.voxymapaddon.client.nav.Navigator.secondsTo(i);
         String eta = Double.isNaN(seconds) ? ".".repeat(1 + (int)(System.currentTimeMillis() / 400L % 3L)) : dev.aell.voxymapaddon.client.nav.RouteText.eta(seconds).getString();
         int etaRight = x + w - pad - buttons - 4;
         g.text(font, eta, etaRight - font.width(eta), ry + 3, faint);
         dev.aell.voxymapaddon.client.ui.style.Icons[] icons = {dev.aell.voxymapaddon.client.ui.style.Icons.UP, dev.aell.voxymapaddon.client.ui.style.Icons.DOWN, dev.aell.voxymapaddon.client.ui.style.Icons.CLOSE};
         for (int b = 0; b < 3; b++) {
            int bx = x + w - pad - buttons + b * 11;
            boolean enabled = b == 2 || (b == 0 ? i > 0 : i < stops.size() - 1);
            boolean over = enabled && mouseX >= bx && mouseX < bx + 11 && mouseY >= ry && mouseY < ry + STOP_ROW;
            if (over) {
               g.fill(bx, ry + 1, bx + 11, ry + STOP_ROW - 1, 0x40FFFFFF);
            }
            icons[b].draw(g, bx + 1, ry + 2, enabled ? (over ? 0xFFFFFFFF : text) : 0x40FFFFFF);
            if (enabled) {
               this.routeStopButtons.add(new int[]{bx, ry, 11, i, b});
            }
         }
      }
   }

   private boolean routeStopClick(double mouseX, double mouseY) {
      for (int[] button : this.routeStopButtons) {
         if (mouseX >= button[0] && mouseX < button[0] + button[2] && mouseY >= button[1] && mouseY < button[1] + STOP_ROW) {
            ui().click();
            int index = button[3];
            switch (button[4]) {
               case 0 -> dev.aell.voxymapaddon.client.nav.Navigator.moveStop(this.minecraft, index, index - 1);
               case 1 -> dev.aell.voxymapaddon.client.nav.Navigator.moveStop(this.minecraft, index, index + 1);
               default -> dev.aell.voxymapaddon.client.nav.Navigator.removeStop(this.minecraft, index);
            }
            return true;
         }
      }
      return false;
   }

   private boolean routeModeClick(double mouseX, double mouseY) {
      if (this.routeButtonY == Integer.MIN_VALUE || mouseY < this.routeButtonY || mouseY >= this.routeButtonY + ROUTE_BUTTON) {
         return false;
      }
      for (int i = 0; i < ROUTE_STYLES.length; i++) {
         int cx = this.routeButtonX[i];
         if (mouseX >= cx && mouseX < cx + ROUTE_BUTTON) {
            ui().click();
            if (ROUTE_STYLES[i] == dev.aell.voxymapaddon.client.nav.Navigator.Style.RAIL) {
               this.showTransientMessage(Component.translatable("screen.voxymapaddon.route.rail_soon"));
            } else {
               dev.aell.voxymapaddon.client.nav.Navigator.setStyle(ROUTE_STYLES[i]);
            }
            return true;
         }
      }
      return false;
   }

   /** goTo — правый щелчок: меню игрока (фокус, показать на карте, скрыть); левый — скрыть/вернуть игрока на карте. */
   /** Имя игрока, ушедшего из мира между кадром и кликом: из маркеров или имени цели фокуса. */
   private String focusNameFallback(UUID uuid) {
      for (MapScreen.PlayerMarker marker : this.playerMarkers) {
         if (uuid.equals(marker.uuid)) {
            return marker.name;
         }
      }

      String name = uuid.equals(dev.aell.voxymapaddon.client.map.PlayerFocus.target()) ? dev.aell.voxymapaddon.client.map.PlayerFocus.targetName() : null;
      return name == null ? "?" : name;
   }

   private boolean playerListClick(double mouseX, double mouseY, boolean goTo) {
      for (Object[] row : this.playerListRows) {
         int x = (Integer)row[1];
         int y = (Integer)row[2];
         if (mouseX >= x && mouseX < x + (Integer)row[3] && mouseY >= y && mouseY < y + (Integer)row[4]) {
            if (!goTo) {
               VoxyMapSettings.toggleHiddenPlayer((UUID)row[0]);
               this.capturePlayerMarkers();
               return true;
            }

            Player p = this.minecraft.level == null ? null : this.minecraft.level.getPlayerByUUID((UUID)row[0]);
            this.openPlayerMenu(mouseX, mouseY, (UUID)row[0], p == null ? this.focusNameFallback((UUID)row[0]) : p.getName().getString());
            return true;
         }
      }

      return false;
   }

   /** Игрок под курсором по маркерам прошлого кадра: в кластере из одного — он, из нескольких — ближайший маркер. */
   private MapScreen.PlayerMarker hitTestPlayer(double mouseX, double mouseY) {
      if (this.uiHidden || this.lastPlayerClusters.isEmpty()) {
         return null;
      }

      double radius = 12.0 * VoxyMapSettings.mapMarkerScale().factor();
      MapScreen.PlayerMarkerCluster best = null;
      double bestDistance = Double.POSITIVE_INFINITY;
      for (MapScreen.PlayerMarkerCluster cluster : this.lastPlayerClusters) {
         double distance = this.clusterHoverDistance(cluster, (int)mouseX, (int)mouseY);
         if (distance <= radius && distance < bestDistance) {
            best = cluster;
            bestDistance = distance;
         }
      }

      if (best == null) {
         return null;
      }

      if (best.members.size() == 1) {
         return best.members.getFirst().marker;
      }

      MapScreen.PlayerMarker nearest = null;
      double nearestDistance = Double.POSITIVE_INFINITY;
      for (MapScreen.ProjectedPlayerMarker member : best.members) {
         double distance = Math.hypot(member.point.x - mouseX, member.point.y - mouseY);
         if (distance < nearestDistance) {
            nearest = member.marker;
            nearestDistance = distance;
         }
      }

      return nearest;
   }

   /** Меню игрока: фокус, показать на карте, скрыть/вернуть. */
   private void openPlayerMenu(double mouseX, double mouseY, UUID uuid, String name) {
      if (uuid == null || this.minecraft == null) {
         return;
      }

      boolean focused = dev.aell.voxymapaddon.client.map.PlayerFocus.enabled() && dev.aell.voxymapaddon.client.map.PlayerFocus.isTarget(uuid);
      List<MapContextMenu.Item> items = new ArrayList<>();
      if (focused) {
         items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.focus.off"), true, () -> dev.aell.voxymapaddon.client.map.PlayerFocus.setEnabled(false)));
      } else {
         items.add(
            new MapContextMenu.Item(
               Component.translatable("screen.voxymapaddon.focus.on"),
               dev.aell.voxymapaddon.client.map.VoxyPresence.voxy(),
               () -> {
                  dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(uuid, name);
                  if (this.mode2D) {
                     this.set2D(false);
                  }
               }
            )
         );
      }

      items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.focus.show"), true, () -> this.centerOnPlayerUuid(uuid)));
      boolean hidden = VoxyMapSettings.playerHidden(uuid);
      items.add(
         new MapContextMenu.Item(
            Component.translatable(hidden ? "screen.voxymapaddon.focus.unhide" : "screen.voxymapaddon.focus.hide"),
            true,
            () -> {
               VoxyMapSettings.toggleHiddenPlayer(uuid);
               this.capturePlayerMarkers();
            }
         )
      );
      this.contextMenu.open(mouseX, mouseY, Component.literal(name), items, this.minecraft.font, this.width, this.height);
   }

   /** Одноразово перенести центр карты к игроку (живому или по метке сервера). */
   private void centerOnPlayerUuid(UUID uuid) {
      double px;
      double py;
      double pz;
      Player p = this.minecraft.level == null || this.foreignView() ? null : this.minecraft.level.getPlayerByUUID(uuid);
      if (p != null) {
         px = p.getX();
         py = p.getY();
         pz = p.getZ();
      } else {
         MapScreen.PlayerMarker marker = null;
         for (MapScreen.PlayerMarker m : this.playerMarkers) {
            if (uuid.equals(m.uuid)) {
               marker = m;
               break;
            }
         }

         if (marker == null) {
            return;
         }

         px = marker.x;
         py = marker.y;
         pz = marker.z;
      }

      this.stopFollowing();
      this.viewCenterX = px;
      this.viewCenterY = py;
      this.viewCenterZ = pz;
      this.syncWorldCamera();
   }

   // ------------------------------------------------------------------ F1: карта без интерфейса

   private boolean uiHidden;
   private boolean hudHiddenByMap;

   /** F1 на карте прячет весь её интерфейс и игровой (полоска, чат) — как F1 в игре; повтор возвращает. */
   private void setUiHidden(boolean hidden) {
      this.uiHidden = hidden;
      if (this.minecraft == null) {
         return;
      }

      var hud = this.minecraft.gui.hud;
      if (hidden && !hud.isHidden()) {
         hud.toggle();
         this.hudHiddenByMap = true;
      } else if (!hidden && this.hudHiddenByMap) {
         if (hud.isHidden()) {
            hud.toggle();
         }

         this.hudHiddenByMap = false;
      }
   }

   // ------------------------------------------------------------------ компас и кнопки масштаба

   private static final int COMPASS_W = 26;
   private static final int COMPASS_H = 32;
   private int compassX = -1;
   private int compassY = -1;
   private int compassW = COMPASS_W;
   private int compassH = COMPASS_H;
   private int zoomInX = -1;
   private int zoomInY = -1;
   private int zoomOutX = -1;
   private int zoomOutY = -1;
   private int zoomBtnSize = 22;
   private double yawTarget = Double.NaN;

   /** Top-down: blocks per screen point at the middle of the screen (the view is near-orthographic, so it holds everywhere). */
   private double topDownScale() {
      MapScreen.GroundPoint a = this.mapPointAt(this.width / 2.0 - 50.0, this.height / 2.0);
      MapScreen.GroundPoint b = this.mapPointAt(this.width / 2.0 + 50.0, this.height / 2.0);
      double d = a == null || b == null ? Double.NaN : Math.hypot(b.x - a.x, b.z - a.z) / 100.0;
      return d > 0.0 && Double.isFinite(d) ? d : this.blocksPerPixel;
   }

   /** Куда на экране смотрит север: угол от направления «вверх» по часовой стрелке (в 2D — всегда 0). */
   private double northAngle() {
      if (this.mode2D) {
         return 0.0;
      }

      double far = Math.max(16.0, this.blocksPerPixel * 60.0);
      MapScreen.ScreenPoint a = this.projectToScreen(this.viewCenterX, this.viewCenterY, this.viewCenterZ);
      MapScreen.ScreenPoint b = this.projectToScreen(this.viewCenterX, this.viewCenterY, this.viewCenterZ - far);
      if (a == null || b == null || a.x == b.x && a.y == b.y) {
         return 0.0;
      }

      return Math.atan2(b.x - a.x, -(b.y - a.y));
   }

   /** Компас: стрелка с буквой N всегда показывает на север; щелчок разворачивает 3D-карту севером вверх (как в Google Maps). */
   private void drawCompass(GuiGraphicsExtractor g, int mouseX, int mouseY, int x, int y, float uiScale) {
      this.compassX = x;
      this.compassY = y;
      this.compassW = Math.max(22, Math.round(COMPASS_W * uiScale));
      this.compassH = Math.max(26, Math.round(COMPASS_H * uiScale));
      boolean over = this.compassContains(mouseX, mouseY);
      g.pose().pushMatrix();
      g.pose().translate(x, y);
      g.pose().scale(uiScale, uiScale);

      boolean vanilla = ui().vanilla();
      if (vanilla) {
         ui().labelButton(g, this.minecraft.font, 0, 0, COMPASS_W, COMPASS_H, "", over ? 1.0F : 0.0F, true, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, 0, 0, COMPASS_W, COMPASS_H, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, over ? dev.aell.voxymapaddon.client.ui.Ui.ROW_HOVER : dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, 0, 0, COMPASS_W, COMPASS_H, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, 1.0F, over ? dev.aell.voxymapaddon.client.ui.Ui.ACCENT : dev.aell.voxymapaddon.client.ui.Ui.EDGE);
      }

      int nw = this.minecraft.font.width("N");
      g.text(this.minecraft.font, "N", (COMPASS_W - nw) / 2, 3, vanilla ? 0xFFFFFFFF : over ? dev.aell.voxymapaddon.client.ui.Ui.ACCENT : dev.aell.voxymapaddon.client.ui.Ui.TEXT);

      float cx = COMPASS_W / 2.0F;
      float cy = 20.0F;
      double angle = this.northAngle();

      g.pose().pushMatrix();
      g.pose().translate(cx, cy);
      g.pose().rotate((float)angle);

      int northBright = vanilla ? 0xFFFF5555 : 0xFF60A5FA;
      int northDark = vanilla ? 0xFFAA0000 : dev.aell.voxymapaddon.client.ui.Ui.ACCENT;
      int southBright = vanilla ? 0xFFFFFFFF : 0xFFE2E8F0;
      int southDark = vanilla ? 0xFFA0A0A0 : 0xFF94A3B8;

      int needleLen = 7;
      int halfW = 3;

      for (int row = -needleLen; row <= 0; row++) {
         int rw = Math.round((float)halfW * (needleLen + row) / (float)needleLen);
         if (rw > 0) {
            g.fill(-rw, row, 0, row + 1, northBright);
            g.fill(0, row, rw + 1, row + 1, northDark);
         } else {
            g.fill(0, row, 1, row + 1, northBright);
         }
      }

      for (int row = 1; row <= needleLen; row++) {
         int rw = Math.round((float)halfW * (needleLen - row) / (float)needleLen);
         if (rw > 0) {
            g.fill(-rw, row, 0, row + 1, southBright);
            g.fill(0, row, rw + 1, row + 1, southDark);
         } else {
            g.fill(0, row, 1, row + 1, southBright);
         }
      }

      g.fill(-1, -1, 2, 2, 0xFF0F172A);
      g.fill(0, 0, 1, 1, 0xFFFFFFFF);

      g.pose().popMatrix();
      g.pose().popMatrix();
   }

   private boolean compassContains(double mouseX, double mouseY) {
      return this.compassX >= 0
         && mouseX >= this.compassX
         && mouseX < this.compassX + this.compassW
         && mouseY >= this.compassY
         && mouseY < this.compassY + this.compassH;
   }

   private void drawZoomButtons(GuiGraphicsExtractor g, int mouseX, int mouseY, int x, int y, float uiScale) {
      int btn = Math.max(18, Math.round(22 * uiScale));
      this.zoomBtnSize = btn;
      this.zoomInX = x;
      this.zoomInY = y;
      this.zoomOutX = x;
      this.zoomOutY = y + btn + 4;
      boolean overIn = mouseX >= this.zoomInX && mouseX < this.zoomInX + btn && mouseY >= this.zoomInY && mouseY < this.zoomInY + btn;
      boolean overOut = mouseX >= this.zoomOutX && mouseX < this.zoomOutX + btn && mouseY >= this.zoomOutY && mouseY < this.zoomOutY + btn;
      this.flatButton(g, this.zoomInX, this.zoomInY, btn, btn, "+", overIn, false);
      this.flatButton(g, this.zoomOutX, this.zoomOutY, btn, btn, "−", overOut, false);
   }

   private boolean zoomButtonsClick(double mouseX, double mouseY) {
      if (this.zoomInX >= 0 && mouseX >= this.zoomInX && mouseX < this.zoomInX + this.zoomBtnSize && mouseY >= this.zoomInY && mouseY < this.zoomInY + this.zoomBtnSize) {
         this.zoomAt(this.width / 2.0, this.height / 2.0, 0.8);
         return true;
      } else if (this.zoomOutX >= 0 && mouseX >= this.zoomOutX && mouseX < this.zoomOutX + this.zoomBtnSize && mouseY >= this.zoomOutY && mouseY < this.zoomOutY + this.zoomBtnSize) {
         this.zoomAt(this.width / 2.0, this.height / 2.0, 1.25);
         return true;
      } else {
         return false;
      }
   }

   /** Плавно развернуть 3D-карту севером вверх (ближайшим поворотом). */
   private void alignNorth() {
      if (this.mode2D) {
         return;
      }

      double target = Math.PI;
      double base = this.viewYaw - target;
      double turns = Math.round(base / (Math.PI * 2.0));
      this.yawTarget = target + turns * Math.PI * 2.0;
      this.stopFollowing();
   }

   // ------------------------------------------------------------------ выделение чанков (2D, ПКМ)

   /** Выделение в чанках (или в клетках карт, если selectionMaps): {x1, z1, x2, z2} (углы в любом порядке); null — нет. */
   private int[] selection;
   private boolean selecting;
   /** Выделение по клеткам ванильных карт (режим карт: включена сетка «Карты»), сторона — масштаб сетки. */
   private boolean selectionMaps;
   private int selectionSide = 128;
   /** Клетка карты под правым щелчком, пока открыто меню в режиме карт: {x0, z0, x1, z1} в блоках. */
   private int[] contextZone;
   private final java.util.List<Object[]> selectionButtons = new java.util.ArrayList<>();

   /** Режим карт: 2D и включена сетка ванильных карт — выделение по клеткам карт и разметка мап-артов. */
   private boolean mapMode() {
      return this.mode2D && VoxyMapSettings.mapGridEnabled() && !this.foreignView();
   }

   private int[] selectionBlocks() {
      int[] s = this.selection;
      int cx0 = Math.min(s[0], s[2]);
      int cz0 = Math.min(s[1], s[3]);
      int cx1 = Math.max(s[0], s[2]);
      int cz1 = Math.max(s[1], s[3]);
      if (this.selectionMaps) {
         int side = this.selectionSide;
         return new int[]{
            dev.aell.voxymapaddon.client.map.MapMarks.cellMin(cx0, side), dev.aell.voxymapaddon.client.map.MapMarks.cellMin(cz0, side),
            dev.aell.voxymapaddon.client.map.MapMarks.cellMin(cx1 + 1, side), dev.aell.voxymapaddon.client.map.MapMarks.cellMin(cz1 + 1, side)
         };
      }

      return new int[]{cx0 << 4, cz0 << 4, (cx1 + 1) << 4, (cz1 + 1) << 4};
   }

   /** Клетка карты под точкой мира. */
   private static int[] mapCellAt(double x, double z) {
      int side = dev.aell.voxymapaddon.client.map.MapMarks.side();
      int i = dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(x, side);
      int j = dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(z, side);
      return new int[]{
         dev.aell.voxymapaddon.client.map.MapMarks.cellMin(i, side), dev.aell.voxymapaddon.client.map.MapMarks.cellMin(j, side),
         dev.aell.voxymapaddon.client.map.MapMarks.cellMin(i + 1, side), dev.aell.voxymapaddon.client.map.MapMarks.cellMin(j + 1, side)
      };
   }

   /**
    * Плитка меню «Разметить карту»: зона — выделение по клеткам карт, если щелчок в нём, иначе клетка под курсором.
    * Пока меню открыто, зона подсвечена золотом (contextZone). Уже размеченная зона — «Убрать разметку».
    */
   private MapContextMenu.Item mapMarkTile(double wx, double wz, String worldId) {
      int[] zone = mapCellAt(wx, wz);
      if (this.selection != null && this.selectionMaps) {
         int[] sel = this.selectionBlocks();
         if (wx >= sel[0] && wx < sel[2] && wz >= sel[1] && wz < sel[3]) {
            zone = sel;
         }
      }

      int[] target = zone;
      this.contextZone = target;
      int side = dev.aell.voxymapaddon.client.map.MapMarks.side();
      int cells = Math.max(1, (target[2] - target[0]) / side) * Math.max(1, (target[3] - target[1]) / side);
      boolean marked = dev.aell.voxymapaddon.client.map.MapMarks.find(worldId, target[0], target[1], target[2], target[3]) != null;
      String key = marked ? "screen.voxymapaddon.mapmark.unmark" : cells > 1 ? "screen.voxymapaddon.mapmark.mark_many" : "screen.voxymapaddon.mapmark.mark";
      return new MapContextMenu.Item(Component.translatable(key, cells), true, () -> this.toggleMapMarks(target), true, dev.aell.voxymapaddon.client.ui.MapIcon.STACK);
   }

   /** Поставить или убрать разметку зоны (4 угловые метки группой). */
   private void toggleMapMarks(int[] zone) {
      String worldId = this.currentVoxyWorldId();
      if (worldId == null) {
         return;
      }

      var existing = dev.aell.voxymapaddon.client.map.MapMarks.find(worldId, zone[0], zone[1], zone[2], zone[3]);
      if (existing != null) {
         dev.aell.voxymapaddon.client.map.MapMarks.remove(existing);
         this.showTransientMessage(Component.translatable("screen.voxymapaddon.mapmark.removed", existing.name));
         return;
      }

      dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.engine2D();
      double fallback = this.minecraft.player != null ? this.minecraft.player.getY() : 64.0;
      var group = dev.aell.voxymapaddon.client.map.MapMarks.create(worldId, zone[0], zone[1], zone[2], zone[3],
         (x, z) -> engine == null ? Double.NaN : engine.topAt(x, z), fallback);
      if (group != null) {
         this.showTransientMessage(Component.translatable("screen.voxymapaddon.mapmark.done", group.name));
      }
   }

   private void drawSelection(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      this.selectionButtons.clear();
      if (this.selection == null) {
         return;
      }

      if (!this.mode2D) {
         this.selection = null;
         return;
      }

      int[] b = this.selectionBlocks();
      MapScreen.ScreenPoint p0 = this.projectToScreen(b[0], this.viewCenterY, b[1]);
      MapScreen.ScreenPoint p1 = this.projectToScreen(b[2], this.viewCenterY, b[3]);
      if (p0 == null || p1 == null) {
         return;
      }

      int accent = this.selectionMaps ? dev.aell.voxymapaddon.client.map.MapMarks.tint(1.0F) : dev.aell.voxymapaddon.client.ui.Ui.MOD.left();
      if (!this.selectionMaps) {
         // выделение карт подсвечено золотом под панелями (drawMapZones)
         g.fill(p0.x, p0.y, p1.x, p1.y, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(accent, 0.18F));
         this.drawSolidLine(g, p0.x, p0.y, p1.x, p0.y, accent);
         this.drawSolidLine(g, p1.x, p0.y, p1.x, p1.y, accent);
         this.drawSolidLine(g, p1.x, p1.y, p0.x, p1.y, accent);
         this.drawSolidLine(g, p0.x, p1.y, p0.x, p0.y, accent);
      }

      if (this.selecting) {
         return;
      }

      // панель действий под выделением
      String title;
      String[][] actions;
      if (this.selectionMaps) {
         int mapsX = (b[2] - b[0]) / this.selectionSide;
         int mapsZ = (b[3] - b[1]) / this.selectionSide;
         String worldId = this.currentVoxyWorldId();
         boolean marked = dev.aell.voxymapaddon.client.map.MapMarks.find(worldId, b[0], b[1], b[2], b[3]) != null;
         title = Component.translatable("screen.voxymapaddon.select.maps_title", mapsX, mapsZ, mapsX * mapsZ, b[0], b[2] - 1, b[1], b[3] - 1).getString();
         actions = new String[][]{
            {"mapmarks", Component.translatable(marked ? "screen.voxymapaddon.mapmark.unmark" : "screen.voxymapaddon.mapmark.mark_short").getString()},
            {"area", Component.translatable("screen.voxymapaddon.select.area").getString()},
            {"shot", Component.translatable("screen.voxymapaddon.select.screenshot").getString()},
            {"close", "×"}
         };
      } else {
         int chunksX = (b[2] - b[0]) >> 4;
         int chunksZ = (b[3] - b[1]) >> 4;
         title = Component.translatable("screen.voxymapaddon.select.title", chunksX, chunksZ, chunksX * chunksZ).getString();
         actions = new String[][]{
            {"area", Component.translatable("screen.voxymapaddon.select.area").getString()},
            {"shot", Component.translatable("screen.voxymapaddon.select.screenshot").getString()},
            {"marks", Component.translatable("screen.voxymapaddon.select.marks").getString()},
            {"close", "×"}
         };
      }
      int pad = 6;
      int bw = 0;
      for (String[] a : actions) {
         bw += this.minecraft.font.width(a[1]) + 14 + 4;
      }

      int pw = Math.max(this.minecraft.font.width(title), bw - 4) + pad * 2;
      int ph = 12 + 20 + pad * 2;
      int px = dev.aell.voxymapaddon.client.compat.Clamp.clamp((p0.x + p1.x) / 2 - pw / 2, 8, Math.max(8, this.width - pw - 8));
      int py = dev.aell.voxymapaddon.client.compat.Clamp.clamp(Math.max(p0.y, p1.y) + 8, 8, Math.max(8, this.height - ph - 40));
      if (ui().vanilla()) {
         ui().popup(g, px, py, pw, ph, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, px, py, pw, ph, 8, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, px, py, pw, ph, 8, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(accent, 0.7F));
      }

      g.text(this.minecraft.font, title, px + pad, py + pad + 1, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
      int bx = px + pad;
      int by = py + pad + 14;
      for (String[] a : actions) {
         int w = this.minecraft.font.width(a[1]) + 14;
         boolean over = mouseX >= bx && mouseX < bx + w && mouseY >= by && mouseY < by + 18;
         if (ui().vanilla()) {
            ui().labelButton(g, this.minecraft.font, bx, by, w, 18, a[1], over ? 1.0F : 0.0F, true, 1.0F);
         } else {
            dev.aell.voxymapaddon.client.ui.Shape.fill(g, bx, by, w, 18, 5, over ? dev.aell.voxymapaddon.client.ui.Ui.withAlpha(accent, 0.55F) : dev.aell.voxymapaddon.client.ui.Ui.ROW_HOVER);
            g.centeredText(this.minecraft.font, a[1], bx + w / 2, by + 5, dev.aell.voxymapaddon.client.ui.Ui.TEXT);
         }
         this.selectionButtons.add(new Object[]{a[0], bx, by, w});
         bx += w + 4;
      }
   }

   private boolean selectionPanelClick(double mouseX, double mouseY) {
      for (Object[] b : this.selectionButtons) {
         int x = (Integer)b[1];
         int y = (Integer)b[2];
         int w = (Integer)b[3];
         if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 18) {
            this.selectionAction((String)b[0]);
            return true;
         }
      }

      return false;
   }

   private void selectionAction(String action) {
      int[] b = this.selectionBlocks();
      int sx = b[2] - b[0];
      int sz = b[3] - b[1];
      switch (action) {
         case "area" -> {
            // площадь: чанки, блоки, размеры — в сообщение и в буфер обмена
            String text = Component.translatable("screen.voxymapaddon.select.area.result", sx >> 4, sz >> 4, (sx >> 4) * (sz >> 4), sx, sz, (long)sx * sz).getString();
            this.minecraft.keyboardHandler.setClipboard(text);
            this.showTransientMessage(Component.literal(text + " · " + Component.translatable("screen.voxymapaddon.select.copied").getString()));
         }
         case "shot" -> {
            dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.engine2D();
            if (engine == null) {
               return;
            }

            int variant = this.layerMode ? this.sliceY : this.caveMap ? dev.aell.voxymapaddon.client.map.Map2dEngine.caveVariant(this.sliceY) : dev.aell.voxymapaddon.client.map.Map2dEngine.SURFACE;
            this.showTransientMessage(Component.translatable("screen.voxymapaddon.select.screenshot.wait"));
            engine.exportArea(b[0], b[1], b[2], b[3], variant, this.minecraft.gameDirectory.toPath().resolve("screenshots"))
               .whenComplete((file, error) -> this.minecraft.execute(() -> this.showTransientMessage(error == null
                  ? Component.translatable("screen.voxymapaddon.select.screenshot.done", file.getFileName().toString())
                  : Component.translatable("screen.voxymapaddon.select.screenshot.fail"))));
         }
         case "marks" -> {
            // метки по углам выделения с общим названием «Зона N»
            String worldId = this.currentVoxyWorldId();
            if (worldId == null) {
               return;
            }

            int zone = 1;
            for (WaypointManager.Waypoint w : WaypointManager.forWorld(worldId)) {
               if (w.name().startsWith("Зона ")) {
                  try {
                     zone = Math.max(zone, Integer.parseInt(w.name().substring(5).split(" ")[0]) + 1);
                  } catch (NumberFormatException ignored) {
                  }
               }
            }

            String[] corners = {"СЗ", "СВ", "ЮВ", "ЮЗ"};
            int[][] at = {{b[0], b[1]}, {b[2] - 1, b[1]}, {b[2] - 1, b[3] - 1}, {b[0], b[3] - 1}};
            dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.engine2D();
            for (int i = 0; i < 4; i++) {
               double top = engine == null ? Double.NaN : engine.topAt(at[i][0] + 0.5, at[i][1] + 0.5);
               double y = Double.isNaN(top) ? (this.minecraft.player != null ? this.minecraft.player.getY() : 64.0) : top;
               WaypointManager.add(worldId, "Зона " + zone + " " + corners[i], at[i][0] + 0.5, y, at[i][1] + 0.5, 0xFF4FA3FF, false);
            }

            this.showTransientMessage(Component.translatable("screen.voxymapaddon.select.marks.done", zone));
         }
         case "mapmarks" -> this.toggleMapMarks(b);
         default -> this.selection = null;
      }
   }

   /** Срез слоёв и пещерный срез следуют за игроком, пока включено «Авто»; 3D-срез уходит в шейдер Voxy. */
   private void updateSlice() {
      if (this.sliceAuto && this.minecraft.player != null && (this.layerMode || this.caveMap)) {
         this.sliceY = Mth.floor(this.minecraft.player.getY()) + (this.layerMode ? 1 : 3);
      }

      dev.aell.voxymapaddon.client.map.MapLayers.set3D(!this.mode2D && this.layerMode, this.sliceY);
      dev.aell.voxymapaddon.client.map.MapViewState.sliceY = this.sliceY;
      dev.aell.voxymapaddon.client.map.MapViewState.sliceAuto = this.sliceAuto;
      dev.aell.voxymapaddon.client.map.MapViewState.level = this.minecraft.level;
      if (!this.mode2D && this.layerMode) {
         dev.aell.voxymapaddon.client.map.MapLayers.setView(this.viewCenterX, this.viewCenterZ, this.blocksPerPixel, this.visibleGroundBounds());
      }
   }

   @Override
   public boolean is2D() {
      return this.mode2D || this.topDown;
   }

   @Override
   public boolean flat2D() {
      return this.mode2D;
   }

   /** Classic controls: the old flat 2D map and rotation about the screen centre. Without Voxy only the flat map exists. */
   private boolean classic() {
      return VoxyMapSettings.classicControls() || !dev.aell.voxymapaddon.client.map.VoxyPresence.voxy();
   }

   /** The classic-controls setting can change while the map is open: move to the matching 2D view. */
   private void followControlStyle() {
      boolean classic = this.classic();
      if (!classic && this.mode2D) {
         this.set2DClassic(false);
         this.topDown = true;
         this.topDownBlend = 1.0;
         this.topDownPickUntil = 0L;
         dev.aell.voxymapaddon.client.map.MapViewState.twoD = true;
      } else if (classic && this.topDown) {
         this.topDown = false;
         this.topDownBlend = 0.0;
         this.set2DClassic(true);
      }
   }

   @Override
   public void set2D(boolean on) {
      if (this.classic()) {
         this.set2DClassic(on);
         return;
      }

      if (this.mode2D) {
         this.set2DClassic(false);
      }

      if (on == this.topDown) {
         return;
      }

      this.topDown = on;
      dev.aell.voxymapaddon.client.map.MapViewState.twoD = on;
      this.pivotOnScreenCentre();
   }

   /**
    * Like Google Maps: turning to top-down pivots on the ground at the middle of the screen, not on the map's centre
    * height. The turn starts once the ground there is found (or after a short wait).
    */
   private void pivotOnScreenCentre() {
      if (this.focusFollowing() || this.width <= 0 || this.height <= 0 || !VoxyMapCameraController.isActive()) {
         this.topDownPickUntil = 0L;
         return;
      }

      long until = System.nanoTime() + 250_000_000L;
      this.topDownPickUntil = until;
      this.pickQuietly(this.width / 2.0, this.height / 2.0, hit -> {
         if (hit != null && this.topDownPickUntil == until && Double.isFinite(hit.y())) {
            this.centreOnKeepingView(hit.x(), hit.y(), hit.z());
         }

         if (this.topDownPickUntil == until) {
            this.topDownPickUntil = 0L;
         }
      });
   }

   /** How far a pick may reach: past the map camera's distance (up to 40 km, top-down) to the far side of the view. */
   private double pickReach() {
      double dx = VoxyMapCameraController.cameraX() - VoxyMapCameraController.centerX();
      double dy = VoxyMapCameraController.cameraY() - VoxyMapCameraController.centerY();
      double dz = VoxyMapCameraController.cameraZ() - VoxyMapCameraController.centerZ();
      return Math.max(32768.0, Math.sqrt(dx * dx + dy * dy + dz * dz) * 3.0);
   }

   /** Right-press: grab the ground point under the mouse to turn around (new controls). */
   private void grabPivot(double mouseX, double mouseY) {
      this.pivotX = Double.NaN;
      this.pivotTurned = false;
      if (this.classic() || this.mode2D || this.focusFollowing() || !VoxyMapCameraController.isActive()) {
         return;
      }

      VoxyMapPicker.Hit near = this.hoverCursorHit;
      if (near != null && Math.hypot(mouseX - this.lastHoverCursorPickMouseX, mouseY - this.lastHoverCursorPickMouseY) <= 3.0) {
         this.setPivot(near.x(), near.y(), near.z(), mouseX, mouseY);
      } else {
         MapScreen.GroundPoint flat = this.mapPointAt(mouseX, mouseY);
         if (flat != null) {
            this.setPivot(flat.x, this.viewCenterY, flat.z, mouseX, mouseY);
         }
      }

      // the exact surface point arrives a moment later. Before the turn starts it simply replaces the estimate; once
      // turning, it is held where it now shows on screen (no jump) and the rest of the turn goes around it
      final long press = ++this.pivotPress;
      this.pickQuietly(mouseX, mouseY, hit -> {
         if (hit == null || !this.middleDragging || press != this.pivotPress) {
            return;
         }

         if (!this.pivotTurned) {
            this.setPivot(hit.x(), hit.y(), hit.z(), mouseX, mouseY);
         } else {
            MapScreen.ScreenPoint at = this.projectToScreen(hit.x(), hit.y(), hit.z());
            if (at != null) {
               this.setPivot(hit.x(), hit.y(), hit.z(), at.fx(), at.fy());
            }
         }
      });
   }

   private void setPivot(double x, double y, double z, double screenX, double screenY) {
      this.pivotX = x;
      this.pivotY = y;
      this.pivotZ = z;
      this.pivotScreenX = screenX;
      this.pivotScreenY = screenY;
   }

   private double distanceToCamera(double x, double y, double z) {
      double dx = x - VoxyMapCameraController.cameraX();
      double dy = y - VoxyMapCameraController.cameraY();
      double dz = z - VoxyMapCameraController.cameraZ();
      return Math.sqrt(dx * dx + dy * dy + dz * dz);
   }

   /**
    * Orbit: after the view turned, put the camera back at the same distance from the pivot, on the line through the
    * screen point where the pivot was grabbed. The camera swings around the pivot (as in Google Earth) instead of turning
    * in place; the map centre follows the camera along its view line.
    */
   /**
    * Middle-drag in 2D: turning stays in 2D, but a steady upward drag past a little resistance tilts out to 3D, the
    * view following the mouse (drag back down to settle into 2D again).
    */
   private void tiltOutOf2D(double deltaY) {
      this.tiltOut = Math.max(0.0, this.tiltOut - deltaY);
      double out = this.tiltOut - TILT_RESIST;
      if (!this.blendDriven) {
         if (out <= 0.0 || this.topDownBlend < 1.0) {
            return;
         }

         this.topDown = false;
         dev.aell.voxymapaddon.client.map.MapViewState.twoD = false;
         this.topDownPickUntil = 0L;
         this.viewPitch = 1.285;
         this.blendDriven = true;
      }

      this.topDownBlend = dev.aell.voxymapaddon.client.compat.Clamp.clamp(1.0 - out / TILT_SPAN, 0.0, 1.0);
      if (this.topDownBlend >= 1.0) {
         this.topDown = true;
         dev.aell.voxymapaddon.client.map.MapViewState.twoD = true;
         this.blendDriven = false;
      } else if (this.topDownBlend <= 0.0) {
         // fully 3D: from here the drag tilts as usual
         this.blendDriven = false;
      }
   }

   private void orbitPivot(double distance) {
      if (!(distance > 0.0) || !Double.isFinite(distance)) {
         return;
      }

      VoxyMapPicker.Ray ray = this.mapRayAt(this.pivotScreenX, this.pivotScreenY);
      if (ray == null) {
         return;
      }

      double len = Math.sqrt(ray.directionX() * ray.directionX() + ray.directionY() * ray.directionY() + ray.directionZ() * ray.directionZ());
      double fl = Math.sqrt(this.camForwardX * this.camForwardX + this.camForwardY * this.camForwardY + this.camForwardZ * this.camForwardZ);
      double range = this.distanceToCamera(VoxyMapCameraController.centerX(), VoxyMapCameraController.centerY(), VoxyMapCameraController.centerZ());
      if (!(len > 0.0) || !(fl > 0.0) || !(range > 0.0)) {
         return;
      }

      double camX = this.pivotX - ray.directionX() / len * distance;
      double camY = this.pivotY - ray.directionY() / len * distance;
      double camZ = this.pivotZ - ray.directionZ() / len * distance;
      double cx = camX + this.camForwardX / fl * range;
      double cy = camY + this.camForwardY / fl * range;
      double cz = camZ + this.camForwardZ / fl * range;
      if (Double.isFinite(cx) && Double.isFinite(cy) && Double.isFinite(cz)) {
         this.viewCenterX = cx;
         this.viewCenterY = cy;
         this.viewCenterZ = cz;
         // the centre now comes from where the camera really is, ground lift included
         VoxyMapCameraController.absorbLift();
      }
   }

   /** After an orbit the map centre may float above or below the ground: put it on the ground at the screen centre. */
   private void groundCentre() {
      if (this.classic() || this.mode2D || this.focusFollowing() || this.width <= 0 || this.height <= 0 || !VoxyMapCameraController.isActive()) {
         return;
      }

      this.pickQuietly(this.width / 2.0, this.height / 2.0, hit -> {
         if (hit != null && !this.middleDragging && Double.isFinite(hit.y())) {
            this.centreOnKeepingView(hit.x(), hit.y(), hit.z());
         }
      });
   }

   /**
    * Move the map centre to a point on the screen-centre line without changing the picture: the zoom is set so the
    * ground there spans what it spanned before (the camera stays put while it can stand that far back).
    */
   private void centreOnKeepingView(double x, double y, double z) {
      double distance = this.distanceToCamera(x, y, z);
      double fov = Math.toRadians(VoxyMapCameraController.fov());
      if (!(distance > 0.0) || !(fov > 0.0) || this.minecraft == null || this.minecraft.level == null) {
         return;
      }

      double span = 2.0 * distance * Math.tan(fov * 0.5);
      boolean end = "minecraft:the_end".equals(this.minecraft.level.dimension().identifier().toString());
      double lo = Math.log(VoxyMapCameraController.minBlocksPerPixel());
      double hi = Math.log(VoxyMapCameraController.MAX_RANGE / 210.0);
      for (int i = 0; i < 48; i++) {
         double mid = (lo + hi) * 0.5;
         VoxyMapCameraController.Pose pose = VoxyMapCameraController.pose(end, x, y, z, this.viewYaw, this.viewPitch, Math.exp(mid), 0.0);
         double dx = pose.x() - x;
         double dy = pose.y() - y;
         double dz = pose.z() - z;
         double poseSpan = 2.0 * Math.sqrt(dx * dx + dy * dy + dz * dz) * Math.tan(Math.toRadians(pose.fov()) * 0.5);
         if (poseSpan < span) {
            lo = mid;
         } else {
            hi = mid;
         }
      }

      this.viewCenterX = x;
      this.viewCenterY = y;
      this.viewCenterZ = z;
      this.blocksPerPixel = Math.exp((lo + hi) * 0.5);
      this.zoomTarget = Double.NaN;
      VoxyMapCameraController.absorbLift();
      this.syncWorldCamera();
   }

   private void set2DClassic(boolean on) {
      if (on == this.mode2D) {
         return;
      }

      if (!on && !dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         // 3D-вид рисует Voxy: без него остаётся 2D
         this.showTransientMessage(Component.translatable("screen.voxymapaddon.mode.needs_voxy"));
         return;
      }


      this.mode2D = on;
      dev.aell.voxymapaddon.client.map.MapViewState.twoD = on;
      if (on) {
         this.yaw3D = this.viewYaw;
         this.viewYaw = 0.0;
         this.blocksPerPixel = Math.min(this.blocksPerPixel, 64.0);
         VoxyMapCameraController.deactivate();
      } else {
         this.viewYaw = this.yaw3D;
         this.syncWorldCamera();
      }
   }

   @Override
   public boolean cave() {
      return this.caveMap && !this.layerMode;
   }

   @Override
   public void setCave(boolean on) {
      if (on && !ServerRules.cavesAllowed()) {
         return;
      }

      this.caveMap = on;
      dev.aell.voxymapaddon.client.map.MapViewState.cave = on;
      this.caveHintAt = on ? System.nanoTime() : 0L;
      if (on) {
         this.setLayers(false);
      }

      if (on && this.minecraft.player != null) {
         this.sliceY = Mth.floor(this.minecraft.player.getY()) + 3;
         this.sliceAuto = true;
      }
   }

   @Override
   public boolean layers() {
      return this.layerMode;
   }

   @Override
   public void setLayers(boolean on) {
      if (on == this.layerMode) {
         return;
      }

      this.layerMode = on;
      dev.aell.voxymapaddon.client.map.MapViewState.layers = on;
      if (on) {
         this.caveMap = false;
         dev.aell.voxymapaddon.client.map.MapViewState.cave = false;
         if (this.minecraft.player != null) {
            this.sliceY = Mth.floor(this.minecraft.player.getY()) + 1;
         }

         this.sliceAuto = false;
      }

      this.updateSlice();
   }

   @Override
   public int slice() {
      return this.sliceY;
   }

   @Override
   public int sliceMin() {
      dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.mode2D ? this.engine2D() : null;
      return engine != null ? engine.dim().minY() : this.minecraft.level != null ? this.minecraft.level.getMinY() : -64;
   }

   @Override
   public int sliceMax() {
      dev.aell.voxymapaddon.client.map.Map2dEngine engine = this.mode2D ? this.engine2D() : null;
      return engine != null ? engine.dim().maxY() : this.minecraft.level != null ? this.minecraft.level.getMaxY() : 320;
   }

   @Override
   public boolean playerFocus() {
      return VoxyMapSettings.playerFocus();
   }

   @Override
   public void togglePlayerFocus() {
      VoxyMapSettings.togglePlayerFocus();
   }

   @Override
   public boolean focusSuspended() {
      return dev.aell.voxymapaddon.client.map.PlayerFocus.suspended();
   }

   @Override
   public String focusTargetName() {
      return dev.aell.voxymapaddon.client.map.PlayerFocus.targetName();
   }

   @Override
   public double focusSize() {
      return VoxyMapSettings.focusSize();
   }

   @Override
   public void setFocusSize(double size, boolean save) {
      VoxyMapSettings.setFocusSize(size, save);
   }

   @Override
   public void addSlice(int delta) {
      this.setSlice(this.sliceY + delta);
   }

   @Override
   public boolean sliceAuto() {
      return this.sliceAuto;
   }

   @Override
   public void setSliceAuto(boolean on) {
      this.sliceAuto = on;
      if (this.cave()) {
         this.caveHintAt = System.nanoTime();
      }
   }

   // ------------------------------------------------------------------ измерения и пещеры (строка слева)

   /** Показана ли карта не того измерения, где игрок. */
   private boolean foreignView() {
      if (this.viewedEntry == null || this.viewedEntry.current()) {
         return false;
      }

      // игрок мог сам перейти в показанное измерение — тогда оно уже своё
      dev.aell.voxymapaddon.client.map.Map2dEngine base = dev.aell.voxymapaddon.client.map.Map2dEngine.get();
      return base == null || !base.key().equals(this.viewedEntry.key());
   }

   /** 2D-движок показанного измерения. */
   private dev.aell.voxymapaddon.client.map.Map2dEngine engine2D() {
      return this.foreignView()
         ? dev.aell.voxymapaddon.client.map.Map2dEngine.view(this.viewedEntry.key())
         : dev.aell.voxymapaddon.client.map.Map2dEngine.get();
   }

   @Override
   public dev.aell.voxymapaddon.client.map.MapWorlds.Entry viewedEntry() {
      return this.foreignView() ? this.viewedEntry : null;
   }

   /** Показанное измерение (у своего — измерение игрока). */
   private net.minecraft.resources.Identifier viewedDimension() {
      if (this.foreignView()) {
         return this.viewedEntry.key().dimension();
      }

      return this.minecraft.level != null ? this.minecraft.level.dimension().identifier() : net.minecraft.world.level.Level.OVERWORLD.identifier();
   }

   /**
    * Показать карту другого измерения (null или своё — вернуться к своему). Другое измерение — только 2D по кэшу Bobby; между
    * обычным миром и Незером центр карты пересчитывается (1 блок Незера = 8 блоков обычного мира). Нет кэша — пустая
    * карта и надпись «Карта отсутствует».
    */
   @Override
   public void viewDimension(dev.aell.voxymapaddon.client.map.MapWorlds.Entry entry) {
      net.minecraft.resources.Identifier from = this.viewedDimension();
      if (entry == null || entry.current()) {
         this.viewedEntry = null;
         dev.aell.voxymapaddon.client.map.MapViewState.viewedKey = null;
         dev.aell.voxymapaddon.client.map.Map2dEngine.closeViewed();
      } else {
         this.viewedEntry = entry;
         dev.aell.voxymapaddon.client.map.MapViewState.viewedKey = entry.key();
      }

      this.syncForeign3D();

      net.minecraft.resources.Identifier to = this.viewedDimension();
      net.minecraft.resources.Identifier nether = net.minecraft.world.level.Level.NETHER.identifier();
      net.minecraft.resources.Identifier overworld = net.minecraft.world.level.Level.OVERWORLD.identifier();
      double k = from.equals(overworld) && to.equals(nether) ? 0.125 : from.equals(nether) && to.equals(overworld) ? 8.0 : 1.0;
      if (k != 1.0) {
         this.viewCenterX *= k;
         this.viewCenterZ *= k;
      }

      boolean missing = entry != null && !entry.hasData();
      this.missingMapAt = missing ? System.nanoTime() : 0L;
      this.contextMenu.close();
      this.selection = null;
      this.selectedWaypointId = null;
   }

   /** Вернуть выбранное в прошлый раз измерение: список карт сканируется не сразу, поэтому пробуем каждый кадр, пока он пуст. */
   private void restoreViewedDimension() {
      dev.aell.voxymapaddon.client.bobby.WorldKey key = dev.aell.voxymapaddon.client.map.MapViewState.viewedKey;
      if (key == null || this.viewedEntry != null || this.viewRestored) {
         return;
      }

      java.util.List<dev.aell.voxymapaddon.client.map.MapWorlds.Entry> entries = dev.aell.voxymapaddon.client.map.MapWorlds.list();
      if (entries.isEmpty()) {
         return;
      }

      this.viewRestored = true;
      for (dev.aell.voxymapaddon.client.map.MapWorlds.Entry e : entries) {
         if (e.key().equals(key)) {
            if (!e.current()) {
               this.viewDimension(e);
            } else {
               // игрок сам перешёл в это измерение — запоминать больше нечего
               dev.aell.voxymapaddon.client.map.MapViewState.viewedKey = null;
            }

            return;
         }
      }

      dev.aell.voxymapaddon.client.map.MapViewState.viewedKey = null;
   }

   /**
    * 3D другого измерения: Voxy переключается на хранилище показанного мира (и обратно, когда показано своё). Сверяется
    * каждый кадр — так работают и кнопка 3D, и смена измерения в 3D, и выбор, восстановленный при открытии карты.
    */
   private void syncForeign3D() {
      boolean foreign3D = !this.mode2D && this.foreignView();
      dev.aell.voxymapaddon.client.map.MapViewState.foreign3D = foreign3D;
      if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return;
      }

      if (foreign3D) {
         if (!this.viewedEntry.key().equals(dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.shown())) {
            dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.show(this.viewedEntry.key(), this.viewCenterX, this.viewCenterZ);
         }

         // Voxy не переключился — небо, туман и скрытие сущностей не меняем: на экране всё ещё мир игрока
         dev.aell.voxymapaddon.client.map.MapViewState.foreign3D = this.viewedEntry.key().equals(dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.shown());
      } else if (!this.foreignView() && dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.shown() != null) {
         dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.restore();
      }
   }

   /** Подсветка высоты пещер: 1 — только что изменили, держится секунду и за 9 секунд гаснет до 0. */
   public float caveHint() {
      if (this.caveHintAt == 0L || !this.cave() || !this.mode2D) {
         return 0.0F;
      }

      float t = (System.nanoTime() - this.caveHintAt) / 1.0E9F;
      return dev.aell.voxymapaddon.client.compat.Clamp.clamp(1.0F - Math.max(0.0F, t - 1.0F) / 9.0F, 0.0F, 1.0F);
   }

   /** Подсветка строки высоты в колонке справа — та же, что у высоты пещер. */
   @Override
   public float sliceAccent() {
      return this.caveHint();
   }

   /** «Слои» в 2D при включённых пещерах неактивны: высота в этот момент — высота пещер, срез слоёв — для 3D. */
   @Override
   public boolean layersEnabled() {
      return !(this.mode2D && this.cave());
   }

   /** Надпись «Карта отсутствует» по центру: держится секунду и за 9 секунд гаснет. */
   private void drawMissingMap(GuiGraphicsExtractor g) {
      if (this.missingMapAt == 0L) {
         return;
      }

      long age = System.nanoTime() - this.missingMapAt;
      if (age >= HINT_NANOS || !this.foreignView()) {
         this.missingMapAt = 0L;
         return;
      }

      float t = age / 1.0E9F;
      float alpha = dev.aell.voxymapaddon.client.compat.Clamp.clamp(1.0F - Math.max(0.0F, t - 1.0F) / 9.0F, 0.0F, 1.0F);
      String text = Component.translatable("screen.voxymapaddon.dimension.missing").getString();
      int w = this.minecraft.font.width(text);
      int x = (this.width - w) / 2;
      int y = this.height / 2 - 4;
      if (ui().vanilla()) {
         ui().popup(g, x - 12, y - 8, w + 24, 24, alpha);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, x - 12, y - 8, w + 24, 24, dev.aell.voxymapaddon.client.ui.Ui.R_CARD,
            dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.PANEL, alpha));
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x - 12, y - 8, w + 24, 24, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, 1.0F,
            dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.EDGE, alpha));
      }

      g.text(this.minecraft.font, text, x, y, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT), alpha));
   }

   // ------------------------------------------------------------------ окружение панели настроек

   @Override
   public String worldId() {
      return this.liveVoxyWorldId();
   }

   @Override
   public boolean inMap() {
      return true;
   }

   @Override
   public void openWorlds() {
      this.settingsOpen = false;
      this.openWebMap();
   }

   @Override
   public void editSyncAddress() {
      String worldId = this.liveVoxyWorldId();
      if (worldId != null) {
         this.beginEditSyncAddress(worldId);
      }
   }

   @Override
   public void editTeleportCommand() {
      this.textInputKind = MapScreen.TextInputKind.TELEPORT_COMMAND;
      this.nameInputBuffer.setLength(0);
      this.nameInputBuffer.append(VoxyMapSettings.serverTeleportCommand());
   }

   @Override
   public void editMapGridColor() {
      this.textInputKind = MapScreen.TextInputKind.MAP_GRID_COLOR;
      this.nameInputBuffer.setLength(0);
      this.nameInputBuffer.append(VoxyMapSettings.colorHex(VoxyMapSettings.mapGridColor()));
   }

   @Override
   public void editSyncPassword() {
      String worldId = this.liveVoxyWorldId();
      if (worldId != null) {
         this.beginEditSyncPassword(worldId);
      }
   }

   @Override
   public void shareMap() {
      if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return;
      }

      String worldId = this.liveVoxyWorldId();
      String address = worldId != null ? WaypointSyncSettings.address(worldId) : null;
      if (address != null) {
         if (MapShareClient.isSharing()) {
            MapShareClient.stopSharing();
            this.mapShareBounds = null;
         } else {
            this.beginMapShareSelection(address);
         }
      }
   }

   @Override
   public void receiveMap() {
      if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return;
      }

      String worldId = this.liveVoxyWorldId();
      if (MapShareClient.receiveStatus() == MapShareClient.ReceiveStatus.AWAITING_CONFIRMATION) {
         MapShareClient.confirmReceive(this.minecraft);
      } else if (MapShareClient.receiveStatus() != MapShareClient.ReceiveStatus.RECEIVING
         && MapShareClient.receiveStatus() != MapShareClient.ReceiveStatus.CONNECTING) {
         String address = worldId != null ? WaypointSyncSettings.address(worldId) : null;
         if (address != null) {
            this.textInputKind = MapScreen.TextInputKind.RECEIVE_CODE;
            this.nameInputBuffer.setLength(0);
         }
      } else {
         MapShareClient.stopReceiving();
      }
   }

   @Override
   public void openMinimapLayout() {
      this.minecraft.setScreenAndShow(new MinimapLayoutScreen(null));
   }


   private void startXaeroTransition() {
      if (!this.xaeroTransitionActive) {
         this.dragging = false;
         this.rightDragging = false;
         this.middleDragging = false;
         this.blendDriven = false;
         this.xaeroTransitionActive = true;
         this.xaeroOpenScheduled = false;
         this.xaeroTransitionStartedAt = System.nanoTime();
      }
   }

   private void openXaeroWorldMap() {
      VoxyMapGuiRenderer.close(this.minecraft);
      VoxyMapCameraController.deactivate();
      VoxyBridge.restoreEnvironmentalFogAfterMap();
      MapRenderSettingsGuard.restoreAfterMap(this.minecraft);
      if (!XaeroWorldMapBridge.openWorldMap(this.minecraft)) {
         VoxyBridge.suppressEnvironmentalFogForMap();
         MapRenderSettingsGuard.applyForMap(this.minecraft);
         this.syncWorldCamera();
         VoxyMapGuiRenderer.open(this.minecraft);
         this.xaeroTransitionActive = false;
         this.xaeroOpenScheduled = false;
         this.xaeroTransitionStartedAt = 0L;
         if (this.minecraft.player != null) {
            this.minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.xaero_open_failed"));
         }
      }
   }

   private void drawOpeningAnimation(GuiGraphicsExtractor g) {
      if (dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla()) {
         return; // ваниль: без заставки-перехода
      }
      double progress = this.openingProgress();
      if (!(progress >= 0.995)) {
         int alpha = (int)(160.0 * (1.0 - progress));
         int dim = alpha << 24 | 0x0B0C0E;
         g.fill(0, 0, this.width, this.height, dim);
         int bandHeight = (int)(this.height * 0.22 * (1.0 - progress));
         if (bandHeight > 0) {
            g.fill(0, 0, this.width, bandHeight, dev.aell.voxymapaddon.client.ui.Ui.PANEL_DEEP);
            g.fill(0, this.height - bandHeight, this.width, this.height, dev.aell.voxymapaddon.client.ui.Ui.PANEL_DEEP);
            g.fill(0, bandHeight, this.width, bandHeight + 1, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.ACCENT, 0.72F));
            g.fill(0, this.height - bandHeight - 1, this.width, this.height - bandHeight, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.ACCENT, 0.72F));
         }

         int scanY = (int)(this.height * progress);
         g.fill(0, scanY - 1, this.width, scanY + 1, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.ACCENT, 0.45F));
         String title = "VoxyMap · Aell_";
         int titleAlpha = (int)(255.0 * (1.0 - Math.abs(progress - 0.35) / 0.35));
         if (titleAlpha > 0) {
            int color = dev.aell.voxymapaddon.client.compat.Clamp.clamp(titleAlpha, 0, 255) << 24 | (dev.aell.voxymapaddon.client.ui.Ui.TEXT & 0x00FFFFFF);
            g.centeredText(this.minecraft.font, title, this.width / 2, this.height / 2 - 5, color);
         }
      }
   }

   private void drawFootsteps(GuiGraphicsExtractor g) {
      if (!this.markersVisible() || !VoxyMapSettings.footstepsEnabled()) {
         return;
      }

      List<double[]> steps = dev.aell.voxymapaddon.client.map.MobMarkerCache.footsteps();
      int n = steps.size();
      if (n == 0) {
         return;
      }

      long now = System.currentTimeMillis();
      float scale = VoxyMapSettings.mapMarkerScale().factor();
      int halfSize = Math.max(2, Math.round(2.0F * scale));
      long maxLifetime = VoxyMapSettings.footstepFadeSpeed().lifetimeMs();
      boolean fadeByTime = VoxyMapSettings.footstepFadeSpeed() != VoxyMapSettings.FootstepFadeSpeed.OFF;

      for (int i = 0; i < n; i++) {
         double[] s = steps.get(i);
         if (this.layerMode && s[1] > this.sliceY + 1.5) {
            continue;
         }

         float timeFade = 1.0F;
         if (fadeByTime && s.length >= 4) {
            long ageMs = Math.max(0L, now - (long)s[3]);
            float u = dev.aell.voxymapaddon.client.compat.Clamp.clamp(1.0F - (float)ageMs / (float)maxLifetime, 0.0F, 1.0F);
            timeFade = u * u * (3.0F - 2.0F * u);
         }

         if (timeFade <= 0.01F) {
            continue;
         }

         // Затухание от последней точки (рядом с игроком, полная видимость) до первой (старейшая точка пути)
         float pathProgress = (float)(i + 1) / (float)n;
         float pathFade = (float)Math.pow(pathProgress, 1.25);
         float alpha = pathFade * timeFade;

         if (alpha < 0.025F) {
            continue;
         }

         MapScreen.ScreenPoint pt = this.projectToScreen(s[0], s[1] + 0.08, s[2]);
         if (pt != null && pt.x >= 4 && pt.x < this.width - 4 && pt.y >= 4 && pt.y < this.height - 4) {
            int x0 = pt.x - halfSize;
            int y0 = pt.y - halfSize;
            int x1 = pt.x + halfSize;
            int y1 = pt.y + halfSize;

            int border = dev.aell.voxymapaddon.client.ui.Ui.withAlpha(0xFF000000, alpha * 0.95F);
            int fill = dev.aell.voxymapaddon.client.ui.Ui.withAlpha(0xFF388BFD, alpha);

            // Квадратные точки с чёрной окантовкой в точности по фото (без лишних линий)
            g.fill(x0 - 1, y0 - 1, x1 + 2, y1 + 2, border);
            g.fill(x0, y0, x1 + 1, y1 + 1, fill);
         }
      }
   }

   private String hoveredBiomeName(VoxyMapPicker.Hit cursorHit) {
      if (this.minecraft == null || this.minecraft.level == null) {
         return null;
      }

      int bx;
      int by;
      int bz;
      if (cursorHit != null) {
         bx = cursorHit.blockX();
         by = cursorHit.blockY();
         bz = cursorHit.blockZ();
      } else {
         bx = Mth.floor(this.viewCenterX);
         by = Mth.floor(this.viewCenterY);
         bz = Mth.floor(this.viewCenterZ);
      }

      if (!this.minecraft.level.hasChunk(bx >> 4, bz >> 4)) {
         return null;
      }

      return this.minecraft.level
         .getBiome(new net.minecraft.core.BlockPos(bx, by, bz))
         .unwrapKey()
         .map(key -> Component.translatable(key.identifier().toLanguageKey("biome")).getString())
         .orElse(null);
   }

   private void drawWorldViewerOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      // карта другого измерения: игроков, мобов, следов, флагов и схем там не видно — только метки того измерения
      boolean live = !this.foreignView();
      this.drawMapGrids(g);
      if (live) {
         this.drawFootsteps(g);
      }

      this.drawShapePreview(g);
      if (live) {
         this.drawRoute(g);
         this.drawFlagMarkers(g);
         this.drawSchematicPlacements(g, mouseX, mouseY);
      }

      this.drawMapObjects(g);
      this.drawWaypoints(g, mouseX, mouseY);
      if (live) {
         this.drawMobMarkers(g, mouseX, mouseY);
         this.drawPlayerMarkers(g, mouseX, mouseY);
      } else {
         this.hoveredPlayerClusterKey = null;
      }

      this.drawMapShareSelection(g);
      // панели интерфейса — новым слоем: текст подписей меток иначе ложится поверх заливки панелей (в 26.x текст слоя
      // рисуется после всех его заливок)
      g.nextStratum();
      this.drawMissingMap(g);
      int slide = (int)((1.0 - this.openingProgress()) * 28.0);
      float uiScale = VoxyMapSettings.mapUiScale().factor();
      this.updateHoverCursorHit(mouseX, mouseY);
      VoxyMapPicker.Hit cursorHit = this.hoverCursorHit;

      int leftTop = 12 - slide;
      int rightTop = 12 - slide;
      int topX = 12;
      int topY = 12 - slide;
      int topW = 0;
      int topH = 0;

      VoxyMapSettings.MapHudPosition infoPos = VoxyMapSettings.mapInfoPosition();
      if (infoPos != VoxyMapSettings.MapHudPosition.OFF) {
         String title = this.is2D() ? "VoxyMap 2D" : "VoxyMap 3D";
         List<String> infoTexts = new ArrayList<>();
         List<Integer> infoColors = new ArrayList<>();
         if (VoxyMapSettings.mapCoordinatesShown()) {
            if (this.minecraft.player != null) {
               int px = Mth.floor(this.minecraft.player.getX());
               int py = Mth.floor(this.minecraft.player.getY());
               int pz = Mth.floor(this.minecraft.player.getZ());
               infoTexts.add(Component.translatable("overlay.voxymapaddon.player").getString() + "  " + px + " / " + py + " / " + pz);
               infoColors.add(tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
            }

            String cameraText = Component.translatable("overlay.voxymapaddon.camera").getString()
               + "  "
               + Mth.floor(this.viewCenterX)
               + " / "
               + Mth.floor(this.viewCenterY)
               + " / "
               + Mth.floor(this.viewCenterZ)
               + "   "
               + Component.translatable("overlay.voxymapaddon.zoom").getString()
               + " "
               + String.format("%.2f", this.blocksPerPixel);
            if (NetherRoofController.isActive()) {
               cameraText = cameraText + "   " + Component.translatable("overlay.voxymapaddon.slice").getString();
            }

            infoTexts.add(cameraText);
            infoColors.add(tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.MUTED));
            String cursorText = Component.translatable("overlay.voxymapaddon.cursor").getString()
               + "  "
               + (cursorHit != null ? cursorHit.blockX() + " / " + cursorHit.blockY() + " / " + cursorHit.blockZ() : "—");
            infoTexts.add(cursorText);
            infoColors.add(tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.FAINT));
         }

         if (VoxyMapSettings.hoveredBiomeShown() && live) {
            String biomeName = this.hoveredBiomeName(cursorHit);
            if (biomeName != null && !biomeName.isEmpty()) {
               infoTexts.add(Component.translatable("overlay.voxymapaddon.biome").getString() + "  " + biomeName);
               infoColors.add(tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.MUTED));
            }
         }

         int maxLineW = this.minecraft.font.width(title);
         for (String line : infoTexts) {
            maxLineW = Math.max(maxLineW, this.minecraft.font.width(line));
         }

         int rawW = Math.max(1, Math.min(this.width - 24, maxLineW + 20));
         int rawH = 17 + infoTexts.size() * 13;
         topW = Math.round(rawW * uiScale);
         topH = Math.round(rawH * uiScale);
         topX = switch (infoPos) {
            case TOP_CENTER, BOTTOM_CENTER -> (this.width - topW) / 2;
            default -> 12;
         };
         topY = switch (infoPos) {
            case BOTTOM_LEFT, BOTTOM_CENTER -> this.height - topH - 12 + slide;
            default -> 12 - slide;
         };

         g.pose().pushMatrix();
         g.pose().translate(topX, topY);
         g.pose().scale(uiScale, uiScale);
         this.drawGlassPanel(g, 0, 0, rawW, rawH, -1442641644, -12868353);
         g.text(this.minecraft.font, Component.literal(title), 10, 5, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.ACCENT));
         for (int i = 0; i < infoTexts.size(); i++) {
            g.text(this.minecraft.font, infoTexts.get(i), 10, 18 + i * 13, infoColors.get(i));
         }

         g.pose().popMatrix();
         if (infoPos == VoxyMapSettings.MapHudPosition.TOP_LEFT) {
            leftTop = topY + topH + 6;
         }
      }

      this.drawXaeroButton(g, mouseX, mouseY, slide, topX, topY, topW, topH);
      if (this.xaeroButtonW > 0) {
         rightTop = this.xaeroButtonY + this.xaeroButtonH + 4;
      }

      // Кнопка «Метки» (Waypoint Manager) на открытой карте слева
      if (!this.settingsOpen && !this.uiHidden) {
         int wW = Math.max(76, Math.round(86 * uiScale));
         int wH = 22;
         this.waypointsButtonX = 12;
         this.waypointsButtonY = leftTop;
         this.waypointsButtonW = wW;
         this.waypointsButtonH = wH;
         leftTop += wH + 6;
         this.waypointPanel.setAnchor(this.waypointsButtonX, this.waypointsButtonY + wH, wW);

         boolean over = this.isInsideWaypointsButton(mouseX, mouseY);
         boolean active = this.waypointPanel.isOpen();
         this.flatButton(
            g,
            this.waypointsButtonX,
            this.waypointsButtonY,
            this.waypointsButtonW,
            this.waypointsButtonH,
            "⚑ " + Component.translatable("screen.voxymapaddon.objects.title").getString(),
            over,
            active
         );
      } else {
         this.waypointsButtonX = this.waypointsButtonY = -1;
      }

      // измерение и пещеры — под «Метками»
      if (!this.settingsOpen && !this.uiHidden) {
         this.restoreViewedDimension();
         leftTop = this.dimensionBar.render(g, mouseX, mouseY, 12, leftTop, 1.0F) + 6;
      } else {
         this.dimensionBar.close();
      }

      VoxyMapSettings.MapSidePosition toolsPos = VoxyMapSettings.mapToolsPosition();
      boolean toolsLeft = toolsPos == VoxyMapSettings.MapSidePosition.LEFT && !this.settingsOpen;
      // колонка справа одной ширины: в половинки переключателей помещаются «Поверхность» / «Пещеры»
      int colW = Math.min(this.width - 24, 150);
      int colX = toolsLeft ? 12 : this.width - colW - 12;
      int rowY = toolsLeft ? leftTop : rightTop;
      dev.aell.voxymapaddon.client.ui.MapToolbar.Button activeButton = this.helpOpen
         ? dev.aell.voxymapaddon.client.ui.MapToolbar.Button.HELP
         : this.settingsOpen ? dev.aell.voxymapaddon.client.ui.MapToolbar.Button.SETTINGS : null;
      this.toolbar.render(g, mouseX, mouseY, colX, rowY, ServerMapIntegration.get().worldsAvailable(), XaeroWorldMapBridge.isAvailable(), activeButton, 1.0F);
      this.syncToolbarRects();
      if (toolsLeft) {
         leftTop = rowY + dev.aell.voxymapaddon.client.ui.MapToolbar.SIZE + 6;
      } else {
         rightTop = rowY + dev.aell.voxymapaddon.client.ui.MapToolbar.SIZE + 6;
      }

      if (!this.settingsOpen && toolsPos != VoxyMapSettings.MapSidePosition.OFF) {
         int barBottom = this.modeBar.render(g, mouseX, mouseY, colX, toolsLeft ? leftTop : rightTop, colW, 1.0F);
         if (toolsLeft) {
            leftTop = barBottom + 6;
         } else {
            rightTop = barBottom + 6;
         }
      }

      VoxyMapSettings.MapCompassPosition compassPos = VoxyMapSettings.mapCompassPosition();
      if (!this.settingsOpen && compassPos != VoxyMapSettings.MapCompassPosition.OFF) {
         int cW = Math.max(22, Math.round(COMPASS_W * uiScale));
         int cH = Math.max(26, Math.round(COMPASS_H * uiScale));
         int cx;
         int cy;
         switch (compassPos) {
            case TOP_LEFT -> {
               cx = 12;
               cy = leftTop;
               leftTop += cH + 6;
            }
            case TOP_RIGHT -> {
               cx = this.width - cW - 12;
               cy = rightTop;
               rightTop += cH + 6;
            }
            case BOTTOM_RIGHT -> {
               cx = this.width - cW - 12;
               cy = this.height - cH - 12 + slide;
            }
            default -> {
               if (toolsLeft) {
                  cx = 12;
                  cy = leftTop;
                  leftTop += cH + 6;
               } else {
                  cx = this.width - cW - 12;
                  cy = rightTop;
                  rightTop += cH + 6;
               }
            }
         }

         this.drawCompass(g, mouseX, mouseY, cx, cy, uiScale);
      } else {
         this.compassX = this.compassY = -1;
      }

      if (!this.settingsOpen) {
         int rulerRight = this.width - 12;
         if (compassPos == VoxyMapSettings.MapCompassPosition.BOTTOM_RIGHT && this.compassX > 0) {
            rulerRight = this.compassX - 8;
         } else if (VoxyMapSettings.zoomButtonsShown()) {
            rulerRight = this.width - Math.max(18, Math.round(22 * uiScale)) - 12 - 8;
         }

         boolean flatScale = this.mode2D || this.topDownBlend >= 1.0 && VoxyMapSettings.ortho2D();
         // Voxy views: the real scale at the screen centre (the zoom value itself is not blocks per point in 3D, so the
         // ruler read ~20% off there and 2D looked like a zoom-in)
         dev.aell.voxymapaddon.client.ui.ScaleRuler.draw(g, rulerRight, this.height - 12 + slide, this.mode2D ? this.blocksPerPixel : this.topDownScale(), !flatScale, 1.0F);
      }

      boolean tabDown = dev.aell.voxymapaddon.client.map.MinimapHeads.isTabDown(this.minecraft);
      VoxyMapSettings.MapPlayerListMode listMode = VoxyMapSettings.mapPlayerListPosition();
      boolean routeRight = listMode.rightSide() && listMode.shown(tabDown);
      int routeTop = routeRight ? rightTop : leftTop;
      if (listMode.shown(tabDown) && live) {
         if (listMode.rightSide()) {
            routeTop = this.drawPlayerList(g, mouseX, mouseY, this.width - 12, rightTop, true) + 6;
         } else {
            routeTop = this.drawPlayerList(g, mouseX, mouseY, 12, leftTop, false) + 6;
         }
      } else {
         this.playerListRows.clear();
      }

      if (live && !this.uiHidden) {
         this.drawRouteModes(g, mouseX, mouseY, routeRight ? this.width - 12 : 12, routeTop, routeRight);
      } else {
         this.routeButtonY = Integer.MIN_VALUE;
         this.routeTipIndex = -1;
      }

      if (!this.settingsOpen && VoxyMapSettings.zoomButtonsShown()) {
         int btn = Math.max(18, Math.round(22 * uiScale));
         int zy = this.height - (btn * 2 + 4) - 12 + slide;
         if (compassPos == VoxyMapSettings.MapCompassPosition.BOTTOM_RIGHT && this.compassY > 0) {
            zy = this.compassY - (btn * 2 + 4) - 6;
         }

         this.drawZoomButtons(g, mouseX, mouseY, this.width - btn - 12, zy, uiScale);
      } else {
         this.zoomInX = this.zoomOutX = -1;
      }

      if (this.settingsOpen) {
         this.drawSettingsPanel(g);
      }

      if (this.shapes.isOpen()) {
         int sy = Math.max(96, leftTop);
         this.shapes.render(g, mouseX, mouseY, 12, sy, Math.min(318, this.width - 24), Math.max(120, this.height - sy - 46), 1.0F);
      }

      if (!this.settingsOpen && !this.uiHidden && (this.dimensionBar.isVisible() || this.waypointPanel.isVisible())) {
         g.nextStratum();
         this.waypointPanel.render(g, mouseX, mouseY, 0.0F, this.width, this.height);
         this.dimensionBar.renderList(g, mouseX, mouseY, 1.0F);
      }

      if (!this.helpOpen && !this.settingsOpen && this.contextMenu.isOpen() == false) {
         g.nextStratum();
         this.toolbar.renderTooltip(g, this.width, this.height);
         this.drawRouteModeTip(g);
      }
   }

   private void drawMapGrids(GuiGraphicsExtractor g) {
      this.drawMapZones(g);
      boolean grid = VoxyMapSettings.chunkGridEnabled() && this.blocksPerPixel <= 2.0;
      boolean maps = VoxyMapSettings.mapGridEnabled() && VoxyMapSettings.mapGridScale().blocks() / this.blocksPerPixel >= MAP_GRID_MIN_SIDE_PX;
      Long seed = VoxyMapSettings.overlayShown(MapOverlay.SLIME_CHUNKS) && this.blocksPerPixel <= 8.0 ? MinimapOverlays.slimeSeed(this.minecraft.level) : null;
      if (grid || maps || seed != null) {
         double[] bounds = this.visibleGroundBounds();
         int minChunkX = Math.floorDiv(Mth.floor(bounds[0]), 16);
         int minChunkZ = Math.floorDiv(Mth.floor(bounds[1]), 16);
         int maxChunkX = Math.floorDiv(Mth.floor(bounds[2]), 16);
         int maxChunkZ = Math.floorDiv(Mth.floor(bounds[3]), 16);
         int spanX = maxChunkX - minChunkX + 1;
         int spanZ = maxChunkZ - minChunkZ + 1;
         double y = this.viewCenterY;
         if (grid && this.mode2D) {
            this.drawGrid2D(g, 16, 0, CHUNK_GRID_COLOR, false, false);
         } else if (grid && spanX <= 160 && spanZ <= 160) {
            for (int cx = minChunkX; cx <= maxChunkX + 1; cx++) {
               this.draw3DLine(g, cx * 16.0, y, minChunkZ * 16.0, cx * 16.0, y, (maxChunkZ + 1) * 16.0, 1157627903);
            }

            for (int cz = minChunkZ; cz <= maxChunkZ + 1; cz++) {
               this.draw3DLine(g, minChunkX * 16.0, y, cz * 16.0, (maxChunkX + 1) * 16.0, y, cz * 16.0, 1157627903);
            }
         }

         if (maps && this.mode2D) {
            this.drawGrid2D(g, VoxyMapSettings.mapGridScale().blocks(), -64, VoxyMapSettings.mapGridColor(), true, true);
         } else if (maps) {
            this.drawMapItemGrid(g, bounds, y);
         }


         if (seed != null && (long)spanX * spanZ <= 6400L) {
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
               for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                  if (MinimapOverlays.isSlimeChunk(seed, cx, cz)) {
                     this.drawChunkOutline(g, cx, cz, y, 0.0, -581566635);
                     this.drawChunkOutline(g, cx, cz, y, 1.0, -2007629995);
                  }
               }
            }
         }
      }
   }

   /**
    * Сетка на 2D-карте в физических пикселях экрана и с тем же началом координат, что у плиток (Map2dTiles.draw):
    * линия стоит ровно на стыке блоков. Толщина в пикселях экрана, а не интерфейса: при отдалении 1 пиксель, иначе
    * линия шире блока и закрывает крайние ряды соседних клеток; толще (2–3) — только если блок крупный и scaled.
    * Линии по k·side + offset; пунктир привязан к углам клеток (период ровно делит сторону).
    */
   private void drawGrid2D(GuiGraphicsExtractor g, int side, int offset, int color, boolean dashed, boolean scaled) {
      double gs = Math.max(1, this.minecraft.getWindow().getGuiScale());
      double k = gs / this.blocksPerPixel;
      double sidePx = side * k;
      if (sidePx < 6.0) {
         return;
      }

      double ox = Math.round((this.width / 2.0 - this.viewCenterX / this.blocksPerPixel) * gs);
      double oz = Math.round((this.height / 2.0 - this.viewCenterZ / this.blocksPerPixel) * gs);
      int w = (int)Math.ceil(this.width * gs);
      int h = (int)Math.ceil(this.height * gs);
      long i0 = Math.floorDiv((long)Math.floor(-ox / k) - offset, side);
      long i1 = Math.floorDiv((long)Math.ceil((w - ox) / k) - offset, side) + 1;
      long j0 = Math.floorDiv((long)Math.floor(-oz / k) - offset, side);
      long j1 = Math.floorDiv((long)Math.ceil((h - oz) / k) - offset, side) + 1;
      if (i1 - i0 > 512 || j1 - j0 > 512) {
         return;
      }

      int t = !scaled || k < 4.0 ? 1 : k < 12.0 ? 2 : 3;
      double period = sidePx / Math.max(1L, Math.round(sidePx / (MAP_GRID_DASH_PX * gs)));
      // фаза пунктира от угла клетки: период делит сторону, так что у всех углов штрих начинается одинаково
      double cornerX = ox + ((double)i0 * side + offset) * k;
      double cornerZ = oz + ((double)j0 * side + offset) * k;
      float u0 = (float)frac(-cornerX / period);
      float v0 = (float)frac(-cornerZ / period);
      g.pose().pushMatrix();
      g.pose().scale((float)(1.0 / gs), (float)(1.0 / gs));
      for (long i = i0; i <= i1; i++) {
         int x = (int)Math.round(ox + ((double)i * side + offset) * k) - t / 2;
         if (dashed) {
            dev.aell.voxymapaddon.client.ui.DashTexture.blitVertical(g, x, 0, x + t, h, v0, v0 + (float)(h / period), color);
         } else {
            g.fill(x, 0, x + t, h, color);
         }
      }

      for (long j = j0; j <= j1; j++) {
         int z = (int)Math.round(oz + ((double)j * side + offset) * k) - t / 2;
         if (dashed) {
            dev.aell.voxymapaddon.client.ui.DashTexture.blit(g, 0, z, w, z + t, u0, u0 + (float)(w / period), color);
         } else {
            g.fill(0, z, w, z + t, color);
         }
      }

      g.pose().popMatrix();
   }

   /**
    * Золотая подсветка карт в режиме карт: выделение по клеткам и клетка под открытым меню. Заливка и рамка с едва
    * заметным пастельным мерцанием; рамка внутри зоны (в пикселях экрана, тем же началом координат, что у плиток),
    * чтобы не заходить на соседние карты. Рисуется до сетки — пунктир края остаётся поверх.
    */
   private void drawMapZones(GuiGraphicsExtractor g) {
      if (!this.mode2D) {
         return;
      }

      if (this.selection != null && this.selectionMaps) {
         this.drawMapZone(g, this.selectionBlocks());
      }

      if (this.contextZone != null) {
         if (this.contextMenu.isOpen()) {
            this.drawMapZone(g, this.contextZone);
         } else {
            this.contextZone = null;
         }
      }
   }

   private void drawMapZone(GuiGraphicsExtractor g, int[] zone) {
      double gs = Math.max(1, this.minecraft.getWindow().getGuiScale());
      double k = gs / this.blocksPerPixel;
      double ox = Math.round((this.width / 2.0 - this.viewCenterX / this.blocksPerPixel) * gs);
      double oz = Math.round((this.height / 2.0 - this.viewCenterZ / this.blocksPerPixel) * gs);
      int w = (int)Math.ceil(this.width * gs);
      int h = (int)Math.ceil(this.height * gs);
      int x0 = (int)Math.max(-1, Math.min(w + 1, Math.round(ox + zone[0] * k)));
      int z0 = (int)Math.max(-1, Math.min(h + 1, Math.round(oz + zone[1] * k)));
      int x1 = (int)Math.max(-1, Math.min(w + 1, Math.round(ox + zone[2] * k)));
      int z1 = (int)Math.max(-1, Math.min(h + 1, Math.round(oz + zone[3] * k)));
      if (x1 <= x0 || z1 <= z0) {
         return;
      }

      float pulse = dev.aell.voxymapaddon.client.map.MapMarks.pulse();
      int fill = dev.aell.voxymapaddon.client.map.MapMarks.tint(0.26F + 0.06F * pulse);
      int edge = dev.aell.voxymapaddon.client.map.MapMarks.tint(0.95F);
      int t = Math.max(2, (int)Math.round(gs * 2.0 / 3.0));
      g.pose().pushMatrix();
      g.pose().scale((float)(1.0 / gs), (float)(1.0 / gs));
      g.fill(x0, z0, x1, z1, fill);
      g.fill(x0, z0, x1, Math.min(z1, z0 + t), edge);
      g.fill(x0, Math.max(z0, z1 - t), x1, z1, edge);
      g.fill(x0, z0 + t, Math.min(x1, x0 + t), z1 - t, edge);
      g.fill(Math.max(x0, x1 - t), z0 + t, x1, z1 - t, edge);
      g.pose().popMatrix();
   }

   private static double frac(double v) {
      return v - Math.floor(v);
   }

   /**
    * Сетка ванильных карт: при создании карта ложится в клетку стороной 128·2^масштаб блоков с краями на k·сторона − 64
    * (для 1:1 — …, -64, 64, 192, 320 …), по ней строят мап-арты. Пунктир цветом из настроек поверх сетки чанков;
    * штрихи привязаны к углам карт и не ползут при сдвиге.
    */
   private void drawMapItemGrid(GuiGraphicsExtractor g, double[] bounds, double y) {
      int side = VoxyMapSettings.mapGridScale().blocks();
      int minX = Math.floorDiv(Mth.floor(bounds[0]) + 64, side);
      int minZ = Math.floorDiv(Mth.floor(bounds[1]) + 64, side);
      int maxX = Math.floorDiv(Mth.floor(bounds[2]) + 64, side);
      int maxZ = Math.floorDiv(Mth.floor(bounds[3]) + 64, side);
      if (maxX - minX > 256 || maxZ - minZ > 256) {
         return;
      }

      int color = VoxyMapSettings.mapGridColor();
      int thickness = this.blocksPerPixel <= 0.5 ? 2 : 1;
      double sidePx = side / this.blocksPerPixel;
      double period = sidePx / Math.max(1L, Math.round(sidePx / MAP_GRID_DASH_PX));
      double x0 = (double)minX * side - 64.0;
      double z0 = (double)minZ * side - 64.0;
      double x1 = (maxX + 1.0) * side - 64.0;
      double z1 = (maxZ + 1.0) * side - 64.0;
      for (int i = minX; i <= maxX + 1; i++) {
         double x = (double)i * side - 64.0;
         this.drawDashedGroundLine(g, x, y, z0, x, z1, color, thickness, period);
      }

      for (int i = minZ; i <= maxZ + 1; i++) {
         double z = (double)i * side - 64.0;
         this.drawDashedGroundLine(g, x0, y, z, x1, z, color, thickness, period);
      }
   }

   /**
    * Пунктир по земле от (x1, z1) до (x2, z2) одним прямоугольником с повторяющейся текстурой штриха. Фаза считается от
    * начала отрезка (угол карты), поэтому штрихи стоят на месте, а не бегут за краем экрана.
    */
   private void drawDashedGroundLine(GuiGraphicsExtractor g, double x1, double y, double z1, double x2, double z2, int color, int thickness, double period) {
      double cameraX = VoxyMapCameraController.cameraX();
      double cameraY = VoxyMapCameraController.cameraY();
      double cameraZ = VoxyMapCameraController.cameraZ();
      // в 2D камеры карты нет — проекция плоская, отсекать за камерой нечего
      double d1 = this.mode2D ? 1.0 : (x1 - cameraX) * this.camForwardX + (y - cameraY) * this.camForwardY + (z1 - cameraZ) * this.camForwardZ;
      double d2 = this.mode2D ? 1.0 : (x2 - cameraX) * this.camForwardX + (y - cameraY) * this.camForwardY + (z2 - cameraZ) * this.camForwardZ;
      double near = 0.15;
      if (d1 < near && d2 < near) {
         return;
      }

      double ax = x1;
      double az = z1;
      if (d1 < near) {
         double t = (near - d1) / (d2 - d1);
         x1 += t * (x2 - x1);
         z1 += t * (z2 - z1);
      } else if (d2 < near) {
         double t = (near - d1) / (d2 - d1);
         x2 = x1 + t * (x2 - x1);
         z2 = z1 + t * (z2 - z1);
      }

      MapScreen.ScreenPoint p1 = this.projectToScreen(x1, y, z1);
      MapScreen.ScreenPoint p2 = this.projectToScreen(x2, y, z2);
      if (p1 == null || p2 == null) {
         return;
      }

      double[] clipped = this.clipLineToViewport(p1.x, p1.y, p2.x, p2.y);
      if (clipped == null) {
         return;
      }

      double dx = clipped[2] - clipped[0];
      double dy = clipped[3] - clipped[1];
      double length = Math.hypot(dx, dy);
      if (length < 1.0) {
         return;
      }

      MapScreen.ScreenPoint anchor = this.projectToScreen(ax, y, az);
      double phase = anchor == null ? 0.0 : Math.hypot(clipped[0] - anchor.x, clipped[1] - anchor.y) / period;
      float u0 = (float)(phase - Math.floor(phase));
      g.pose().pushMatrix();
      g.pose().translate((float)clipped[0], (float)clipped[1]);
      g.pose().rotate((float)Math.atan2(dy, dx));
      int top = -(thickness / 2);
      dev.aell.voxymapaddon.client.ui.DashTexture.blit(g, 0, top, (int)Math.ceil(length), top + thickness, u0, u0 + (float)(length / period), color);
      g.pose().popMatrix();
   }

   private void drawChunkOutline(GuiGraphicsExtractor g, int chunkX, int chunkZ, double y, double inset, int color) {
      double x0 = chunkX * 16.0 + inset;
      double z0 = chunkZ * 16.0 + inset;
      double x1 = chunkX * 16.0 + 16.0 - inset;
      double z1 = chunkZ * 16.0 + 16.0 - inset;
      this.draw3DLine(g, x0, y, z0, x1, y, z0, color);
      this.draw3DLine(g, x1, y, z0, x1, y, z1, color);
      this.draw3DLine(g, x1, y, z1, x0, y, z1, color);
      this.draw3DLine(g, x0, y, z1, x0, y, z0, color);
   }

   private double[] visibleGroundBounds() {
      double reach = this.blocksPerPixel * Math.max(this.width, this.height);
      double minX = this.viewCenterX - 16.0;
      double minZ = this.viewCenterZ - 16.0;
      double maxX = this.viewCenterX + 16.0;
      double maxZ = this.viewCenterZ + 16.0;
      double[][] samples = new double[][]{
         {0.0, 0.0},
         {this.width, 0.0},
         {0.0, this.height},
         {this.width, this.height},
         {this.width / 2.0, 0.0},
         {this.width / 2.0, this.height},
         {0.0, this.height / 2.0},
         {this.width, this.height / 2.0}
      };
      int hits = 0;

      for (double[] sample : samples) {
         MapScreen.GroundPoint point = this.mapPointAt(sample[0], sample[1]);
         if (point != null) {
            hits++;
            minX = Math.min(minX, point.x());
            minZ = Math.min(minZ, point.z());
            maxX = Math.max(maxX, point.x());
            maxZ = Math.max(maxZ, point.z());
         }
      }

      if (hits < samples.length) {
         minX = Math.min(minX, this.viewCenterX - reach);
         minZ = Math.min(minZ, this.viewCenterZ - reach);
         maxX = Math.max(maxX, this.viewCenterX + reach);
         maxZ = Math.max(maxZ, this.viewCenterZ + reach);
      }

      double limit = reach * 2.0;
      return new double[]{
         Math.max(minX, this.viewCenterX - limit),
         Math.max(minZ, this.viewCenterZ - limit),
         Math.min(maxX, this.viewCenterX + limit),
         Math.min(maxZ, this.viewCenterZ + limit)
      };
   }

   /**
    * Все объекты карты для списка «Объекты»: метки мира, игроки (в том числе скрытые, чтобы их можно было вернуть),
    * территории сервера и схемы Litematica. Схемы — только в своём измерении. Порядок и фильтр — дело панели.
    */
   private List<WaypointPanel.Entry> collectObjects() {
      List<WaypointPanel.Entry> out = new ArrayList<>();
      if (this.minecraft == null || this.minecraft.level == null) {
         return out;
      }

      boolean foreign = this.foreignView();
      String worldId = this.currentVoxyWorldId();
      if (worldId != null) {
         int order = 0;
         for (WaypointManager.Waypoint wp : WaypointManager.forWorld(worldId)) {
            // угловые метки разметки карт — одной строкой группы ниже
            if (!dev.aell.voxymapaddon.client.map.MapMarks.isMark(wp.id())) {
               out.add(new WaypointPanel.Entry(WaypointPanel.Kind.WAYPOINT, waypointObjectId(wp), wp.name(), wp.x(), wp.z(), wp.color(), -1.0, order++, false, false, null, null, wp));
            }
         }

         for (dev.aell.voxymapaddon.client.objects.MapObject place : dev.aell.voxymapaddon.client.objects.MapObjectStore.forWorld(worldId)) {
            out.add(new WaypointPanel.Entry(place.auto ? WaypointPanel.Kind.GENERATED : WaypointPanel.Kind.PLACE, "place:" + place.id, place.name, place.x, place.z, place.objectSize().color, -1.0, 0,
               false, false, place.id, null, null));
         }

         for (var group : dev.aell.voxymapaddon.client.map.MapMarks.forWorld(worldId)) {
            out.add(new WaypointPanel.Entry(WaypointPanel.Kind.MAP_MARK, "mapmark:" + group.id, group.name, group.centerX(), group.centerZ(),
               dev.aell.voxymapaddon.client.map.MapMarks.COLOR, -1.0, 0, false, false, group.id, null, null));
         }
      }

      boolean showOthers = VoxyMapSettings.radarShows(dev.aell.voxymapaddon.client.map.RadarCategory.PLAYERS);
      Set<UUID> knownUuids = new HashSet<>();
      Set<String> knownNames = new HashSet<>();
      for (Player player : foreign ? List.<Player>of() : this.minecraft.level.players()) {
         knownUuids.add(player.getUUID());
         knownNames.add(player.getName().getString().toLowerCase(Locale.ROOT));
         boolean local = player == this.minecraft.player;
         if (local || showOthers) {
            out.add(new WaypointPanel.Entry(WaypointPanel.Kind.PLAYER, "player:" + player.getUUID(), player.getName().getString(), player.getX(), player.getZ(),
               local ? 0xFF55FF55 : 0xFF7FA6FF, -1.0, 0, VoxyMapSettings.playerHidden(player.getUUID()), local, null, player.getUUID(), null));
         }
      }

      if (showOthers && ServerMapIntegration.get().remotePlayersActive()) {
         for (ServerMapIntegration.RemotePlayer remote : ServerMapIntegration.get().remotePlayers(this.viewedDimension().toString(), knownUuids, knownNames)) {
            out.add(new WaypointPanel.Entry(WaypointPanel.Kind.PLAYER, "player:" + remote.uuid(), remote.name(), remote.x(), remote.z(), 0xFF7FA6FF, -1.0, 0,
               VoxyMapSettings.playerHidden(remote.uuid()), false, null, remote.uuid(), null));
         }
      }

      if (ServerMapIntegration.get().territoriesActive()) {
         for (ServerMapIntegration.Territory territory : ServerMapIntegration.get().territories(this.liveVoxyWorldId(), this.viewedDimension().toString())) {
            out.add(new WaypointPanel.Entry(WaypointPanel.Kind.TERRITORY, territoryObjectId(territory), territory.name(), territory.centroidX(), territory.centroidZ(),
               territory.color(), -1.0, 0, false, false, null, null, null));
         }
      }

      if (LitematicaPlusBridge.isAvailable() && VoxyMapSettings.schematicsEnabled() && !foreign) {
         for (LitematicaPlusBridge.Placement placement : LitematicaPlusBridge.placements()) {
            out.add(new WaypointPanel.Entry(WaypointPanel.Kind.SCHEMATIC, schematicObjectId(placement), placement.name(), placement.centerX(), placement.centerZ(),
               schematicColor(placement), placement.progress(), 0, !placement.shown(), false, placement.id(), null, null));
         }
      }

      return out;
   }

   private void stopFollowing() {
      this.followingPlayerId = null;
   }

   private static String schematicObjectId(LitematicaPlusBridge.Placement placement) {
      return "schematic:" + placement.id();
   }

   private static int schematicColor(LitematicaPlusBridge.Placement placement) {
      return !placement.shown() ? -7362625 : (placement.selected() ? -16718337 : -13645825);
   }

   private static String schematicDetail(LitematicaPlusBridge.Placement placement) {
      String size = placement.maxX() - placement.minX() + " x " + (placement.maxY() - placement.minY()) + " x " + (placement.maxZ() - placement.minZ());
      return placement.progress() < 0.0 ? size : String.format(Locale.ROOT, "%.1f%%  ·  %s", placement.progress() * 100.0, size);
   }

   private String hitTestSchematic(double mouseX, double mouseY) {
      for (int i = 0; i < this.schematicLabelRects.size(); i++) {
         if (this.schematicLabelRects.get(i).contains(mouseX, mouseY)) {
            return this.schematicLabelIds.get(i);
         }
      }

      return null;
   }

   private void drawSchematicPlacements(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      this.schematicLabelRects = List.of();
      this.schematicLabelIds = List.of();
      // размещения Litematica — из мира и измерения, где стоит игрок (Litematica держит только их): в другом измерении и
      // другом мире сервера их на карте нет
      if (this.markersVisible() && LitematicaPlusBridge.isAvailable() && VoxyMapSettings.schematicsEnabled() && !this.foreignView()) {
         List<MapScreen.ScreenRect> rects = new ArrayList<>();
         List<String> ids = new ArrayList<>();

         for (LitematicaPlusBridge.Placement placement : LitematicaPlusBridge.placements()) {
            int color = schematicColor(placement);
            double x0 = placement.minX();
            double y0 = placement.minY();
            double z0 = placement.minZ();
            double x1 = placement.maxX();
            double y1 = placement.maxY();
            double z1 = placement.maxZ();

            for (int i = 0; i < 2; i++) {
               double y = i == 0 ? y0 : y1;
               this.draw3DLine(g, x0, y, z0, x1, y, z0, color);
               this.draw3DLine(g, x1, y, z0, x1, y, z1, color);
               this.draw3DLine(g, x1, y, z1, x0, y, z1, color);
               this.draw3DLine(g, x0, y, z1, x0, y, z0, color);
            }

            this.draw3DLine(g, x0, y0, z0, x0, y1, z0, color);
            this.draw3DLine(g, x1, y0, z0, x1, y1, z0, color);
            this.draw3DLine(g, x1, y0, z1, x1, y1, z1, color);
            this.draw3DLine(g, x0, y0, z1, x0, y1, z1, color);
            MapScreen.ScreenPoint labelPoint = this.projectToScreen(placement.centerX(), y1, placement.centerZ());
            if (labelPoint != null && labelPoint.x >= 6 && labelPoint.x < this.width - 6 && labelPoint.y >= 12 && labelPoint.y < this.height - 6) {
               String label = placement.progress() < 0.0
                  ? placement.name()
                  : placement.name() + "  " + String.format(Locale.ROOT, "%.1f%%", placement.progress() * 100.0);
               int labelWidth = this.minecraft.font.width(label) + 8;
               int labelX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(labelPoint.x - labelWidth / 2, 3, Math.max(3, this.width - labelWidth - 3));
               int labelY = labelPoint.y - 14;
               MapScreen.ScreenRect rect = new MapScreen.ScreenRect(labelX, labelY, labelWidth, 11);
               boolean hovered = rect.contains((double)mouseX, (double)mouseY) || schematicObjectId(placement).equals(this.selectedObjectId);
               if (ui().vanilla()) {
                  this.flatTag(g, labelX, labelY, labelWidth, 11, 0, color, label);
                  if (placement.progress() >= 0.0) {
                     g.fill(labelX, labelY + 10, labelX + (int)Math.round(labelWidth * Math.min(1.0, placement.progress())), labelY + 11, 0xFF55FF55);
                  }
               } else {
                  g.fill(labelX, labelY, labelX + labelWidth, labelY + 11, hovered ? -301790956 : -872216300);
                  g.fill(labelX, labelY + 10, labelX + labelWidth, labelY + 11, color);
                  if (placement.progress() >= 0.0) {
                     g.fill(labelX, labelY + 10, labelX + (int)Math.round(labelWidth * Math.min(1.0, placement.progress())), labelY + 11, -11141291);
                  }

                  g.text(this.minecraft.font, label, labelX + 4, labelY + 2, -1445121);
               }
               rects.add(rect);
               ids.add(placement.id());
            }
         }

         this.schematicLabelRects = List.copyOf(rects);
         this.schematicLabelIds = List.copyOf(ids);
      }
   }

   private MapScreen.PlayerMarker playerByObjectId(String id) {
      if (id == null) {
         return null;
      } else {
         for (MapScreen.PlayerMarker marker : this.playerMarkers) {
            if (playerObjectId(marker).equals(id)) {
               return marker;
            }
         }

         return null;
      }
   }

   private static String playerObjectId(MapScreen.PlayerMarker marker) {
      return "player:" + (marker.uuid != null ? marker.uuid : marker.name.toLowerCase(Locale.ROOT));
   }

   private static String waypointObjectId(WaypointManager.Waypoint waypoint) {
      return "waypoint:" + waypoint.id();
   }

   private static String territoryObjectId(ServerMapIntegration.Territory territory) {
      return "territory:" + territory.name() + ":" + Math.round(territory.centroidX()) + ":" + Math.round(territory.centroidZ());
   }

   /** Плашка подписи на карте: Aell — скруглённая с цветной чертой, ваниль — плоская подложка как у ника. */
   private void pill(GuiGraphicsExtractor g, int x, int y, int w, boolean hovered, int color) {
      if (ui().vanilla()) {
         g.fill(x, y, x + w, y + 12, this.minecraft.options.getBackgroundColor(hovered ? 0.5F : 0.25F));
         return;
      }

      dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, 12, dev.aell.voxymapaddon.client.ui.Ui.R_ROW, hovered ? dev.aell.voxymapaddon.client.ui.Ui.PANEL_GLASS : dev.aell.voxymapaddon.client.ui.Ui.PANEL);
      dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, w, 12, dev.aell.voxymapaddon.client.ui.Ui.R_ROW, 1.0F, hovered ? dev.aell.voxymapaddon.client.ui.Ui.EDGE : dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.EDGE, 0.6F));
      g.fill(x + 2, y + 10, x + w - 2, y + 11, color);
   }

   /** Плоская подпись метки, схемы или территории: Aell — тёмная плашка с цветной чертой, ваниль — подложка ника. */
   private void flatTag(GuiGraphicsExtractor g, int x, int y, int w, int h, int aellFill, int color, String text) {
      if (ui().vanilla()) {
         g.fill(x, y, x + w, y + h, this.minecraft.options.getBackgroundColor(0.25F));
         g.text(this.minecraft.font, text, x + 4, y + 2, 0xFFFFFFFF);
         return;
      }

      g.fill(x, y, x + w, y + h, aellFill);
      g.fill(x, y + h - 1, x + w, y + h, color);
      g.text(this.minecraft.font, text, x + 4, y + 2, -1445121);
   }

   private static dev.aell.voxymapaddon.client.ui.style.UiStyle ui() {
      return dev.aell.voxymapaddon.client.ui.style.UiStyles.current();
   }

   /** Цвет текста роли: в Aell те же Ui.TEXT/TEXT_2/TEXT_3, в ваниле — белый/серые. */
   private static int tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role role) {
      return ui().color(role);
   }

   /** Подпись на карте в ванильном виде: плашка ника и текст; rect — прежние границы подписи (для кликов не меняются). */
   private void vanillaLabel(GuiGraphicsExtractor g, String text, int rectX, int rectY, int textColor) {
      ui().nameplate(g, this.minecraft.font, text, rectX + 4, rectY + 2, textColor, 1.0F);
   }

   private void drawGlassPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int accent) {
      if (ui().vanilla()) {
         ui().popup(g, x, y, w, h, 1.0F);
         return;
      }

      // канон семейства Aell_: плотная панель, тонкая светлая кромка, малый радиус
      int radius = Math.min(dev.aell.voxymapaddon.client.ui.Ui.R_CARD, Math.min(w, h) / 2);
      dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, radius, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
      dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, w, h, radius, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE);
   }

   private void capturePlayerMarkers() {
      if (this.minecraft != null && this.minecraft.level != null && this.minecraft.player != null) {
         List<MapScreen.PlayerMarker> snapshot = new ArrayList<>();
         Set<UUID> knownUuids = new HashSet<>();
         Set<String> knownNames = new HashSet<>();
         boolean showOtherPlayers = VoxyMapSettings.radarShows(dev.aell.voxymapaddon.client.map.RadarCategory.PLAYERS);

         boolean foreign = this.foreignView();
         // в чужом измерении живых игроков клиента на карте нет: они в другом мире
         for (Player player : foreign ? List.<Player>of() : this.minecraft.level.players()) {
            knownUuids.add(player.getUUID());
            knownNames.add(player.getName().getString().toLowerCase(Locale.ROOT));
            boolean local = player == this.minecraft.player;
            if (VoxyMapSettings.playerHidden(player.getUUID()) || (!local && !showOtherPlayers)) {
               continue;
            }

            snapshot.add(
               new MapScreen.PlayerMarker(
                  player.getName().getString(),
                  player.getX(),
                  player.getY(),
                  player.getZ(),
                  local,
                  false,
                  player.getUUID(),
                  player.getYHeadRot()
               )
            );
         }

         if (showOtherPlayers && ServerMapIntegration.get().remotePlayersActive()) {
            String dimensionId = this.viewedDimension().toString();

            for (ServerMapIntegration.RemotePlayer remote : ServerMapIntegration.get().remotePlayers(dimensionId, knownUuids, knownNames)) {
               if (VoxyMapSettings.playerHidden(remote.uuid())) {
                  continue;
               }

               snapshot.add(new MapScreen.PlayerMarker(remote.name(), remote.x(), remote.y(), remote.z(), false, true, remote.uuid(), Float.NaN));
            }
         }

         this.playerMarkers = List.copyOf(snapshot);
      } else {
         this.playerMarkers = List.of();
      }
   }

   /**
    * Мобы и предметы на большой карте: в 2D — иконки голов (или цветные ромбы) по категориям радара,
    * в 3D — настоящие 3D-модели рисуются миром (плоский значок их не перекрывает, как у игрока),
    * а при наведении курсора или наличии имени бирки показывается подпись.
    */
   private void drawMobMarkers(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      if (!ServerRules.radarAllowed() || !this.markersVisible() || this.minecraft == null || this.minecraft.level == null) {
         return;
      }

      List<dev.aell.voxymapaddon.client.map.MobMarkerCache.MobSnapshot> mobs = dev.aell.voxymapaddon.client.map.MobMarkerCache.snapshot();
      if (mobs.isEmpty()) {
         return;
      }

      boolean heads = dev.aell.voxymapaddon.client.map.MinimapHeads.shown(this.minecraft);
      boolean tabDown = dev.aell.voxymapaddon.client.map.MinimapHeads.isTabDown(this.minecraft);
      float markerScale = VoxyMapSettings.mapMarkerScale().factor();
      VoxyMapSettings.MobNamesMode mobNames = VoxyMapSettings.mobNamesMode();
      boolean allow3dMobs = VoxyMapSettings.map3dEntities().mobs();
      float partial = this.minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      dev.aell.voxymapaddon.client.map.MobMarkerCache.MobSnapshot hoveredMob = null;
      MapScreen.ScreenPoint hoveredPoint = null;
      double hoveredDist = Double.POSITIVE_INFINITY;
      int hoveredExtent = 4;
      double hoveredModelPixels = 0.0;

      for (dev.aell.voxymapaddon.client.map.RadarCategory category : dev.aell.voxymapaddon.client.map.RadarCategory.MARKER_DRAW_ORDER) {
         if (!VoxyMapSettings.radarShows(category)) {
            continue;
         }

         for (dev.aell.voxymapaddon.client.map.MobMarkerCache.MobSnapshot mob : mobs) {
            if (mob.category() != category) {
               continue;
            }

            double[] at = mob.positionAt(partial);
            if (this.layerMode && at[1] > this.sliceY + 1.5) {
               continue;
            }

            MapScreen.ScreenPoint point = this.projectToScreen(at[0], at[1], at[2]);
            if (point == null || point.x < 8 || point.x >= this.width - 8 || point.y < 16 || point.y >= this.height - 8) {
               continue;
            }

            net.minecraft.world.entity.Entity source = mob.source();
            // модель всегда в настоящем размере: пока она мельче значка, вместо неё рисуется плоский значок
            double modelPixels = !this.mode2D && allow3dMobs && source != null && !source.isRemoved()
               ? dev.aell.voxymapaddon.client.map.MapPlayerScale.pixels(at[0], at[1], at[2])
               : 0.0;
            boolean modelShown = modelPixels >= dev.aell.voxymapaddon.client.map.MapPlayerScale.MIN_PIXELS;
            int extent;
            if (!modelShown) {
               if (heads && mob.face() != null) {
                  if (markerScale != 1.0F) {
                     g.pose().pushMatrix();
                     g.pose().translate(point.x, point.y);
                     g.pose().scale(markerScale, markerScale);
                     g.pose().translate(-point.x, -point.y);
                     int rawExt = dev.aell.voxymapaddon.client.map.MinimapRenderer.drawMobHead(
                        g, mob.face(), point.x, point.y, dev.aell.voxymapaddon.client.map.MinimapRenderer.outlineFor(category), 255
                     );
                     g.pose().popMatrix();
                     extent = Math.round(rawExt * markerScale);
                  } else {
                     extent = dev.aell.voxymapaddon.client.map.MinimapRenderer.drawMobHead(
                        g, mob.face(), point.x, point.y, dev.aell.voxymapaddon.client.map.MinimapRenderer.outlineFor(category), 255
                     );
                  }
               } else {
                  int radius = Math.max(2, Math.round((category == dev.aell.voxymapaddon.client.map.RadarCategory.ITEMS ? 2 : 3) * markerScale));
                  drawDiamond(g, point.x, point.y, radius + 1, -301331950);
                  drawDiamond(g, point.x, point.y, radius, category.color());
                  extent = radius + 1;
               }
            } else {
               extent = (int)Math.ceil(modelPixels * 0.5);
            }

            double dist = mouseX >= 0 ? Math.hypot(point.x - mouseX, point.y - mouseY) : Double.POSITIVE_INFINITY;
            if (dist <= 10.0 * markerScale && dist < hoveredDist) {
               hoveredDist = dist;
               hoveredMob = mob;
               hoveredPoint = point;
               hoveredExtent = extent;
               hoveredModelPixels = modelPixels;
            } else if (source != null && mobNames.shown(source.hasCustomName(), tabDown, false)) {
               this.drawMobLabel(g, source.getDisplayName().getString(), point, category.color(), modelShown, modelPixels, extent, false);
            }
         }
      }

      if (hoveredMob != null && hoveredPoint != null && hoveredMob.source() != null) {
         if (mobNames.shown(hoveredMob.source().hasCustomName(), tabDown, true)) {
            boolean modelShown = hoveredModelPixels >= dev.aell.voxymapaddon.client.map.MapPlayerScale.MIN_PIXELS;
            this.drawMobLabel(
               g,
               hoveredMob.source().getDisplayName().getString(),
               hoveredPoint,
               hoveredMob.category().color(),
               modelShown,
               hoveredModelPixels,
               hoveredExtent,
               true
            );
         }
      }
   }

   private void drawMobLabel(
      GuiGraphicsExtractor g,
      String label,
      MapScreen.ScreenPoint point,
      int color,
      boolean modelShown,
      double modelPixels,
      int extent,
      boolean hovered
   ) {
      if (label == null || label.isEmpty()) {
         return;
      }

      int labelWidth = this.minecraft.font.width(label) + 8;
      int labelX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(point.x - labelWidth / 2, 3, Math.max(3, this.width - labelWidth - 3));
      int labelY = modelShown ? point.y - (int)Math.ceil(modelPixels) - 14 : point.y - extent - 13;
      this.pill(g, labelX, labelY, labelWidth, hovered, color);
      g.text(this.minecraft.font, label, labelX + 4, labelY + 2, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
   }

   private void drawFlagMarkers(GuiGraphicsExtractor g) {
      if (this.markersVisible() && ServerMapIntegration.get().territoriesActive() && this.minecraft != null && this.minecraft.level != null) {
         String dimensionId = this.minecraft.level.dimension().identifier().toString();

         for (ServerMapIntegration.Territory territory : ServerMapIntegration.get().territories(this.liveVoxyWorldId(), dimensionId)) {
            List<double[]> vertices = territory.outline();
            if (!vertices.isEmpty()) {
               boolean anyVisible;
               if (vertices.size() == 1) {
                  double[] vertex = vertices.get(0);
                  MapScreen.ScreenPoint point = this.projectToScreen(vertex[0], this.viewCenterY, vertex[1]);
                  anyVisible = point != null;
                  if (anyVisible) {
                     drawDiamond(g, point.x, point.y, 5, -301331950);
                     drawDiamond(g, point.x, point.y, 3, territory.color());
                  }
               } else {
                  MapScreen.ScreenPoint[] outline = new MapScreen.ScreenPoint[vertices.size()];

                  for (int i = 0; i < vertices.size(); i++) {
                     double[] vertex = vertices.get(i);
                     outline[i] = this.projectToScreen(vertex[0], this.viewCenterY, vertex[1]);
                  }

                  anyVisible = false;

                  for (int i = 0; i < outline.length; i++) {
                     MapScreen.ScreenPoint a = outline[i];
                     MapScreen.ScreenPoint b = outline[(i + 1) % outline.length];
                     if (a != null && b != null) {
                        anyVisible |= this.drawDashedLine(g, a.x, a.y, b.x, b.y, territory.color());
                     }
                  }
               }

               if (anyVisible) {
                  MapScreen.ScreenPoint labelPoint = this.projectToScreen(territory.centroidX(), this.viewCenterY, territory.centroidZ());
                  if (labelPoint != null && labelPoint.x >= 6 && labelPoint.x < this.width - 6 && labelPoint.y >= 12 && labelPoint.y < this.height - 6) {
                     int labelWidth = this.minecraft.font.width(territory.name()) + 8;
                     int labelX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(labelPoint.x - labelWidth / 2, 3, Math.max(3, this.width - labelWidth - 3));
                     int labelY = labelPoint.y - 5;
                     this.flatTag(g, labelX, labelY, labelWidth, 11, -1727854316, territory.color(), territory.name());
                  }
               }
            }
         }
      }
   }

   private void drawWaypoints(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      this.lastProjectedWaypoints = List.of();
      if (this.markersVisible() && VoxyMapSettings.waypointsEnabled()) {
         String worldId = this.currentVoxyWorldId();
         if (worldId != null) {
            List<WaypointManager.Waypoint> waypoints = WaypointManager.visibleForWorld(worldId, WaypointDisplay.Surface.MAP);
            List<MapScreen.ProjectedWaypoint> projected = new ArrayList<>();

            for (WaypointManager.Waypoint waypoint : waypoints) {
               MapScreen.ScreenPoint point = this.projectToScreen(waypoint.x(), waypoint.y(), waypoint.z());
               if (point != null && point.x >= 8 && point.x < this.width - 8 && point.y >= 20 && point.y < this.height - 8) {
                  String label = waypoint.name();
                  if (this.minecraft.player != null) {
                     long distance = Math.round(Math.hypot(waypoint.x() - this.minecraft.player.getX(), waypoint.z() - this.minecraft.player.getZ()));
                     label = label + "  " + distance + "m";
                  }

                  int labelWidth = this.minecraft.font.width(label) + 8;
                  int labelX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(point.x - labelWidth / 2, 3, Math.max(3, this.width - labelWidth - 3));
                  int labelY = point.y - 26;
                  projected.add(new MapScreen.ProjectedWaypoint(waypoint, point, label, labelX, labelY, labelWidth, 11));
               }
            }

            for (MapScreen.ProjectedWaypoint entry : projected) {
               boolean selected = entry.waypoint.id().equals(this.selectedWaypointId);
               boolean hovered = selected || Math.hypot(entry.point.x - mouseX, entry.point.y - mouseY) <= 10.0;
               this.drawWaypointPin(g, entry.point, entry.waypoint.color(), hovered);
            }

            List<MapScreen.ProjectedWaypoint> labelOrder = new ArrayList<>(projected);
            labelOrder.sort(Comparator.comparing(entry -> !entry.waypoint.id().equals(this.selectedWaypointId)));
            List<MapScreen.ScreenRect> claimedLabels = new ArrayList<>();

            for (MapScreen.ProjectedWaypoint entry : labelOrder) {
               boolean selected = entry.waypoint.id().equals(this.selectedWaypointId);
               boolean hovered = selected || Math.hypot(entry.point.x - mouseX, entry.point.y - mouseY) <= 10.0;
               MapScreen.ScreenRect labelBounds = new MapScreen.ScreenRect(entry.labelX, entry.labelY, entry.labelW, entry.labelH);
               boolean overlaps = claimedLabels.stream().anyMatch(existing -> rectanglesOverlap(existing, labelBounds));
               if (!overlaps || hovered) {
                  this.flatTag(g, entry.labelX, entry.labelY, entry.labelW, entry.labelH, hovered ? -301790956 : -872216300, entry.waypoint.color(), entry.label);
                  claimedLabels.add(labelBounds);
               }
            }

            this.lastProjectedWaypoints = List.copyOf(projected);
            if (this.waypointForm instanceof WaypointForm) {
               double[] pending = this.waypointForm.previewPosition();
               MapScreen.ScreenPoint pendingPoint = this.projectToScreen(pending[0], pending[1], pending[2]);
               if (pendingPoint != null) {
                  this.drawWaypointPin(g, pendingPoint, this.waypointForm.color(), true);
               }
            }
         }
      }
   }

   private void drawWaypointPin(GuiGraphicsExtractor g, MapScreen.ScreenPoint point, int color, boolean hovered) {
      int bodyCenterY = point.y - 7;
      int radius = hovered ? 7 : 5;
      this.drawSolidLine(g, point.x, bodyCenterY + radius - 1, point.x, point.y, -301331950);
      drawDiamond(g, point.x, bodyCenterY, radius + 2, -301331950);
      drawDiamond(g, point.x, bodyCenterY, radius, color);
      g.fill(point.x - 1, bodyCenterY - 1, point.x + 2, bodyCenterY + 2, -1);
   }

   private WaypointManager.Waypoint hitTestWaypoint(double mouseX, double mouseY) {
      for (MapScreen.ProjectedWaypoint entry : this.lastProjectedWaypoints) {
         if (Math.hypot(entry.point.x - mouseX, entry.point.y - mouseY) <= 10.0) {
            return entry.waypoint;
         }

         if (mouseX >= entry.labelX && mouseX <= entry.labelX + entry.labelW && mouseY >= entry.labelY && mouseY <= entry.labelY + entry.labelH) {
            return entry.waypoint;
         }
      }

      return null;
   }

   private static boolean rectanglesOverlap(MapScreen.ScreenRect first, MapScreen.ScreenRect second) {
      return first.x < second.right() && first.right() > second.x && first.y < second.bottom() && first.bottom() > second.y;
   }

   private WaypointManager.Waypoint selectedWaypoint() {
      String worldId = this.currentVoxyWorldId();
      return worldId != null && this.selectedWaypointId != null
         ? WaypointManager.forWorld(worldId).stream().filter(waypoint -> waypoint.id().equals(this.selectedWaypointId)).findFirst().orElse(null)
         : null;
   }

   private void deleteSelectedWaypoint() {
      String worldId = this.currentVoxyWorldId();
      WaypointManager.Waypoint selected = this.selectedWaypoint();
      if (worldId != null && selected != null && !this.blockedFromEditing(worldId, selected)) {
         this.deletedWaypoint = selected;
         this.deletedWaypointWorldId = worldId;
         this.undoDeleteUntilNanos = System.nanoTime() + 8000000000L;
         // the next waypoint (the previous one after the last) takes over the card instead of the card closing
         java.util.List<WaypointManager.Waypoint> all = WaypointManager.forWorld(worldId);
         int at = -1;
         for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().equals(selected.id())) {
               at = i;
               break;
            }
         }
         WaypointManager.Waypoint next = at < 0 ? null : at + 1 < all.size() ? all.get(at + 1) : at > 0 ? all.get(at - 1) : null;
         WaypointManager.remove(worldId, selected.id());
         if (next != null) {
            this.selectedWaypointId = next.id();
            this.selectedObjectId = waypointObjectId(next);
            this.viewCenterX = next.x();
            this.viewCenterZ = next.z();
            this.stopFollowing();
         } else {
            this.selectedWaypointId = null;
            this.selectedObjectId = null;
         }
      }
   }

   private void undoWaypointDelete() {
      if (this.deletedWaypoint != null && System.nanoTime() <= this.undoDeleteUntilNanos) {
         if (WaypointManager.restore(this.deletedWaypointWorldId, this.deletedWaypoint)) {
            this.selectedWaypointId = this.deletedWaypoint.id();
            this.selectedObjectId = waypointObjectId(this.deletedWaypoint);
            this.deletedWaypoint = null;
            this.deletedWaypointWorldId = null;
            this.undoDeleteUntilNanos = 0L;
         }
      }
   }

   private void beginRenameWaypoint(WaypointManager.Waypoint waypoint) {
      this.waypointToRename = waypoint;
      this.textInputKind = MapScreen.TextInputKind.RENAME_WAYPOINT;
      this.nameInputBuffer.setLength(0);
      this.nameInputBuffer.append(waypoint.name());
   }

   private void drawWaypointCard(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      this.waypointCardButtons.clear();
      this.waypointCardW = 0;
      this.waypointCardH = 0;
      if (this.waypointForm != null || this.textInputKind != null || this.uiHidden) {
         return;
      }

      WaypointManager.Waypoint wp = this.selectedWaypoint();
      if (wp == null) {
         return;
      }

      MapScreen.ScreenPoint pt = null;
      for (MapScreen.ProjectedWaypoint pw : this.lastProjectedWaypoints) {
         if (pw.waypoint.id().equals(wp.id())) {
            pt = pw.point;
            break;
         }
      }
      if (pt == null) {
         pt = this.projectToScreen(wp.x(), wp.y(), wp.z());
      }

      Font font = this.minecraft.font;
      String name = wp.name();
      double dist = this.minecraft.player != null
         ? Math.hypot(wp.x() - this.minecraft.player.getX(), wp.z() - this.minecraft.player.getZ())
         : 0.0;
      String distStr = dist >= 1000.0 ? String.format(Locale.ROOT, "%.1fкм", dist / 1000.0) : Math.round(dist) + "м";
      String coords = String.format(Locale.ROOT, "%s  •  %.0f, %.0f", distStr, wp.x(), wp.z());

      String renameLabel = "✏ " + Component.translatable("screen.voxymapaddon.waypoint.rename").getString();
      String editLabel = "✎ " + Component.translatable("screen.voxymapaddon.waypoint.configure").getString();
      String deleteLabel = "✕ " + Component.translatable("screen.voxymapaddon.waypoint.delete").getString();
      String tpLabel = "✦ " + Component.translatable("screen.voxymapaddon.waypoint.teleport_short").getString();

      int wRename = font.width(renameLabel) + 12;
      int wEdit = font.width(editLabel) + 12;
      int wDelete = font.width(deleteLabel) + 12;
      int wTp = this.canTeleport() ? font.width(tpLabel) + 12 : 0;
      String routeLabel = "→ " + Component.translatable("screen.voxymapaddon.waypoint.route_short").getString();
      int wRoute = dev.aell.voxymapaddon.client.nav.Navigator.available() && !this.foreignView() ? font.width(routeLabel) + 12 : 0;

      int rowButtonsW = wRename + wEdit + wDelete + (wTp > 0 ? wTp + 4 : 0) + (wRoute > 0 ? wRoute + 4 : 0) + 12;
      int headerW = 18 + font.width(name) + 8 + font.width(coords) + 24;
      int cardW = Math.max(Math.max(rowButtonsW + 16, headerW), 210);
      int cardH = 50;

      int cardX;
      int cardY;
      if (pt != null) {
         cardX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(pt.x - cardW / 2, 8, Math.max(8, this.width - cardW - 8));
         cardY = pt.y + 14;
         if (cardY + cardH > this.height - 30) {
            cardY = pt.y - 30 - cardH;
         }
         cardY = dev.aell.voxymapaddon.client.compat.Clamp.clamp(cardY, 8, Math.max(8, this.height - cardH - 8));
      } else {
         cardX = this.width / 2 - cardW / 2;
         cardY = this.height - cardH - 36;
      }

      this.waypointCardX = cardX;
      this.waypointCardY = cardY;
      this.waypointCardW = cardW;
      this.waypointCardH = cardH;

      if (ui().vanilla()) {
         ui().popup(g, cardX, cardY, cardW, cardH, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, cardX, cardY, cardW, cardH, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, dev.aell.voxymapaddon.client.ui.Ui.PANEL_DEEP);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, cardX, cardY, cardW, cardH, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(wp.color() | 0xFF000000, 0.75F));
      }

      int dotX = cardX + 12;
      int dotY = cardY + 11;
      drawDiamond(g, dotX, dotY, 4, wp.color());

      int maxTitleW = cardW - 44;
      String titleText = name;
      if (font.width(titleText + "  " + coords) > maxTitleW) {
         while (titleText.length() > 2 && font.width(titleText + "…  " + coords) > maxTitleW) {
            titleText = titleText.substring(0, titleText.length() - 1);
         }
         titleText += "…";
      }
      g.text(font, titleText, cardX + 22, cardY + 7, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
      g.text(font, coords, cardX + 24 + font.width(titleText), cardY + 7, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.MUTED));

      int closeBtnX = cardX + cardW - 18;
      int closeBtnY = cardY + 5;
      boolean closeOver = mouseX >= closeBtnX && mouseX < closeBtnX + 14 && mouseY >= closeBtnY && mouseY < closeBtnY + 14;
      g.text(font, "✕", closeBtnX + 2, closeBtnY + 2, closeOver ? tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT) : tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.MUTED));
      this.waypointCardButtons.add(new Object[]{"close", closeBtnX, closeBtnY, 14, 14});

      int bx = cardX + 8;
      int by = cardY + 24;
      int bh = 18;

      boolean overRename = mouseX >= bx && mouseX < bx + wRename && mouseY >= by && mouseY < by + bh;
      this.cardButton(g, font, bx, by, wRename, bh, renameLabel, overRename, dev.aell.voxymapaddon.client.ui.Ui.ROW_HOVER, dev.aell.voxymapaddon.client.ui.Ui.ACCENT, dev.aell.voxymapaddon.client.ui.Ui.TEXT);
      this.waypointCardButtons.add(new Object[]{"rename", bx, by, wRename, bh});
      bx += wRename + 4;

      boolean overEdit = mouseX >= bx && mouseX < bx + wEdit && mouseY >= by && mouseY < by + bh;
      this.cardButton(g, font, bx, by, wEdit, bh, editLabel, overEdit, dev.aell.voxymapaddon.client.ui.Ui.ROW_HOVER, dev.aell.voxymapaddon.client.ui.Ui.ACCENT, dev.aell.voxymapaddon.client.ui.Ui.TEXT);
      this.waypointCardButtons.add(new Object[]{"edit", bx, by, wEdit, bh});
      bx += wEdit + 4;

      boolean overDelete = mouseX >= bx && mouseX < bx + wDelete && mouseY >= by && mouseY < by + bh;
      this.cardButton(g, font, bx, by, wDelete, bh, deleteLabel, overDelete, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.DANGER, 0.3F), dev.aell.voxymapaddon.client.ui.Ui.DANGER, dev.aell.voxymapaddon.client.ui.Ui.TEXT_2);
      this.waypointCardButtons.add(new Object[]{"delete", bx, by, wDelete, bh});
      bx += wDelete + 4;

      if (wTp > 0) {
         boolean overTp = mouseX >= bx && mouseX < bx + wTp && mouseY >= by && mouseY < by + bh;
         this.cardButton(g, font, bx, by, wTp, bh, tpLabel, overTp, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.ON, 0.3F), dev.aell.voxymapaddon.client.ui.Ui.ON, dev.aell.voxymapaddon.client.ui.Ui.TEXT);
         this.waypointCardButtons.add(new Object[]{"tp", bx, by, wTp, bh});
         bx += wTp + 4;
      }

      if (wRoute > 0) {
         boolean overRoute = mouseX >= bx && mouseX < bx + wRoute && mouseY >= by && mouseY < by + bh;
         this.cardButton(g, font, bx, by, wRoute, bh, routeLabel, overRoute, dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.ACCENT, 0.3F), dev.aell.voxymapaddon.client.ui.Ui.ACCENT, dev.aell.voxymapaddon.client.ui.Ui.TEXT);
         this.waypointCardButtons.add(new Object[]{"route", bx, by, wRoute, bh});
      }
   }

   /** Кнопка карточки метки: Aell — контур с цветным наведением, ваниль — обычная кнопка. */
   private void cardButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean over, int hoverFill, int hoverColor, int idleText) {
      if (ui().vanilla()) {
         ui().labelButton(g, font, x, y, w, h, label, over ? 1.0F : 0.0F, true, 1.0F);
         return;
      }

      dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, dev.aell.voxymapaddon.client.ui.Ui.R_CTRL, over ? hoverFill : dev.aell.voxymapaddon.client.ui.Ui.PANEL);
      dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, w, h, dev.aell.voxymapaddon.client.ui.Ui.R_CTRL, 1.0F, over ? hoverColor : dev.aell.voxymapaddon.client.ui.Ui.EDGE);
      g.centeredText(font, label, x + w / 2, y + 5, over ? hoverColor : idleText);
   }

   private boolean waypointCardClick(double mouseX, double mouseY) {
      WaypointManager.Waypoint wp = this.selectedWaypoint();
      if (wp == null) {
         return false;
      }

      for (Object[] b : this.waypointCardButtons) {
         String action = (String)b[0];
         int x = (Integer)b[1];
         int y = (Integer)b[2];
         int w = (Integer)b[3];
         int h = (Integer)b[4];
         if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h) {
            ui().click();
            switch (action) {
               case "rename" -> this.beginRenameWaypoint(wp);
               case "edit" -> this.beginEditWaypoint(wp);
               case "delete" -> this.deleteSelectedWaypoint();
               case "tp" -> {
                  if (this.canTeleport() && TeleportCommand.send(this.minecraft, Mth.floor(wp.x()), Mth.floor(wp.y()), Mth.floor(wp.z()))) {
                     this.onClose();
                  }
               }
               case "route" -> {
                  String routeWorld = this.currentVoxyWorldId();
                  if (routeWorld != null && !this.foreignView()) {
                     this.startRoute(dev.aell.voxymapaddon.client.nav.RouteCommands.toWaypoint(wp, routeWorld));
                  }
               }
               case "close" -> this.selectedWaypointId = null;
            }
            return true;
         }
      }

      return this.isInsideWaypointCard(mouseX, mouseY);
   }

   private void drawTransientMapMessage(GuiGraphicsExtractor g) {
      String message = null;
      if (this.surfacePickPending && !this.surfacePickQuiet) {
         message = Component.translatable("screen.voxymapaddon.waypoint.picking").getString();
      } else if (System.nanoTime() < this.pickFailureUntilNanos) {
         message = Component.translatable("screen.voxymapaddon.waypoint.no_surface").getString();
      } else if (this.deletedWaypoint != null && System.nanoTime() < this.undoDeleteUntilNanos) {
         message = Component.translatable("screen.voxymapaddon.waypoint.deleted_undo").getString();
      } else if (this.transientMessage != null && System.nanoTime() < this.transientMessageUntilNanos) {
         message = this.transientMessage;
      }

      if (message != null) {
         int boxW = this.minecraft.font.width(message) + 20;
         int boxX = (this.width - boxW) / 2;
         int boxY = this.height - 54;
         this.drawGlassPanel(g, boxX, boxY, boxW, 20, 0, 0);
         g.centeredText(this.minecraft.font, message, this.width / 2, boxY + 6, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
      }
   }

   private void showTransientMessage(Component message) {
      this.transientMessage = message.getString();
      this.transientMessageUntilNanos = System.nanoTime() + 3000000000L;
   }

   private void beginAddWaypoint(double worldX, double worldY, double worldZ) {
      String worldId = this.currentVoxyWorldId();
      if (worldId != null) {
         this.openWaypointForm(WaypointForm.create(worldId, worldX, worldY, worldZ, this.waypointFormListener()));
      }
   }

   private void beginEditWaypoint(WaypointManager.Waypoint waypoint) {
      String worldId = this.currentVoxyWorldId();
      if (worldId != null && !this.blockedFromEditing(worldId, waypoint)) {
         this.openWaypointForm(WaypointForm.edit(worldId, waypoint, this.waypointFormListener()));
      }
   }

   private void beginAddObject(double worldX, double worldY, double worldZ) {
      String worldId = this.currentVoxyWorldId();
      if (worldId != null) {
         this.openWaypointForm(ObjectForm.create(worldId, worldX, worldY, worldZ, this.objectFormListener()));
      }
   }

   private void beginEditObject(dev.aell.voxymapaddon.client.objects.MapObject object) {
      this.openWaypointForm(ObjectForm.edit(object, this.objectFormListener()));
   }

   // ------------------------------------------------------------------ naming rivers, seas, peaks

   /** Shown at the top while a trace runs, or null. */
   private String traceStatus;
   private dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand;
   private dev.aell.voxymapaddon.client.objects.MapObject wandShape;
   private boolean wandBusy;
   private boolean wandPressPending;
   private double wandPressX;
   private double wandPressY;
   private int wandPressMode;

   /** Finds the river, sea or peak under the point and opens the form with its shape and a name to suit it. */
   private void nameFeatureAt(double x, double z) {
      String worldId = this.currentVoxyWorldId();
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Sampler sampler = dev.aell.voxymapaddon.client.objects.FeatureTracer.sampler();
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Heights heights = dev.aell.voxymapaddon.client.objects.FeatureTracer.heights();
      if (worldId == null || sampler == null || heights == null || this.traceStatus != null) {
         return;
      }
      List<dev.aell.voxymapaddon.client.objects.MapObject> named = new ArrayList<>();
      for (dev.aell.voxymapaddon.client.objects.MapObject object : dev.aell.voxymapaddon.client.objects.MapObjectStore.forWorld(worldId)) {
         named.add(object.copy());
      }
      List<dev.aell.voxymapaddon.client.objects.MapObject> rivers = named.stream().filter(o -> o.kind() == dev.aell.voxymapaddon.client.objects.MapObjectType.RIVER).toList();
      this.traceStatus = "screen.voxymapaddon.feature.tracing";
      // how far off the water a click may land and still mean it: a few pixels at the current zoom
      double reach = Math.max(16.0, 8.0 * this.blocksPerPixel);
      dev.aell.voxymapaddon.client.objects.FeatureTracer.kindAt(sampler, x, z, reach).thenCompose(kind -> switch (kind) {
         case "river" -> dev.aell.voxymapaddon.client.objects.FeatureTracer.river(sampler, x, z, reach, rivers);
         case "ocean" -> dev.aell.voxymapaddon.client.objects.FeatureTracer.sea(sampler, x, z, reach);
         default -> dev.aell.voxymapaddon.client.objects.FeatureTracer.peak(heights, x, z, named);
      }).whenComplete((result, error) -> this.minecraft.execute(() -> {
         this.traceStatus = null;
         if (error != null) {
            dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.warn("Feature trace failed", error);
         }
         if (this.minecraft.gui.screen() != this) {
            return;
         }
         if (result == null) {
            this.showTransientMessage(Component.translatable("screen.voxymapaddon.feature.failed"));
         } else if (result.template() == null) {
            this.showTransientMessage(Component.translatable(result.error(), result.argument() == null ? "" : result.argument()));
         } else if (this.waypointForm == null && worldId.equals(this.currentVoxyWorldId())) {
            this.openWaypointForm(ObjectForm.create(worldId, result.template(), this.objectFormListener()));
         }
      }));
   }

   /** A new region (a country, a province) drawn round with the pencil. */
   private void drawRegion(double x, double y, double z) {
      String worldId = this.currentVoxyWorldId();
      if (worldId != null) {
         this.cancelWand();
         this.openWaypointForm(ObjectForm.draw(worldId, x, y, z, this.objectFormListener()));
      }
   }

   private void startWand(double x, double z) {
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Sampler sampler = dev.aell.voxymapaddon.client.objects.FeatureTracer.sampler();
      if (sampler == null) {
         return;
      }
      this.wand = new dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand(sampler, x, z);
      this.wandShape = null;
      this.wandClick(x, z, 0);
   }

   /** mode 0 new selection, 1 add, 2 take away. */
   private void wandClick(double x, double z, int mode) {
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand current = this.wand;
      if (current == null || this.wandBusy) {
         return;
      }
      this.wandRun(current.click(x, z, mode), false);
   }

   private void wandRun(java.util.concurrent.CompletableFuture<dev.aell.voxymapaddon.client.objects.FeatureTracer.Result> future, boolean margin) {
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand current = this.wand;
      this.wandBusy = true;
      future.whenComplete((result, error) -> this.minecraft.execute(() -> {
         if (this.wand != current) {
            return;
         }
         this.wandBusy = false;
         if (result == null) {
            this.showTransientMessage(Component.translatable("screen.voxymapaddon.feature.failed"));
         } else if (result.template() != null) {
            this.wandShape = result.template();
            if (margin) {
               int blocks = current.marginBlocks();
               this.showTransientMessage(Component.translatable("screen.voxymapaddon.object.wand.margin", (blocks > 0 ? "+" : "") + blocks));
            }
         } else {
            if ("screen.voxymapaddon.wand.empty".equals(result.error())) {
               this.wandShape = null;
            }
            this.showTransientMessage(Component.translatable(result.error()));
         }
      }));
   }

   private void confirmWand() {
      String worldId = this.currentVoxyWorldId();
      if (this.wandShape != null && worldId != null && !this.wandBusy) {
         dev.aell.voxymapaddon.client.objects.MapObject shape = this.wandShape;
         this.cancelWand();
         this.openWaypointForm(ObjectForm.create(worldId, shape, this.objectFormListener()));
      }
   }

   private void cancelWand() {
      this.wand = null;
      this.wandShape = null;
      this.wandBusy = false;
      this.wandPressPending = false;
   }

   private void drawFeatureBanner(GuiGraphicsExtractor g) {
      Component text = null;
      if (this.wand != null) {
         text = Component.translatable(this.wandBusy ? "screen.voxymapaddon.wand.busy" : "screen.voxymapaddon.wand.banner");
      } else if (this.traceStatus != null) {
         text = Component.translatable(this.traceStatus);
      }
      if (text == null) {
         return;
      }
      // at the bottom, clear of the panels along the top
      List<net.minecraft.util.FormattedCharSequence> lines = this.minecraft.font.split(text, Math.min(320, this.width - 40));
      int w = 0;
      for (net.minecraft.util.FormattedCharSequence line : lines) {
         w = Math.max(w, this.minecraft.font.width(line));
      }
      w += 16;
      int h = lines.size() * 10 + 6;
      int x = (this.width - w) / 2;
      int y = this.height - h - 8;
      dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, 6.0F, 0xE0141418);
      for (int i = 0; i < lines.size(); i++) {
         g.text(this.minecraft.font, lines.get(i), x + 8, y + 4 + i * 10, 0xFFFFFFFF, false);
      }
   }

   private ObjectForm.Listener objectFormListener() {
      return new ObjectForm.Listener() {
         @Override
         public void saved(dev.aell.voxymapaddon.client.objects.MapObject object) {
            MapScreen.this.closeWaypointForm();
         }

         @Override
         public void deleted(dev.aell.voxymapaddon.client.objects.MapObject object) {
            MapScreen.this.closeWaypointForm();
            MapScreen.this.showTransientMessage(Component.translatable("screen.voxymapaddon.object.deleted", object.name));
         }

         @Override
         public void cancelled() {
            MapScreen.this.closeWaypointForm();
         }

         @Override
         public void relayout() {
            MapScreen.this.installWaypointForm();
         }
      };
   }

   /** Settlements and other named places, under the waypoints. */
   private void drawMapObjects(GuiGraphicsExtractor g) {
      if (!this.foreignView()) {
         dev.aell.voxymapaddon.client.objects.VillageDetector.lookAt(this.viewCenterX, this.viewCenterZ);
      }
      String worldId = this.currentVoxyWorldId();
      if (worldId == null || !this.markersVisible()) {
         return;
      }
      dev.aell.voxymapaddon.client.objects.HeightCache.frame();
      MapObjectLayer.Projector projector = this.objectProjector();
      ObjectForm form = this.waypointForm instanceof ObjectForm open ? open : null;
      dev.aell.voxymapaddon.client.objects.MapObject preview = form == null ? this.wandShape : form.preview();
      String selected = this.selectedObjectId != null && this.selectedObjectId.startsWith("place:") ? this.selectedObjectId.substring(6) : null;
      this.objectLayer.mouse(this.lastMouseX, this.lastMouseY);
      this.objectLayer.draw(g, this.minecraft.font, projector, dev.aell.voxymapaddon.client.objects.MapObjectStore.forWorld(worldId), preview,
         form == null ? null : form.editedId(), selected, this.width, this.height);
      if (preview != null && form != null) {
         MapObjectLayer.handles(g, this.minecraft.font, projector, preview, form.pickingPoint() - 1);
         form.extractMap(g);
      }
      this.drawFeatureBanner(g);
   }

   private WaypointForm.Listener waypointFormListener() {
      return new WaypointForm.Listener() {
         {
            Objects.requireNonNull(MapScreen.this);
         }

         @Override
         public void saved(WaypointManager.Waypoint waypoint) {
            MapScreen.this.selectedWaypointId = waypoint.id();
            MapScreen.this.selectedObjectId = MapScreen.waypointObjectId(waypoint);
            MapScreen.this.closeWaypointForm();
         }

         @Override
         public void cancelled() {
            MapScreen.this.closeWaypointForm();
         }

         @Override
         public void teleported() {
            MapScreen.this.closeWaypointForm();
            MapScreen.this.onClose();
         }
      };
   }

   private void openWaypointForm(MapForm form) {
      this.closeWaypointForm();
      this.cancelTextInput();
      this.contextMenu.close();
      if (form instanceof WaypointForm) {
         form.setHint(Component.translatable("screen.voxymapaddon.waypoint.map_hint"));
      }
      this.waypointForm = form;
      this.installWaypointForm();
      form.setMap(this.shapeMapAccess());
   }

   /** Set while the shape editor has the left button (drawing, dragging a corner). */
   private boolean formDragging;

   private ShapeEditor.MapAccess shapeMapAccess() {
      return new ShapeEditor.MapAccess() {
         @Override
         public double[] ground(double screenX, double screenY, double y) {
            MapScreen.GroundPoint p = MapScreen.this.groundAt(screenX, screenY, y);
            return p == null ? null : new double[]{p.x, p.z};
         }

         @Override
         public MapObjectLayer.Projector projector() {
            return MapScreen.this.objectProjector();
         }

         @Override
         public double blocksPerPixel() {
            return MapScreen.this.blocksPerPixel;
         }
      };
   }

   private MapObjectLayer.Projector objectProjector() {
      return (x, y, z) -> {
         MapScreen.ScreenPoint point = this.projectToScreen(x, y, z);
         return point == null ? null : new float[]{point.fx, point.fy};
      };
   }

   /** The point under the mouse on the level {@code planeY} (the map's ground level in 2D). */
   private MapScreen.GroundPoint groundAt(double mouseX, double mouseY, double planeY) {
      if (this.mode2D) {
         return this.mapPointAt(mouseX, mouseY);
      }
      VoxyMapPicker.Ray ray = this.mapRayAt(mouseX, mouseY);
      if (ray == null || Math.abs(ray.directionY()) < 1.0E-6) {
         return this.mapPointAt(mouseX, mouseY);
      }
      double t = (planeY - ray.originY()) / ray.directionY();
      return t > 0.0 && Double.isFinite(t) ? new MapScreen.GroundPoint(ray.originX() + ray.directionX() * t, ray.originZ() + ray.directionZ() * t) : null;
   }

   private void installWaypointForm() {
      if (this.waypointForm != null) {
         for (AbstractWidget widget : this.waypointForm.widgets()) {
            this.removeWidget(widget);
         }

         for (AbstractWidget widget : this.waypointForm.layout(this.minecraft.font, this.width, this.height, 16)) {
            this.addRenderableWidget(widget);
         }

         this.setFocused(this.waypointForm.nameBox());
      }
   }

   private void closeWaypointForm() {
      this.pinPressPending = false;
      this.formDragging = false;
      if (this.waypointForm != null) {
         this.setFocused(null);

         for (AbstractWidget widget : this.waypointForm.widgets()) {
            this.removeWidget(widget);
         }

         this.waypointForm = null;
      }
   }

   private void drawWaypointForm(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
      if (this.waypointForm != null) {
         this.waypointForm.mouse(mouseX, mouseY);
         this.waypointForm.extractPanel(g, this.minecraft.font);

         for (AbstractWidget widget : this.waypointForm.widgets()) {
            widget.extractRenderState(g);
         }

         this.waypointForm.extractOverlay(g, this.minecraft.font);
      }
   }

   private void syncTextInput() {
      if (this.minecraft != null) {
         if (this.textInputKind == null && !this.modeBar.editing() && !this.settingsSearchTyping()) {
            this.minecraft.textInputManager().stopTextInput(this);
         } else {
            this.minecraft.textInputManager().startTextInput(this);
         }
      }
   }

   private void openContextMenu(double mouseX, double mouseY) {
      String worldId = this.currentVoxyWorldId();
      if (worldId != null) {
         this.pickSurfaceAt(mouseX, mouseY, surface -> {
            MapScreen.GroundPoint ground = surface == null && this.mapMode() ? this.mapPointAt(mouseX, mouseY) : null;
            if (ground != null) {
               // режим карт без загруженной поверхности: разметить клетку можно и над пустым местом
               this.contextZone = null;
               MapContextMenu.Item tile = this.mapMarkTile(ground.x, ground.z, worldId);
               this.contextMenu.open(mouseX, mouseY, Component.literal(Mth.floor(ground.x) + " / " + Mth.floor(ground.z)), List.of(tile), this.minecraft.font,
                  this.width, this.height);
            } else if (surface == null) {
               this.pickFailureUntilNanos = System.nanoTime() + 3000000000L;
            } else {
               int bx = surface.blockX();
               int by = surface.blockY() + 1;
               int bz = surface.blockZ();
               double wx = bx + 0.5;
               double wy = by;
               double wz = bz + 0.5;
               List<MapContextMenu.Item> items = new ArrayList<>();
               this.contextZone = null;
               if (this.mapMode()) {
                  items.add(this.mapMarkTile(wx, wz, worldId));
               }

               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.add_waypoint"), true, () -> this.beginAddWaypoint(wx, wy, wz)));
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.add_temporary"), true, () -> {
                  WaypointManager.Waypoint added = TemporaryWaypoints.place(worldId, wx, wy, wz);
                  if (added != null) {
                     this.selectedWaypointId = added.id();
                     this.selectedObjectId = waypointObjectId(added);
                     this.showTransientMessage(Component.translatable("message.voxymapaddon.waypoint.temporary_placed", new Object[]{bx, by, bz}));
                  }
               }));
               if (dev.aell.voxymapaddon.client.nav.Navigator.available() && !this.foreignView()) {
                  items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.route"), true, () -> {
                     this.startRoute(new dev.aell.voxymapaddon.client.nav.Navigator.Target(bx + " " + by + " " + bz, wx, wy, wz, worldId));
                  }));
                  if (dev.aell.voxymapaddon.client.nav.Navigator.active()) {
                     // one more stop at the end of the trip, planned from the last one
                     items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.route_add"), true, () -> {
                        var stop = new dev.aell.voxymapaddon.client.nav.Navigator.Target(bx + " " + by + " " + bz, wx, wy, wz, worldId);
                        if (dev.aell.voxymapaddon.client.nav.Navigator.addStop(this.minecraft, stop)) {
                           this.showTransientMessage(Component.translatable("screen.voxymapaddon.route.added", stop.name()));
                        }
                     }));
                     items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.route_stop"), true, () -> dev.aell.voxymapaddon.client.nav.Navigator.stop()));
                  }
               }
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.copy"), true, () -> {
                  this.minecraft.keyboardHandler.setClipboard(bx + " " + by + " " + bz);
                  this.showTransientMessage(Component.translatable("screen.voxymapaddon.context.copied", new Object[]{bx, by, bz}));
               }));
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.shape"), true, () -> this.shapes.open(bx, bz)));
               // map objects: settlements for now (rivers, streets, regions later)
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.add_object"), true,
                  () -> this.beginAddObject(wx, wy, wz)));
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.name_feature"), this.traceStatus == null,
                  () -> this.nameFeatureAt(wx, wz)));
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.wand"), true, () -> this.startWand(wx, wz)));
               items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.draw_region"), true, () -> this.drawRegion(wx, wy, wz)));
               dev.aell.voxymapaddon.client.objects.MapObject near = this.objectLayer.objectAt(mouseX, mouseY);
               if (near != null) {
                  items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.edit_object", near.name), true,
                     () -> this.beginEditObject(near)));
                  items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.delete_object", near.name), true, () -> {
                     dev.aell.voxymapaddon.client.objects.MapObjectStore.remove(near);
                     this.showTransientMessage(Component.translatable("screen.voxymapaddon.object.deleted", near.name));
                  }));
               }
               // телепорт — и в другое измерение своего мира (execute in); у другого мира сервера — нельзя, это другой сервер
               boolean otherWorld = this.foreignView() && this.viewedEntry.key().seedHash() != dev.aell.voxymapaddon.client.bobby.WorldKey.seedHash(this.minecraft.level);
               if (this.canTeleport() && !otherWorld) {
                  String dimension = this.foreignView() ? this.viewedDimension().toString() : null;
                  items.add(new MapContextMenu.Item(Component.translatable("screen.voxymapaddon.context.teleport"), true, () -> {
                     if (TeleportCommand.send(this.minecraft, bx, by, bz, dimension)) {
                        this.onClose();
                     }
                  }));
               }

               this.contextMenu.open(mouseX, mouseY, Component.literal(bx + " / " + by + " / " + bz), items, this.minecraft.font, this.width, this.height);
            }
         });
      }
   }

   private boolean canTeleport() {
      return this.minecraft != null && TeleportCommand.available(this.minecraft);
   }

   /** Маршрут к цели: сообщение, если Voxy нет или мира нет. */
   private void startRoute(dev.aell.voxymapaddon.client.nav.Navigator.Target target) {
      if (dev.aell.voxymapaddon.client.nav.Navigator.start(this.minecraft, target)) {
         this.showTransientMessage(Component.translatable("screen.voxymapaddon.route.started", target.name()));
      }
   }

   private void addWaypointAtCursor() {
      if (this.currentVoxyWorldId() != null) {
         this.pickSurfaceAt(this.lastZoomMouseX(), this.lastZoomMouseY(), surface -> {
            if (surface != null) {
               this.beginAddWaypoint(surface.blockX() + 0.5, surface.blockY() + 1.0, surface.blockZ() + 0.5);
            } else {
               this.pickFailureUntilNanos = System.nanoTime() + 3000000000L;
            }
         });
      }
   }

   private void moveWaypointFormTo(double mouseX, double mouseY) {
      if (this.waypointForm != null) {
         MapForm form = this.waypointForm;
         this.pickSurfaceAt(mouseX, mouseY, surface -> {
            if (this.waypointForm == form) {
               if (surface != null) {
                  form.moveTo(surface.blockX() + 0.5, surface.blockY() + 1.0, surface.blockZ() + 0.5);
               } else {
                  this.pickFailureUntilNanos = System.nanoTime() + 3000000000L;
               }
            }
         });
      }
   }

   private void beginEditSyncAddress(String worldId) {
      this.textInputKind = MapScreen.TextInputKind.SYNC_ADDRESS;
      this.nameInputBuffer.setLength(0);
      String current = WaypointSyncSettings.address(worldId);
      if (current != null) {
         this.nameInputBuffer.append(current);
      }
   }

   private void beginEditSyncPassword(String worldId) {
      this.textInputKind = MapScreen.TextInputKind.SYNC_PASSWORD;
      this.nameInputBuffer.setLength(0);
      String current = WaypointSyncSettings.password(worldId);
      if (current != null) {
         this.nameInputBuffer.append(current);
      }
   }

   private void beginGoto() {
      this.textInputKind = MapScreen.TextInputKind.GOTO;
      this.nameInputBuffer.setLength(0);
      this.nameInputBuffer.append(Mth.floor(this.viewCenterX)).append(' ').append(Mth.floor(this.viewCenterZ));
   }

   private boolean applyGoto(String value) {
      MapGoto.Target target = MapGoto.parse(value);
      if (target == null) {
         return false;
      } else {
         this.stopFollowing();
         this.viewCenterX = target.x() + 0.5;
         this.viewCenterZ = target.z() + 0.5;
         if (target.y() != null) {
            this.viewCenterY = target.y().intValue();
         }

         this.moveVelocityX = 0.0;
         this.moveVelocityZ = 0.0;
         this.syncWorldCamera();
         return true;
      }
   }

   private void cancelTextInput() {
      this.textInputKind = null;
      this.waypointToRename = null;
      this.nameInputBuffer.setLength(0);
   }

   private void confirmTextInput() {
      ui().click();
      String worldId = this.currentVoxyWorldId();
      String value = this.nameInputBuffer.toString().trim();
      if (this.textInputKind == MapScreen.TextInputKind.GOTO) {
         if (this.applyGoto(value)) {
            this.cancelTextInput();
         }
      } else if (this.textInputKind == MapScreen.TextInputKind.TELEPORT_COMMAND) {
         // команда телепорта не привязана к миру
         VoxyMapSettings.setServerTeleportCommand(value);
         this.cancelTextInput();
      } else if (this.textInputKind == MapScreen.TextInputKind.MAP_GRID_COLOR) {
         // неверный цвет — поле остаётся открытым, пока не исправят или не нажмут Esc
         if (VoxyMapSettings.setMapGridColor(value)) {
            this.cancelTextInput();
         }
      } else {
         if (worldId != null) {
            switch (this.textInputKind) {
               case SYNC_ADDRESS:
                  WaypointSyncSettings.setAddress(worldId, value);
                  break;
               case SYNC_PASSWORD:
                  WaypointSyncSettings.setPassword(worldId, value);
                  break;
               case RECEIVE_CODE:
                  String address = WaypointSyncSettings.address(worldId);
                  if (address != null && value.matches("[0-9]{6}")) {
                     MapShareClient.startReceiving(this.minecraft, address, value);
                  }
                  break;
               case RENAME_WAYPOINT:
                  if (this.waypointToRename != null && !value.isEmpty()) {
                     WaypointManager.Waypoint old = this.waypointToRename;
                     WaypointManager.update(worldId, old.id(), value, old.x(), old.y(), old.z(), old.color());
                     this.selectedWaypointId = old.id();
                     this.showTransientMessage(Component.literal("Метка переименована: " + value));
                  }
                  break;
               case GOTO:
               case TELEPORT_COMMAND:
               case MAP_GRID_COLOR:
                  break;
            }
         }

         this.cancelTextInput();
      }
   }

   private int textInputMaxLength() {
      return switch (this.textInputKind) {
         case SYNC_ADDRESS -> 128;
         case SYNC_PASSWORD -> 64;
         case TELEPORT_COMMAND -> dev.aell.voxymapaddon.client.map.TeleportCommand.MAX_LENGTH;
         case MAP_GRID_COLOR -> 9;
         case RECEIVE_CODE -> 6;
         case GOTO -> 40;
         case RENAME_WAYPOINT -> 40;
      };
   }

   private boolean blockedFromEditing(String worldId, WaypointManager.Waypoint waypoint) {
      if (!this.blockedFromEditingSilently(worldId, waypoint)) {
         return false;
      } else {
         if (this.minecraft.player != null) {
            this.minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.waypoint.read_only"));
         }

         return true;
      }
   }

   private boolean blockedFromEditingSilently(String worldId, WaypointManager.Waypoint waypoint) {
      return worldId != null && waypoint.shared() && WaypointSyncSettings.password(worldId) == null;
   }

   private void drawTextInputOverlay(GuiGraphicsExtractor g) {
      if (this.textInputKind != null) {
         String titleKey = switch (this.textInputKind) {
            case SYNC_ADDRESS -> "screen.voxymapaddon.sync.address_title";
            case SYNC_PASSWORD -> "screen.voxymapaddon.sync.password_title";
            case TELEPORT_COMMAND -> "screen.voxymapaddon.settings.teleportcommand";
            case MAP_GRID_COLOR -> "screen.voxymapaddon.settings.mapgrid.color";
            case RECEIVE_CODE -> "screen.voxymapaddon.mapshare.receive_code_title";
            case GOTO -> "screen.voxymapaddon.goto.title";
            case RENAME_WAYPOINT -> "screen.voxymapaddon.waypoint.rename_title";
         };
         String title = Component.translatable(titleKey).getString();
         String text = this.textInputKind == MapScreen.TextInputKind.SYNC_PASSWORD
            ? "*".repeat(this.nameInputBuffer.length())
            : this.nameInputBuffer.toString();
         int boxW = Math.min(320, this.width - 24);
         int boxH = 54;
         int boxX = this.width / 2 - boxW / 2;
         int boxY = 16;
         this.drawGlassPanel(g, boxX, boxY, boxW, boxH, 0, 0);
         g.text(this.minecraft.font, title, boxX + 10, boxY + 6, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
         int fieldX = boxX + 10;
         int fieldY = boxY + 20;
         int fieldW = boxW - 20;
         int fieldH = 18;
         if (ui().vanilla()) {
            ui().field(g, fieldX, fieldY, fieldW, fieldH, 1.0F, 1.0F);
         } else {
            dev.aell.voxymapaddon.client.ui.Shape.fill(g, fieldX, fieldY, fieldW, fieldH, dev.aell.voxymapaddon.client.ui.Ui.R_CTRL, dev.aell.voxymapaddon.client.ui.Ui.ROW_DEEP);
            dev.aell.voxymapaddon.client.ui.Shape.stroke(g, fieldX, fieldY, fieldW, fieldH, dev.aell.voxymapaddon.client.ui.Ui.R_CTRL, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.ACCENT);
         }

         g.text(this.minecraft.font, text, fieldX + 5, fieldY + 5, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
         this.minecraft.textInputManager().setTextInputArea(fieldX, fieldY, fieldX + fieldW, fieldY + fieldH);
         if (System.nanoTime() / 500000000L % 2L == 0L) {
            int caretX = fieldX + 5 + this.minecraft.font.width(text);
            g.fill(caretX, fieldY + 3, caretX + 1, fieldY + fieldH - 3, ui().vanilla() ? 0xFFFFFFFF : dev.aell.voxymapaddon.client.ui.Ui.ACCENT);
         }

         String hint = Component.translatable(this.textInputKind == MapScreen.TextInputKind.GOTO ? "screen.voxymapaddon.goto.hint" : "screen.voxymapaddon.waypoint.hint")
            .getString();
         g.text(this.minecraft.font, hint, boxX + 10, boxY + boxH - 12, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.FAINT));
      }
   }

   private boolean drawDashedLine(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
      double[] clipped = this.clipLineToViewport(x1, y1, x2, y2);
      if (clipped == null) {
         return false;
      } else {
         double dx = clipped[2] - clipped[0];
         double dy = clipped[3] - clipped[1];
         double length = Math.hypot(dx, dy);
         if (length < 1.0) {
            return false;
         } else {
            // штрихи по 6 пикселей через 6 — каждый одним повёрнутым прямоугольником
            g.pose().pushMatrix();
            g.pose().translate((float)clipped[0], (float)clipped[1]);
            g.pose().rotate((float)Math.atan2(dy, dx));
            for (int from = 0; from < length; from += 12) {
               g.fill(from, -1, (int)Math.min(length, from + 6), 1, color);
            }

            g.pose().popMatrix();
            return true;
         }
      }
   }

   private double[] clipLineToViewport(double x1, double y1, double x2, double y2) {
      return MapProjection.clipLine(x1, y1, x2, y2, this.width, this.height);
   }

   private void drawPlayerMarkers(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      this.lastPlayerClusters = List.of();
      if (this.markersVisible() && !this.playerMarkers.isEmpty()) {
         List<MapScreen.ProjectedPlayerMarker> projected = new ArrayList<>();

         float partial = this.minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
         boolean radar = ServerRules.radarAllowed();
         for (MapScreen.PlayerMarker rawMarker : this.playerMarkers) {
            if (!radar && !rawMarker.local) {
               continue;
            }

            // загруженные игроки — по сглаженной позиции и углу поворота головы кадра
            Player entity = rawMarker.remote || rawMarker.uuid == null || this.minecraft.level == null
               ? null
               : this.minecraft.level.getPlayerByUUID(rawMarker.uuid);
            net.minecraft.world.phys.Vec3 at = entity == null ? null : entity.getPosition(partial);
            float yaw = entity != null ? Mth.rotLerp(partial, entity.yHeadRotO, entity.getYHeadRot()) : rawMarker.yawDegrees;
            MapScreen.PlayerMarker marker = at != null
               ? new MapScreen.PlayerMarker(rawMarker.name, at.x, at.y, at.z, rawMarker.local, rawMarker.remote, rawMarker.uuid, yaw)
               : rawMarker;
            MapScreen.ScreenPoint point = marker.local && this.isViewCenteredOn(marker)
               ? new MapScreen.ScreenPoint(this.width / 2, this.height / 2, this.width / 2.0F, this.height / 2.0F)
               : this.projectToScreen(marker.x, marker.y, marker.z);
            if (point != null && point.x >= 8 && point.x < this.width - 8 && point.y >= 16 && point.y < this.height - 8) {
               projected.add(new MapScreen.ProjectedPlayerMarker(marker, point));
            }
         }

         projected.sort(
            Comparator.<MapScreen.ProjectedPlayerMarker, Boolean>comparing(entry -> !entry.marker.local)
               .thenComparing(entry -> entry.marker.remote)
               .thenComparing(entry -> entry.marker.name, String.CASE_INSENSITIVE_ORDER)
               .thenComparing(entry -> entry.marker.uuid == null ? "" : entry.marker.uuid.toString())
         );
         List<MapScreen.PlayerMarkerCluster> clusters = this.clusterPlayerMarkers(projected);
         this.lastPlayerClusters = clusters;
         MapScreen.PlayerMarkerCluster hovered = null;
         double hoveredDistance = Double.POSITIVE_INFINITY;
         double hoverRadius = 12.0 * VoxyMapSettings.mapMarkerScale().factor();

         for (MapScreen.PlayerMarkerCluster cluster : clusters) {
            double distance = this.clusterHoverDistance(cluster, mouseX, mouseY);
            if (clusterKey(cluster).equals(this.hoveredPlayerClusterKey) && this.expandedPlayerClusterBounds(cluster).contains((double)mouseX, (double)mouseY)) {
               distance = 0.0;
            }

            if (distance <= hoverRadius && distance < hoveredDistance) {
               hovered = cluster;
               hoveredDistance = distance;
            }
         }

         this.hoveredPlayerClusterKey = hovered == null ? null : clusterKey(hovered);

         for (MapScreen.PlayerMarkerCluster cluster : clusters) {
            if (cluster != hovered) {
               this.drawPlayerMarkerCluster(g, cluster, projected, false);
            }
         }

         if (hovered != null) {
            this.drawPlayerMarkerCluster(g, hovered, projected, true);
         }
      }
   }

   private List<MapScreen.PlayerMarkerCluster> clusterPlayerMarkers(List<MapScreen.ProjectedPlayerMarker> projected) {
      List<PlayerMarkerClusterer.Marker> inputs = projected.stream()
         .map(entry -> new PlayerMarkerClusterer.Marker(entry.point.x, entry.point.y, this.playerLabelWidth(entry.marker)))
         .toList();
      return PlayerMarkerClusterer.cluster(inputs, 42, 24, 8)
         .stream()
         .map(
            cluster -> new MapScreen.PlayerMarkerCluster(
               cluster.memberIndexes().stream().map(projected::get).toList(), new MapScreen.ScreenPoint(cluster.anchorX(), cluster.anchorY())
            )
         )
         .toList();
   }

   private int playerLabelWidth(MapScreen.PlayerMarker marker) {
      String label = this.playerLabel(marker);
      return this.minecraft.font.width(label) + 8 + (this.resolveCachedSkin(marker.uuid) == null ? 0 : 13);
   }

   private double clusterHoverDistance(MapScreen.PlayerMarkerCluster cluster, int mouseX, int mouseY) {
      if (cluster.members.size() > 1 && this.collapsedPlayerClusterBounds(cluster).contains((double)mouseX, (double)mouseY)) {
         return 0.0;
      } else {
         double nearest = Math.hypot(cluster.anchor.x - mouseX, cluster.anchor.y - mouseY);

         for (MapScreen.ProjectedPlayerMarker member : cluster.members) {
            nearest = Math.min(nearest, Math.hypot(member.point.x - mouseX, member.point.y - mouseY));
         }

         return nearest;
      }
   }

   private void drawPlayerMarkerCluster(
      GuiGraphicsExtractor g, MapScreen.PlayerMarkerCluster cluster, List<MapScreen.ProjectedPlayerMarker> projected, boolean hovered
   ) {
      if (cluster.members.size() == 1) {
         this.drawPlayerMarker(g, cluster.members.getFirst(), projected, hovered, true);
      } else {
         for (MapScreen.ProjectedPlayerMarker member : cluster.members) {
            this.drawPlayerMarker(g, member, projected, false, false);
         }

         this.drawCollapsedPlayerClusterLabel(g, cluster, hovered);
         if (hovered) {
            this.drawExpandedPlayerCluster(g, cluster);
         }
      }
   }

   private void drawCollapsedPlayerClusterLabel(GuiGraphicsExtractor g, MapScreen.PlayerMarkerCluster cluster, boolean hovered) {
      boolean tabDown = dev.aell.voxymapaddon.client.map.MinimapHeads.isTabDown(this.minecraft);
      boolean showName = VoxyMapSettings.playerNamesMode().shown(tabDown, hovered);
      boolean showAvatar = VoxyMapSettings.playerAvatarsMode().shown(tabDown, hovered);
      if (!showName && !showAvatar) {
         return;
      }

      MapScreen.PlayerMarker representative = cluster.members.getFirst().marker;
      String label = showName ? this.playerLabel(representative) + " +" + (cluster.members.size() - 1) : "+" + cluster.members.size();
      Identifier skin = showAvatar ? this.resolveCachedSkin(representative.uuid) : null;
      int headGap = skin == null ? 0 : 13;
      int labelWidth = this.minecraft.font.width(label) + 8 + headGap;
      int labelX = ClusterLayout.clampOrigin(cluster.anchor.x - labelWidth / 2, labelWidth, this.width, 3);
      int labelY = cluster.anchor.y - markerRadius(representative) - 15;
      int color = representative.local ? tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.ACCENT) : (representative.remote ? dev.aell.voxymapaddon.client.ui.Ui.WARN : -40236);
      this.pill(g, labelX, labelY, labelWidth, hovered, color);
      if (skin != null) {
         PlayerHeadIcon.draw(g, skin, labelX + 3, labelY, 10);
      }

      g.text(this.minecraft.font, label, labelX + 4 + headGap, labelY + 2, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
   }

   private void drawExpandedPlayerCluster(GuiGraphicsExtractor g, MapScreen.PlayerMarkerCluster cluster) {
      int visibleRows = Math.min(cluster.members.size(), 18);
      boolean truncated = visibleRows < cluster.members.size();
      MapScreen.ScreenRect bounds = this.expandedPlayerClusterBounds(cluster);
      if (ui().vanilla()) {
         ui().popup(g, bounds.x, bounds.y, bounds.width, bounds.height, 1.0F);
      } else {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, bounds.x, bounds.y, bounds.width, bounds.height, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, bounds.x, bounds.y, bounds.width, bounds.height, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE);
         g.fill(bounds.x + 2, bounds.y + 2, bounds.x + 4, bounds.bottom() - 2, dev.aell.voxymapaddon.client.ui.Ui.ACCENT);
      }

      for (int i = 0; i < visibleRows; i++) {
         MapScreen.PlayerMarker marker = cluster.members.get(i).marker;
         int rowY = bounds.y + 2 + i * 12;
         Identifier skin = this.resolveCachedSkin(marker.uuid);
         if (skin != null) {
            PlayerHeadIcon.draw(g, skin, bounds.x + 6, rowY, 10);
         }

         g.text(this.minecraft.font, this.playerLabel(marker), bounds.x + (skin == null ? 6 : 19), rowY + 2, marker.local ? tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.ACCENT) : tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
      }

      if (truncated) {
         g.text(this.minecraft.font, "… +" + (cluster.members.size() - visibleRows), bounds.x + 6, bounds.y + 2 + visibleRows * 12, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.FAINT));
      }
   }

   private MapScreen.ScreenRect collapsedPlayerClusterBounds(MapScreen.PlayerMarkerCluster cluster) {
      MapScreen.PlayerMarker representative = cluster.members.getFirst().marker;
      String label = this.playerLabel(representative) + " +" + (cluster.members.size() - 1);
      int headGap = this.resolveCachedSkin(representative.uuid) == null ? 0 : 13;
      int labelWidth = this.minecraft.font.width(label) + 8 + headGap;
      int labelX = ClusterLayout.clampOrigin(cluster.anchor.x - labelWidth / 2, labelWidth, this.width, 3);
      int labelY = cluster.anchor.y - markerRadius(representative) - 15;
      return new MapScreen.ScreenRect(labelX, labelY, labelWidth, 11);
   }

   private MapScreen.ScreenRect expandedPlayerClusterBounds(MapScreen.PlayerMarkerCluster cluster) {
      int visibleRows = Math.min(cluster.members.size(), 18);
      boolean truncated = visibleRows < cluster.members.size();
      int panelWidth = 0;

      for (int i = 0; i < visibleRows; i++) {
         panelWidth = Math.max(panelWidth, this.minecraft.font.width(this.playerLabel(cluster.members.get(i).marker)) + 21);
      }

      if (truncated) {
         panelWidth = Math.max(panelWidth, this.minecraft.font.width("… +" + (cluster.members.size() - visibleRows)) + 8);
      }

      panelWidth = Math.max(panelWidth, 56);
      int rows = visibleRows + (truncated ? 1 : 0);
      int panelHeight = rows * 12 + 4;
      int panelX = ClusterLayout.clampOrigin(cluster.anchor.x - panelWidth / 2, panelWidth, this.width, 3);
      int panelY = ClusterLayout.clampOrigin(cluster.anchor.y + 12, panelHeight, this.height, 3);
      return new MapScreen.ScreenRect(panelX, panelY, panelWidth, panelHeight);
   }

   private static String clusterKey(MapScreen.PlayerMarkerCluster cluster) {
      StringBuilder key = new StringBuilder();

      for (MapScreen.ProjectedPlayerMarker member : cluster.members) {
         key.append(member.marker.uuid == null ? member.marker.name : member.marker.uuid).append('\n');
      }

      return key.toString();
   }

   private String playerLabel(MapScreen.PlayerMarker marker) {
      return marker.local ? Component.translatable("overlay.voxymapaddon.player").getString() + ": " + marker.name : marker.name;
   }

   private static int markerRadius(MapScreen.PlayerMarker marker) {
      return Math.max(4, Math.round((marker.local ? 8 : 6) * VoxyMapSettings.mapMarkerScale().factor()));
   }

   private double[] playerScreenDirection(MapScreen.PlayerMarker marker) {
      if (!Float.isFinite(marker.yawDegrees)) {
         return null;
      }

      if (this.mode2D) {
         double rad = Math.toRadians(marker.yawDegrees + 180.0);
         return new double[]{Math.sin(rad), -Math.cos(rad)};
      }

      MapScreen.ScreenPoint base = this.projectToScreen(marker.x, marker.y, marker.z);
      MapScreen.ScreenPoint ahead = this.projectViewConePoint(marker, marker.yawDegrees, Math.max(2.0, this.blocksPerPixel * 18.0));
      if (base != null && ahead != null) {
         double dx = ahead.fx - base.fx;
         double dy = ahead.fy - base.fy;
         double len = Math.hypot(dx, dy);
         if (len > 1.0E-3) {
            return new double[]{dx / len, dy / len};
         }
      }

      double rad = Math.toRadians(marker.yawDegrees + 180.0) + this.northAngle();
      return new double[]{Math.sin(rad), -Math.cos(rad)};
   }

   private void drawPlayerMarker(
      GuiGraphicsExtractor g, MapScreen.ProjectedPlayerMarker entry, List<MapScreen.ProjectedPlayerMarker> projected, boolean hovered, boolean showLabel
   ) {
      MapScreen.PlayerMarker marker = entry.marker;
      MapScreen.ScreenPoint point = entry.point;
      float markerScale = VoxyMapSettings.mapMarkerScale().factor();
      int radius = markerRadius(marker);
      int outline = PlayerHeadPalette.playerOutline(this.minecraft, marker.uuid, marker.name, marker.local);
      int color = PlayerHeadPalette.playerAccent(this.minecraft, marker.uuid, marker.name, marker.local);
      // луч зрения: настройка «у всех / только свой / только у других / нигде»
      VoxyMapSettings.ViewCones cones = VoxyMapSettings.viewCones();
      boolean showCone = marker.local ? cones.self() : cones.others();
      if (marker.local && showCone) {
         this.drawLocalViewDirection(g, marker, point);
      }

      if (showCone && marker.isActivePlayer()) {
         double nearest = this.nearestActiveMarkerDistance(entry, projected);
         if (!hovered && !(nearest >= 52.0)) {
            this.drawPlayerDirectionTick(g, marker, point, dev.aell.voxymapaddon.client.compat.Clamp.clamp(nearest * 0.28, 6.0, 11.0));
         } else {
            this.drawPlayerViewCone(g, marker, point);
         }
      }

      boolean allow3dPlayers = VoxyMapSettings.map3dEntities().players();
      Player shownEntity = !marker.remote && !this.mode2D && allow3dPlayers && marker.uuid != null && this.minecraft.level != null
         ? this.minecraft.level.getPlayerByUUID(marker.uuid) : null;
      double modelPixels = shownEntity == null ? 0.0
         : dev.aell.voxymapaddon.client.map.MapPlayerScale.pixels(shownEntity.getX(), shownEntity.getY(), shownEntity.getZ());
      boolean modelShown = modelPixels >= dev.aell.voxymapaddon.client.map.MapPlayerScale.MIN_PIXELS;

      boolean tabDown = dev.aell.voxymapaddon.client.map.MinimapHeads.isTabDown(this.minecraft);
      VoxyMapSettings.PlayerArrowMode arrowMode = VoxyMapSettings.playerArrowMode();
      boolean showAvatar = VoxyMapSettings.playerAvatarsMode().shown(tabDown, hovered);
      boolean showName = showLabel && VoxyMapSettings.playerNamesMode().shown(tabDown, hovered);
      Identifier skin = (showAvatar || arrowMode != VoxyMapSettings.PlayerArrowMode.ARROW) ? this.resolveCachedSkin(marker.uuid) : null;

      double[] dir = this.playerScreenDirection(marker);
      // стрелка направления — только у себя; остальные игроки — голова с обводкой цвета скина
      Identifier otherSkin = !marker.local ? this.resolveCachedSkin(marker.uuid) : null;
      int otherHeadSz = Math.max(8, Math.round(10 * markerScale));
      if (!marker.local) {
         if (!modelShown) {
            int headOutline = PlayerHeadPalette.playerHeadOutline(this.minecraft, marker.uuid, marker.name, false);
            if (otherSkin != null) {
               g.fill(point.x - otherHeadSz / 2 - 1, point.y - otherHeadSz / 2 - 1, point.x + (otherHeadSz + 1) / 2 + 1, point.y + (otherHeadSz + 1) / 2 + 1, headOutline);
               PlayerHeadIcon.draw(g, otherSkin, point.x - otherHeadSz / 2, point.y - otherHeadSz / 2, otherHeadSz);
            } else {
               drawDiamond(g, point.x, point.y, radius + 2, headOutline);
               drawDiamond(g, point.x, point.y, radius, color);
            }
         }
      } else if (dir != null) {
         float arrowSize = 7.2F * markerScale;
         if (modelShown && arrowMode == VoxyMapSettings.PlayerArrowMode.HEAD) {
            // the 3D model already stands there
         } else if (arrowMode == VoxyMapSettings.PlayerArrowMode.HEAD) {
            // "Avatar" is just the head: no direction arrow beside it (was drawn next to the head, and on its own
            // whenever the skin was not resolved yet)
            if (skin != null) {
               int headSz = Math.max(8, Math.round(10 * markerScale));
               g.fill(point.x - headSz / 2 - 1, point.y - headSz / 2 - 1, point.x + (headSz + 1) / 2 + 1, point.y + (headSz + 1) / 2 + 1, outline);
               PlayerHeadIcon.draw(g, skin, point.x - headSz / 2, point.y - headSz / 2, headSz);
            } else {
               drawDiamond(g, point.x, point.y, radius + 2, outline);
               drawDiamond(g, point.x, point.y, radius, color);
            }
         } else if (!modelShown && arrowMode == VoxyMapSettings.PlayerArrowMode.ARROW_AND_HEAD && skin != null) {
            int headSz = Math.max(8, Math.round(9 * markerScale));
            float off = headSz * 0.6F + 3.2F;
            dev.aell.voxymapaddon.client.map.MinimapRenderer.drawDirectionalArrow(
               g, point.fx + (float)(dir[0] * off), point.fy + (float)(dir[1] * off), dir[0], dir[1], arrowSize * 0.85F, color, outline
            );
            g.fill(point.x - headSz / 2 - 1, point.y - headSz / 2 - 1, point.x + (headSz + 1) / 2 + 1, point.y + (headSz + 1) / 2 + 1, outline);
            PlayerHeadIcon.draw(g, skin, point.x - headSz / 2, point.y - headSz / 2, headSz);
         } else {
            dev.aell.voxymapaddon.client.map.MinimapRenderer.drawDirectionalArrow(g, point.fx, point.fy, dir[0], dir[1], arrowSize, color, outline);
         }
      } else if (!modelShown) {
         drawDiamond(g, point.x, point.y, radius + 2, outline);
         drawDiamond(g, point.x, point.y, radius, color);
         g.fill(point.x - 1, point.y - 1, point.x + 2, point.y + 2, -1);
      }

      boolean inlineHead = marker.local && showAvatar && skin != null && (modelShown || arrowMode == VoxyMapSettings.PlayerArrowMode.ARROW || dir == null);
      int labelY = modelShown ? point.y - (int)Math.ceil(modelPixels) - 14 : marker.local ? point.y - radius - 15 : point.y - otherHeadSz / 2 - 16;
      if (showName) {
         String label = this.playerLabel(marker);
         int headSize = 10;
         int headGap = inlineHead ? headSize + 3 : 0;
         int labelWidth = this.minecraft.font.width(label) + 8 + headGap;
         int labelX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(point.x - labelWidth / 2, 3, Math.max(3, this.width - labelWidth - 3));
         this.pill(g, labelX, labelY, labelWidth, hovered, color);
         if (inlineHead) {
            PlayerHeadIcon.draw(g, skin, labelX + 3, labelY + 1, headSize);
         }

         g.text(this.minecraft.font, label, labelX + 4 + headGap, labelY + 2, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
      } else if (showLabel && inlineHead) {
         int headSize = 10;
         int boxW = headSize + 4;
         int boxX = dev.aell.voxymapaddon.client.compat.Clamp.clamp(point.x - boxW / 2, 3, Math.max(3, this.width - boxW - 3));
         this.pill(g, boxX, labelY, boxW, hovered, color);
         PlayerHeadIcon.draw(g, skin, boxX + 2, labelY + 1, headSize);
      }
   }

   private Identifier resolveCachedSkin(UUID uuid) {
      if (uuid == null) {
         return null;
      } else {
         Identifier cached = this.skinTextureCache.get(uuid);
         if (cached != null) {
            return cached;
         } else {
            long now = System.nanoTime();
            Long retryAt = this.missingSkinRetryNanos.get(uuid);
            if (retryAt != null && now < retryAt) {
               return null;
            } else {
               Identifier resolved = PlayerHeadIcon.resolveSkinTexture(this.minecraft, uuid);
               if (resolved != null) {
                  this.skinTextureCache.put(uuid, resolved);
                  this.missingSkinRetryNanos.remove(uuid);
               } else {
                  this.missingSkinRetryNanos.put(uuid, now + 5000000000L);
               }

               return resolved;
            }
         }
      }
   }

   private double nearestActiveMarkerDistance(MapScreen.ProjectedPlayerMarker source, List<MapScreen.ProjectedPlayerMarker> projected) {
      double nearest = Double.POSITIVE_INFINITY;

      for (MapScreen.ProjectedPlayerMarker other : projected) {
         if (other != source && other.marker.isActivePlayer()) {
            double distance = Math.hypot(other.point.x - source.point.x, other.point.y - source.point.y);
            if (distance < nearest) {
               nearest = distance;
               if (distance <= 21.428571428571427) {
                  break;
               }
            }
         }
      }

      return nearest;
   }

   private void drawPlayerViewCone(GuiGraphicsExtractor g, MapScreen.PlayerMarker marker, MapScreen.ScreenPoint origin) {
      double worldLength = dev.aell.voxymapaddon.client.compat.Clamp.clamp(this.blocksPerPixel * 34.0, 12.0, 96.0);
      MapScreen.ScreenPoint left = this.projectViewConePoint(marker, marker.yawDegrees - 32.0, worldLength);
      MapScreen.ScreenPoint right = this.projectViewConePoint(marker, marker.yawDegrees + 32.0, worldLength);
      MapScreen.ScreenPoint lookPoint = this.projectViewConePoint(marker, marker.yawDegrees, worldLength);
      if (left != null && right != null) {
         this.drawSolidLine(g, origin.x, origin.y, left.x, left.y, 1728013012);
         this.drawSolidLine(g, left.x, left.y, right.x, right.y, 1157587668);
         this.drawSolidLine(g, right.x, right.y, origin.x, origin.y, 1728013012);
      }

      if (lookPoint != null) {
         this.drawSolidLine(g, origin.x, origin.y, lookPoint.x, lookPoint.y, -1426082836);
      }
   }

   private void drawLocalViewDirection(GuiGraphicsExtractor g, MapScreen.PlayerMarker marker, MapScreen.ScreenPoint origin) {
      if (Float.isFinite(marker.yawDegrees)) {
         double halfAngle = this.localViewHalfAngleDegrees();
         double worldLength = dev.aell.voxymapaddon.client.compat.Clamp.clamp(this.blocksPerPixel * 90.0, 16.0, 192.0);
         MapScreen.ScreenPoint left = this.projectViewConePoint(marker, marker.yawDegrees - halfAngle, worldLength);
         MapScreen.ScreenPoint right = this.projectViewConePoint(marker, marker.yawDegrees + halfAngle, worldLength);
         MapScreen.ScreenPoint ahead = this.projectViewConePoint(marker, marker.yawDegrees, worldLength);
         if (left != null && right != null) {
            for (double t = 0.15; t <= 0.85; t += 0.15) {
               int mx = (int)Math.round(left.x * (1.0 - t) + right.x * t);
               int my = (int)Math.round(left.y * (1.0 - t) + right.y * t);
               this.drawSolidLine(g, origin.x, origin.y, mx, my, 0x184FA3FF);
            }
            this.drawSolidLine(g, origin.x, origin.y, left.x, left.y, -1722423297);
            this.drawSolidLine(g, origin.x, origin.y, right.x, right.y, -1722423297);
            this.drawSolidLine(g, left.x, left.y, right.x, right.y, 1716905983);
         }

         if (ahead != null) {
            this.drawSolidLine(g, origin.x, origin.y, ahead.x, ahead.y, -7540481);
            this.drawArrowHead(g, origin, ahead, 8, -7540481);
         }
      }
   }

   private double localViewHalfAngleDegrees() {
      double verticalFov = this.minecraft != null ? ((Integer)this.minecraft.options.fov().get()).intValue() : 70.0;
      double aspect = this.height > 0 ? (double)this.width / this.height : 1.7777777777777777;
      double half = Math.toDegrees(Math.atan(Math.tan(Math.toRadians(verticalFov) * 0.5) * aspect));
      return dev.aell.voxymapaddon.client.compat.Clamp.clamp(half, 20.0, 75.0);
   }

   private void drawArrowHead(GuiGraphicsExtractor g, MapScreen.ScreenPoint from, MapScreen.ScreenPoint tip, int size, int color) {
      double dx = tip.x - from.x;
      double dy = tip.y - from.y;
      double length = Math.hypot(dx, dy);
      if (!(length < 4.0)) {
         dx /= length;
         dy /= length;

         for (int side = -1; side <= 1; side += 2) {
            double cos = Math.cos(Math.toRadians(150.0));
            double sin = Math.sin(Math.toRadians(150.0)) * side;
            double wx = dx * cos - dy * sin;
            double wy = dx * sin + dy * cos;
            this.drawSolidLine(g, tip.x, tip.y, (int)Math.round(tip.x + wx * size), (int)Math.round(tip.y + wy * size), color);
         }
      }
   }

   private void drawPlayerDirectionTick(GuiGraphicsExtractor g, MapScreen.PlayerMarker marker, MapScreen.ScreenPoint origin, double screenLength) {
      MapScreen.ScreenPoint farPoint = this.projectViewConePoint(marker, marker.yawDegrees, dev.aell.voxymapaddon.client.compat.Clamp.clamp(this.blocksPerPixel * 34.0, 12.0, 96.0));
      if (farPoint != null) {
         double dx = farPoint.x - origin.x;
         double dy = farPoint.y - origin.y;
         double length = Math.hypot(dx, dy);
         if (length > 0.5) {
            this.drawSolidLine(
               g,
               origin.x,
               origin.y,
               (int)Math.round(origin.x + dx / length * screenLength),
               (int)Math.round(origin.y + dy / length * screenLength),
               -1140870164
            );
         }
      }
   }

   /** Линия одним повёрнутым прямоугольником (раньше — по элементу на каждый пиксель). */
   private void drawSolidLine(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
      if (x1 == x2 && y1 == y2) {
         g.fill(x1, y1, x1 + 1, y1 + 1, color);
      } else {
         this.drawSegment(g, x1, y1, x2, y2, color);
      }
   }

   private MapScreen.ScreenPoint projectViewConePoint(MapScreen.PlayerMarker marker, double yawDegrees, double length) {
      return this.projectToScreen(
         marker.x + PlayerViewConeGeometry.directionX(yawDegrees) * length, marker.y, marker.z + PlayerViewConeGeometry.directionZ(yawDegrees) * length
      );
   }

   private boolean isViewCenteredOn(MapScreen.PlayerMarker marker) {
      return Math.abs(marker.x - this.viewCenterX) < 0.5 && Math.abs(marker.y - this.viewCenterY) < 2.0 && Math.abs(marker.z - this.viewCenterZ) < 0.5;
   }

   private MapScreen.ScreenPoint projectToScreen(double worldX, double worldY, double worldZ) {
      if (this.mode2D) {
         double sx = this.width / 2.0 + (worldX - this.viewCenterX) / this.blocksPerPixel;
         double sy = this.height / 2.0 + (worldZ - this.viewCenterZ) / this.blocksPerPixel;
         return new MapScreen.ScreenPoint((int)Math.round(sx), (int)Math.round(sy), (float)sx, (float)sy);
      }

      MapProjection.Point point = MapProjection.project(
         worldX,
         worldY,
         worldZ,
         VoxyMapCameraController.cameraX(),
         VoxyMapCameraController.cameraY(),
         VoxyMapCameraController.cameraZ(),
         this.camForwardX,
         this.camForwardY,
         this.camForwardZ,
         this.camRightX,
         this.camRightZ,
         this.camUpX,
         this.camUpY,
         this.camUpZ,
         this.camTanX,
         this.camTanY,
         this.width,
         this.height
      );
      return point == null ? null : new MapScreen.ScreenPoint(point.x(), point.y(), point.fx(), point.fy());
   }

   private static void drawDiamond(GuiGraphicsExtractor g, int centerX, int centerY, int radius, int color) {
      for (int row = -radius; row <= radius; row++) {
         int halfWidth = radius - Math.abs(row);
         g.fill(centerX - halfWidth, centerY + row, centerX + halfWidth + 1, centerY + row + 1, color);
      }
   }

   private void centerOnPlayer() {
      this.viewCenterX = this.minecraft.player.getX();
      this.viewCenterY = this.minecraft.player.getY();
      this.viewCenterZ = this.minecraft.player.getZ();
      this.moveVelocityX = 0.0;
      this.moveVelocityZ = 0.0;
   }

   private void flatButton(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean hovered, boolean active) {
      if (ui().vanilla()) {
         ui().selectedButton(g, this.minecraft.font, x, y, w, h, label, hovered ? 1.0F : 0.0F, active, true, 1.0F);
         return;
      }

      this.drawGlassPanel(g, x, y, w, h, 0, 0);
      if (hovered || active) {
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, w, h, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, active ? dev.aell.voxymapaddon.client.ui.Ui.withAlpha(dev.aell.voxymapaddon.client.ui.Ui.ACCENT, 0.22F) : dev.aell.voxymapaddon.client.ui.Ui.ROW_HOVER);
      }

      int tw = this.minecraft.font.width(label);
      g.text(this.minecraft.font, label, x + (w - tw) / 2, y + (h - 8) / 2, active ? dev.aell.voxymapaddon.client.ui.Ui.TEXT : (hovered ? dev.aell.voxymapaddon.client.ui.Ui.TEXT : dev.aell.voxymapaddon.client.ui.Ui.TEXT_2));
   }

   private boolean isInsideWorldsButton(double mouseX, double mouseY) {
      return this.worldsButtonW > 0
         && mouseX >= this.worldsButtonX
         && mouseX <= this.worldsButtonX + this.worldsButtonW
         && mouseY >= this.worldsButtonY
         && mouseY <= this.worldsButtonY + this.worldsButtonH;
   }

   private void openWebMap() {
      if (this.minecraft.level != null) {
         net.minecraft.client.gui.screens.Screen worlds = ServerMapIntegration.get().worldsScreen(
            this.minecraft, this.minecraft.level.dimension().identifier().toString(), this.viewCenterX, this.viewCenterZ, this.blocksPerPixel
         );
         if (worlds != null) {
            MinecraftCompat.showScreen(this.minecraft, worlds);
         }
      }
   }

   /**
    * Мир меток на карте: показанное измерение (у чужого — идентификатор Voxy считается так же, как у самого Voxy:
    * сид + ключ измерения).
    */
   private String currentVoxyWorldId() {
      if (this.foreignView()) {
         dev.aell.voxymapaddon.client.bobby.WorldKey key = this.viewedEntry.key();
         return new dev.aell.voxymapaddon.client.bobby.WorldId(
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, key.dimension()), key.seedHash()
         ).getWorldId();
      }

      return this.liveVoxyWorldId();
   }

   /** Мир, где сейчас игрок (игроки сервера, флаги, синхронизация меток). */
   private String liveVoxyWorldId() {
      if (this.minecraft != null && this.minecraft.level != null) {
         dev.aell.voxymapaddon.client.bobby.WorldId identifier = dev.aell.voxymapaddon.client.bobby.WorldId.of(this.minecraft.level);
         return identifier == null ? null : identifier.getWorldId();
      } else {
         return null;
      }
   }


   /** Кнопка Xaero теперь значок в ряду {@link MapToolbar}: до его отрисовки сбрасываем прежние границы. */
   private void drawXaeroButton(GuiGraphicsExtractor g, int mouseX, int mouseY, int slide, int topX, int topY, int topW, int topH) {
      this.xaeroButtonX = -1;
      this.xaeroButtonY = -1;
      this.xaeroButtonW = 0;
      this.xaeroButtonH = 0;
   }

   /** Границы кнопок для щелчков и перехода в Xaero берутся из ряда значков. */
   private void syncToolbarRects() {
      dev.aell.voxymapaddon.client.ui.MapToolbar.Button[] all = dev.aell.voxymapaddon.client.ui.MapToolbar.Button.values();
      int size = dev.aell.voxymapaddon.client.ui.MapToolbar.SIZE;
      this.settingsButtonX = this.toolbar.x(all[0]);
      this.settingsButtonY = this.toolbar.y(all[0]);
      this.settingsButtonW = size;
      this.settingsButtonH = size;
      boolean worlds = this.toolbar.shown(all[1]);
      this.worldsButtonX = this.toolbar.x(all[1]);
      this.worldsButtonY = this.toolbar.y(all[1]);
      this.worldsButtonW = worlds ? size : 0;
      this.worldsButtonH = worlds ? size : 0;
      boolean xaero = this.toolbar.shown(all[2]);
      this.xaeroButtonX = this.toolbar.x(all[2]);
      this.xaeroButtonY = this.toolbar.y(all[2]);
      this.xaeroButtonW = xaero ? size : 0;
      this.xaeroButtonH = xaero ? size : 0;
   }

   private void drawXaeroTransition(GuiGraphicsExtractor g) {
      double raw = (System.nanoTime() - this.xaeroTransitionStartedAt) / 3.8E8;
      raw = dev.aell.voxymapaddon.client.compat.Clamp.clamp(raw, 0.0, 1.0);
      double eased = 1.0 - Math.pow(1.0 - raw, 3.0);
      int maxRadius = Math.max(this.width, this.height) + 120;
      int radius = (int)(maxRadius * eased);
      int originX = this.xaeroButtonX > 0 ? this.xaeroButtonX + this.xaeroButtonW / 2 : this.width - 80;
      int originY = this.xaeroButtonY > 0 ? this.xaeroButtonY + this.xaeroButtonH / 2 : 24;
      g.fill(0, 0, this.width, this.height, (int)(1426063360L | (long)(80.0 * eased) << 24));
      g.fill(originX - radius, originY - radius / 3, originX + radius, originY + radius / 3, -586739425);
      g.fill(originX - radius / 3, originY - radius, originX + radius / 3, originY + radius, -1442107064);
      g.centeredText(this.minecraft.font, Component.translatable("overlay.voxymapaddon.xaero.transition"), this.width / 2, this.height / 2 + 22, dev.aell.voxymapaddon.client.ui.Ui.TEXT);
   }

   private void beginMapShareSelection(String address) {
      this.mapShareSelectionActive = true;
      this.mapShareFirstCorner = null;
      this.mapShareBounds = null;
      this.pendingMapShareAddress = address;
      this.settingsOpen = false;
      this.dragging = false;
      this.rightDragging = false;
      this.middleDragging = false;
      this.blendDriven = false;
   }

   private void cancelMapShareSelection() {
      this.mapShareSelectionActive = false;
      this.mapShareFirstCorner = null;
      this.pendingMapShareAddress = null;
   }

   private boolean handleMapShareSelectionClick(double mouseX, double mouseY) {
      this.pickSurfaceAt(mouseX, mouseY, this::acceptMapShareSurface);
      return true;
   }

   private void acceptMapShareSurface(VoxyMapPicker.Hit hit) {
      if (this.mapShareSelectionActive) {
         if (hit == null) {
            this.pickFailureUntilNanos = System.nanoTime() + 3000000000L;
         } else {
            MapScreen.GroundPoint point = new MapScreen.GroundPoint(hit.x() + 0.5, hit.z() + 0.5);
            if (this.mapShareFirstCorner == null) {
               this.mapShareFirstCorner = point;
            } else {
               this.mapShareBounds = MapShareBounds.fromBlockCoordinates(this.mapShareFirstCorner.x, this.mapShareFirstCorner.z, point.x, point.z);
               String address = this.pendingMapShareAddress;
               this.mapShareSelectionActive = false;
               this.mapShareFirstCorner = null;
               this.pendingMapShareAddress = null;
               if (address != null) {
                  MapShareClient.startSharing(this.minecraft, address, this.mapShareBounds);
                  this.settingsOpen = true;
               }
            }
         }
      }
   }

   private void drawMapShareSelection(GuiGraphicsExtractor g) {
      if (this.mapShareSelectionActive || this.mapShareBounds != null) {
         MapShareBounds bounds = this.mapShareBounds;
         if (bounds != null) {
            double minX = bounds.minBlockX();
            double maxX = bounds.maxBlockXExclusive();
            double minZ = bounds.minBlockZ();
            double maxZ = bounds.maxBlockZExclusive();
            int color = dev.aell.voxymapaddon.client.ui.Ui.ACCENT;
            this.draw3DLine(g, minX, this.viewCenterY, minZ, maxX, this.viewCenterY, minZ, color);
            this.draw3DLine(g, maxX, this.viewCenterY, minZ, maxX, this.viewCenterY, maxZ, color);
            this.draw3DLine(g, maxX, this.viewCenterY, maxZ, minX, this.viewCenterY, maxZ, color);
            this.draw3DLine(g, minX, this.viewCenterY, maxZ, minX, this.viewCenterY, minZ, color);
         } else if (this.mapShareFirstCorner != null) {
            MapScreen.ScreenPoint point = this.projectToScreen(this.mapShareFirstCorner.x, this.viewCenterY, this.mapShareFirstCorner.z);
            if (point != null) {
               drawDiamond(g, point.x, point.y, 5, dev.aell.voxymapaddon.client.ui.Ui.ACCENT);
            }
         }

         if (this.mapShareSelectionActive) {
            String key = this.mapShareFirstCorner == null ? "screen.voxymapaddon.mapshare.select_first" : "screen.voxymapaddon.mapshare.select_second";
            String instruction = Component.translatable(key).getString();
            int textW = this.minecraft.font.width(instruction);
            int boxX = (this.width - textW) / 2 - 10;
            int boxY = 64;
            this.drawGlassPanel(g, boxX, boxY, textW + 20, 22, 0, 0);
            g.centeredText(this.minecraft.font, instruction, this.width / 2, boxY + 7, tc(dev.aell.voxymapaddon.client.ui.style.UiStyle.Role.TEXT));
         }
      }
   }

   private void draw3DLine(GuiGraphicsExtractor g, double x1, double y1, double z1, double x2, double y2, double z2, int color) {
      this.draw3DLine(g, x1, y1, z1, x2, y2, z2, color, 1, false);
   }

   private void draw3DLine(GuiGraphicsExtractor g, double x1, double y1, double z1, double x2, double y2, double z2, int color, int thickness, boolean dashed) {
      double cameraX = VoxyMapCameraController.cameraX();
      double cameraY = VoxyMapCameraController.cameraY();
      double cameraZ = VoxyMapCameraController.cameraZ();
      // в 2D камеры карты нет — проекция плоская, отсекать за камерой нечего
      double d1 = this.mode2D ? 1.0 : (x1 - cameraX) * this.camForwardX + (y1 - cameraY) * this.camForwardY + (z1 - cameraZ) * this.camForwardZ;
      double d2 = this.mode2D ? 1.0 : (x2 - cameraX) * this.camForwardX + (y2 - cameraY) * this.camForwardY + (z2 - cameraZ) * this.camForwardZ;
      double near = 0.15;
      if (!(d1 < near) || !(d2 < near)) {
         if (d1 < near) {
            double t = (near - d1) / (d2 - d1);
            x1 += t * (x2 - x1);
            y1 += t * (y2 - y1);
            z1 += t * (z2 - z1);
         } else if (d2 < near) {
            double t = (near - d1) / (d2 - d1);
            x2 = x1 + t * (x2 - x1);
            y2 = y1 + t * (y2 - y1);
            z2 = z1 + t * (z2 - z1);
         }

         MapScreen.ScreenPoint p1 = this.projectToScreen(x1, y1, z1);
         MapScreen.ScreenPoint p2 = this.projectToScreen(x2, y2, z2);
         if (p1 != null && p2 != null) {
            this.drawSegment(g, p1.x, p1.y, p2.x, p2.y, color, thickness, dashed);
         }
      }
   }

   private void drawSegment(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
      this.drawSegment(g, x1, y1, x2, y2, color, 1, false);
   }

   /** Отрезок заданной толщины; пунктир — штрих 6 px и пробел 4 px по экрану. */
   private void drawSegment(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color, int thickness, boolean dashed) {
      double[] clipped = this.clipLineToViewport(x1, y1, x2, y2);
      if (clipped != null) {
         double dx = clipped[2] - clipped[0];
         double dy = clipped[3] - clipped[1];
         double length = Math.hypot(dx, dy);
         if (!(length < 1.0)) {
            g.pose().pushMatrix();
            g.pose().translate((float)clipped[0], (float)clipped[1]);
            g.pose().rotate((float)Math.atan2(dy, dx));
            int top = -(thickness / 2);
            if (dashed) {
               for (int at = 0; at < length; at += 10) {
                  g.fill(at, top, Math.min(at + 6, (int)Math.ceil(length) + 1), top + thickness, color);
               }
            } else {
               g.fill(0, top, (int)Math.ceil(length) + 1, top + thickness, color);
            }

            g.pose().popMatrix();
         }
      }
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.waypointPanel.isOpen() && this.waypointPanel.contains(mouseX, mouseY)) {
         return this.waypointPanel.mouseScrolled(mouseX, mouseY, scrollY);
      }

      if (this.dimensionBar.scrolled(mouseX, mouseY, scrollY)) {
         return true;
      }

      if (!this.isInsideSettingsPanel(mouseX, mouseY) && this.modeBar.scrolled(mouseX, mouseY, scrollY)) {
         return true;
      }

      if (this.shapes.isOpen() && this.shapes.mouseScrolled(mouseX, mouseY, scrollY)) {
         return true;
      }

      if (this.contextMenu.isOpen()) {
         this.contextMenu.close();
      }

      if (this.waypointForm != null && this.waypointForm.contains(mouseX, mouseY)) {
         return true;
      } else if (this.isInsideSettingsPanel(mouseX, mouseY) && scrollY != 0.0) {
         this.settingsPanel().mouseScrolled(mouseX, mouseY, scrollY);
         return true;
      } else if (scrollY == 0.0) {
         return true;
      } else {
         double factor = Math.pow(0.82, scrollY);
         this.zoomAt(mouseX, mouseY, factor);
         return true;
      }
   }

   /** Цель плавного зума 2D-карты (колесо задаёт цель, масштаб доезжает за несколько кадров). */
   private double zoomTarget = Double.NaN;
   private double zoomMouseX;
   private double zoomMouseY;

   private void zoomAt(double mouseX, double mouseY, double factor) {
      double from = Double.isNaN(this.zoomTarget) ? this.blocksPerPixel : this.zoomTarget;
      double minBpp = this.mode2D ? 0.0625 : VoxyMapCameraController.minBlocksPerPixel();
      // 3D: as far as the camera may stand back (it stopped at 8192 blocks before while the scale kept growing)
      double maxBpp = this.mode2D ? 64.0 : VoxyMapCameraController.MAX_RANGE / 210.0;
      this.zoomTarget = dev.aell.voxymapaddon.client.compat.Clamp.clamp(from * factor, minBpp, maxBpp);
      this.zoomMouseX = mouseX;
      this.zoomMouseY = mouseY;
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean isInside) {
      // справка по клавишам закрывается любым щелчком
      if (this.helpOpen) {
         this.helpOpen = false;
         return true;
      }

      // открытое контекстное меню получает щелчок первым: иначе он проходил сквозь меню в список игроков и кнопки под ним
      if (this.contextMenu.isOpen()) {
         return this.contextMenu.click(event.x(), event.y());
      }

      if (this.waypointForm != null && this.waypointForm.editingShape()) {
         this.setFocused(null);
         if (this.waypointForm.mapPress(event.x(), event.y(), event.button(), event.hasShiftDown(), event.hasControlDown() || event.hasAltDown())) {
            this.formDragging = true;
            return true;
         }
      }

      if (this.waypointPanel.isVisible() && this.waypointPanel.contains(event.x(), event.y())) {
         return this.waypointPanel.mouseClicked(event.x(), event.y(), event.button());
      }

      if (event.button() == 1 && !this.uiHidden && !this.isInsideSettingsPanel(event.x(), event.y()) && this.isInsideWaypointsButton(event.x(), event.y())) {
         if (!this.waypointPanel.isOpen()) {
            this.dimensionBar.close();
         }

         ui().click();
         this.waypointPanel.toggle();
         return true;
      }

      if (this.waypointPanel.isOpen()) {
         // щелчок мимо списка меток закрывает его, дальше щелчок обрабатывается как обычно
         this.waypointPanel.close();
      }

      if (!this.uiHidden && !this.settingsOpen && this.waypointForm == null && this.textInputKind == null
         && (this.dimensionBar.isOpen() || event.button() == 1 && this.dimensionBar.contains(event.x(), event.y()))) {
         return this.dimensionBar.mouseClicked(event.x(), event.y());
      }

      if (this.shapes.isOpen() && this.waypointForm == null && this.textInputKind == null) {
         if (this.shapes.contains(event.x(), event.y())) {
            this.shapes.mouseClicked(event.x(), event.y(), event.button());
            return true;
         }

         if (event.button() == 1 && !this.modeBar.contains(event.x(), event.y()) && !this.isInsideSettingsPanel(event.x(), event.y())) {
            MapScreen.GroundPoint at = this.mapPointAt(event.x(), event.y());
            if (at != null && this.shapes.mapPointer(Mth.floor(at.x), Mth.floor(at.z))) {
               this.shapeDragging = true;
               return true;
            }
         }
      }

      if (event.button() == 1 && !this.uiHidden && this.compassContains(event.x(), event.y()) && !this.isInsideSettingsPanel(event.x(), event.y())) {
         ui().click();
         this.alignNorth();
         return true;
      }

      if (event.button() == 1 && !this.uiHidden && !this.isInsideSettingsPanel(event.x(), event.y()) && this.zoomButtonsClick(event.x(), event.y())) {
         ui().click();
         return true;
      }

      if (event.button() == 1 && this.selection != null && this.selectionPanelClick(event.x(), event.y())) {
         ui().click();
         return true;
      }

      if (event.button() == 1 && this.selectedWaypoint() != null && this.isInsideWaypointCard(event.x(), event.y())) {
         return this.waypointCardClick(event.x(), event.y());
      }

      if (event.button() == 1 && !this.uiHidden && (this.routeModeClick(event.x(), event.y()) || this.routeStopClick(event.x(), event.y()))) {
         return true;
      }

      if ((event.button() == 1 || event.button() == 3) && !this.uiHidden && this.playerListClick(event.x(), event.y(), event.button() == 3)) {
         ui().click();
         return true;
      }

      // панель настроек лежит поверх колонки режимов: клик по ней (например, по правой стрелке выбора) — панели, а не колонке
      if (event.button() == 1 && this.waypointForm == null && this.textInputKind == null && this.modeBar.contains(event.x(), event.y())
         && !this.isInsideSettingsPanel(event.x(), event.y())) {
         return this.modeBar.mouseClicked(event.x(), event.y(), event.button());
      }

      if (this.wand != null && event.button() == 1 && this.waypointForm == null && !this.isInsideSettingsPanel(event.x(), event.y())) {
         // a click (not a drag, which still pans) picks; Shift adds, Ctrl or Alt takes away
         this.wandPressPending = true;
         this.wandPressX = event.x();
         this.wandPressY = event.y();
         this.wandPressMode = event.hasShiftDown() ? 1 : event.hasControlDown() || event.hasAltDown() ? 2 : 0;
      }

      if (this.contextMenu.click(event.x(), event.y())) {
         return true;
      } else if (this.mapShareSelectionActive) {
         if (event.button() == 1) {
            return this.handleMapShareSelectionClick(event.x(), event.y());
         } else if (event.button() == 3) {
            this.cancelMapShareSelection();
            this.settingsOpen = true;
            return true;
         } else {
            return true;
         }
      } else if (this.waypointForm != null) {
         return this.handleWaypointFormClick(event, isInside);
      } else if (this.textInputKind != null) {
         this.confirmTextInput();
         return true;
      } else {
         if (event.button() == 1 && !this.uiHidden && !this.isInsideSettingsPanel(event.x(), event.y()) && this.toolbar.at(event.x(), event.y()) == dev.aell.voxymapaddon.client.ui.MapToolbar.Button.PICTURE) {
            ui().click();
            this.showTransientMessage(Component.translatable("overlay.voxymapaddon.picture.soon"));
            return true;
         } else if (event.button() == 1 && !this.uiHidden && !this.isInsideSettingsPanel(event.x(), event.y()) && this.toolbar.at(event.x(), event.y()) == dev.aell.voxymapaddon.client.ui.MapToolbar.Button.HELP) {
            ui().click();
            this.helpOpen = true;
            return true;
         } else if (event.button() == 1 && !this.uiHidden && !this.isInsideSettingsPanel(event.x(), event.y()) && this.isInsideWorldsButton(event.x(), event.y())) {
            ui().click();
            this.openWorlds();
            return true;
         } else if (event.button() == 1 && this.handleSettingsClick(event.x(), event.y())) {
            return true;
         } else if (event.button() == 1 && this.isInsideXaeroButton(event.x(), event.y())) {
            ui().click();
            this.startXaeroTransition();
            return true;
         } else if (event.button() == 3 && this.isInsideSettingsPanel(event.x(), event.y())) {
            this.settingsPanel().mouseClicked(event.x(), event.y(), 3);
            return true;
         } else if (event.button() == 3
            && !this.isInsideSettingsButton(event.x(), event.y())
            && !this.isInsideSettingsPanel(event.x(), event.y())
            && !this.isInsideXaeroButton(event.x(), event.y())) {
            WaypointManager.Waypoint hit = this.hitTestWaypoint(event.x(), event.y());
            if (hit != null) {
               this.selectedWaypointId = hit.id();
               this.selectedObjectId = waypointObjectId(hit);
               return true;
            }

            MapScreen.PlayerMarker playerHit = this.hitTestPlayer(event.x(), event.y());
            if (playerHit != null) {
               this.openPlayerMenu(event.x(), event.y(), playerHit.uuid, playerHit.name);
               return true;
            }

            this.startRightPress(event.x(), event.y());
            return true;
         } else if (event.button() == 2
            && !this.mode2D
            && !this.isInsideSettingsPanel(event.x(), event.y())
            && !this.modeBar.contains(event.x(), event.y())
            && !this.toolbar.contains(event.x(), event.y())) {
            this.grabPivot(event.x(), event.y());
            this.middleDragging = true;
            this.tiltOut = 0.0;
            return true;
         } else if (event.button() != 1) {
            return super.mouseClicked(event, isInside);
         } else {
            WaypointManager.Waypoint hit = this.hitTestWaypoint(event.x(), event.y());
            if (hit != null) {
               this.selectedWaypointId = hit.id();
               this.selectedObjectId = waypointObjectId(hit);
               this.lastLeftPressNanos = 0L;
               return true;
            } else if (this.selectedWaypointId != null) {
               this.selectedWaypointId = null;
               return true;
            } else {
               String schematicHit = this.hitTestSchematic(event.x(), event.y());
               if (schematicHit != null) {
                  String objectId = "schematic:" + schematicHit;
                  if (objectId.equals(this.selectedObjectId)) {
                     this.closeMapView();
                     LitematicaPlusBridge.openEditor(schematicHit);
                  } else {
                     this.selectedObjectId = objectId;
                     this.selectedWaypointId = null;
                     LitematicaPlusBridge.select(schematicHit);
                  }

                  this.lastLeftPressNanos = 0L;
                  return true;
               } else {
                  long now = System.nanoTime();
                  boolean isDoubleClick = now - this.lastLeftPressNanos <= 350000000L
                     && Math.hypot(event.x() - this.lastLeftPressX, event.y() - this.lastLeftPressY) <= 6.0;
                  this.lastLeftPressX = event.x();
                  this.lastLeftPressY = event.y();
                  if (isDoubleClick) {
                     this.lastLeftPressNanos = 0L;
                     if (this.currentVoxyWorldId() != null) {
                        this.pickSurfaceAt(event.x(), event.y(), surface -> {
                           if (surface != null) {
                              this.beginAddWaypoint(surface.blockX() + 0.5, surface.blockY() + 1.0, surface.blockZ() + 0.5);
                           } else {
                              this.pickFailureUntilNanos = System.nanoTime() + 3000000000L;
                           }
                        });
                     }

                     return true;
                  } else {
                     this.lastLeftPressNanos = now;
                     this.selectedWaypointId = null;
                     this.selectedObjectId = null;
                     this.dragging = true;
                     this.moveVelocityX = 0.0;
                     this.moveVelocityZ = 0.0;
                     return true;
                  }
               }
            }
         }
      }
   }

   private boolean handleWaypointFormClick(MouseButtonEvent event, boolean isInside) {
      if (this.waypointForm.contains(event.x(), event.y())) {
         super.mouseClicked(event, isInside);
         return true;
      } else {
         if (event.button() == 1 && !this.uiHidden && !this.waypointForm.editingShape()) {
            // клик по панелям карты при открытой форме: форма закрывается, клик достаётся самой панели
            if (this.dimensionBar.isOpen() || this.dimensionBar.contains(event.x(), event.y())) {
               this.closeWaypointForm();
               return this.dimensionBar.mouseClicked(event.x(), event.y());
            }

            if (this.shapes.isOpen() && this.shapes.contains(event.x(), event.y())) {
               this.closeWaypointForm();
               this.shapes.mouseClicked(event.x(), event.y(), event.button());
               return true;
            }

            if (this.isInsideSettingsPanel(event.x(), event.y())) {
               return true;
            }

            if (this.modeBar.contains(event.x(), event.y())) {
               this.closeWaypointForm();
               return this.modeBar.mouseClicked(event.x(), event.y(), event.button());
            }
         }

         this.setFocused(null);
         if (event.button() == 1) {
            this.pinPressPending = true;
            this.pinPressX = event.x();
            this.pinPressY = event.y();
            this.dragging = true;
            this.moveVelocityX = 0.0;
            this.moveVelocityZ = 0.0;
         } else if (event.button() == 3) {
            this.rightDragging = true;
            this.rightPressMoved = true;
         } else if (event.button() == 2 && !this.mode2D) {
            this.grabPivot(event.x(), event.y());
            this.middleDragging = true;
            this.tiltOut = 0.0;
         }

         return true;
      }
   }

   private void startRightPress(double mouseX, double mouseY) {
      this.rightDragging = true;
      this.rightPressX = mouseX;
      this.rightPressY = mouseY;
      this.rightPressMoved = false;
   }

   public boolean mouseReleased(MouseButtonEvent event) {
      if (event.button() == 1 && this.waypointForm != null && this.waypointForm.editingShape()) {
         this.waypointForm.mapRelease(event.x(), event.y());
         if (this.formDragging) {
            this.formDragging = false;
            this.dragging = false;
            this.pinPressPending = false;
            return true;
         }
      }
      this.formDragging = false;

      if (this.modeBar.mouseReleased()) {
         return true;
      }

      if (this.shapeDragging) {
         this.shapeDragging = false;
         return true;
      }

      if (this.shapes.isOpen() && this.shapes.mouseReleased(event.x(), event.y())) {
         return true;
      }

      if (this.settingsOpen && this.settingsPanel().mouseReleased(event.x(), event.y(), event.button())) {
         this.dragging = false;
         return true;
      }

      if (this.waypointForm != null) {
         super.mouseReleased(event);
      }

      if (event.button() == 1 && this.wandPressPending) {
         this.wandPressPending = false;
         if (this.wand != null && Math.hypot(event.x() - this.wandPressX, event.y() - this.wandPressY) <= 4.0) {
            MapScreen.GroundPoint at = this.mapPointAt(event.x(), event.y());
            if (at != null) {
               this.wandClick(at.x, at.z, this.wandPressMode);
            }
         }
      }

      if (event.button() == 1) {
         this.dragging = false;
         if (this.pinPressPending) {
            this.pinPressPending = false;
            if (Math.hypot(event.x() - this.pinPressX, event.y() - this.pinPressY) <= 4.0) {
               this.moveWaypointFormTo(event.x(), event.y());
            }
         }

         return true;
      } else if (event.button() == 2 && this.middleDragging) {
         this.middleDragging = false;
         // let go part way out of 2D: the timed blend finishes the switch to 3D
         this.blendDriven = false;
         if (this.pivotTurned) {
            this.groundCentre();
         }

         return true;
      } else if (event.button() != 3) {
         return super.mouseReleased(event);
      } else {
         boolean click = this.rightDragging && !this.rightPressMoved && Math.hypot(event.x() - this.rightPressX, event.y() - this.rightPressY) <= 4.0;

         this.selecting = false;
         this.rightDragging = false;
         this.middleDragging = false;
         this.blendDriven = false;
         this.rightPressMoved = false;
         if (click && this.waypointForm == null && this.textInputKind == null) {
            this.openContextMenu(event.x(), event.y());
         }

         return true;
      }
   }

   /** Most ground a pan may cover per pixel of mouse travel, in multiples of the scale at the screen centre. */
   private static final double PAN_HORIZON_CAP = 4.0;

   public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
      if (this.formDragging && this.waypointForm != null) {
         this.waypointForm.mapDrag(event.x(), event.y());
         return true;
      }

      if (this.modeBar.mouseDragged(event.x(), event.y())) {
         return true;
      }

      if (this.shapes.isOpen()) {
         if (this.shapes.mouseDragged(event.x(), event.y())) {
            return true;
         }

         if (this.shapeDragging) {
            MapScreen.GroundPoint at = this.mapPointAt(event.x(), event.y());
            if (at != null) {
               this.shapes.mapPointer(Mth.floor(at.x), Mth.floor(at.z));
            }

            return true;
         }
      }

      if (this.middleDragging) {
         // middle button: turn the view (around the grabbed point; classic controls: around the screen centre)
         boolean pivot = !Double.isNaN(this.pivotX) && !this.classic() && !this.focusFollowing();
         double pivotDistance = pivot ? this.distanceToCamera(this.pivotX, this.pivotY, this.pivotZ) : Double.NaN;
         this.viewYaw += deltaX * 0.01;
         if (this.topDown || this.blendDriven) {
            this.tiltOutOf2D(deltaY);
         } else if (this.topDownBlend <= 0.0) {
            // top-down only turns; tilting belongs to the 3D view
            this.viewPitch = dev.aell.voxymapaddon.client.compat.Clamp.clamp(this.viewPitch + deltaY * 0.006, 0.0, 1.285);
         }

         this.syncWorldCamera();
         if (pivot) {
            this.pivotTurned = true;
            this.orbitPivot(pivotDistance);
            this.syncWorldCamera();
         }
         return true;
      }

      if (this.dragging) {
         if (!this.focusFollowing()) {
            this.stopFollowing();
         }

         MapScreen.GroundPoint anchor = this.mapPointAt(event.x() - deltaX, event.y() - deltaY);
         MapScreen.GroundPoint current = this.mapPointAt(event.x(), event.y());
         if (anchor != null && current != null) {
            double dx = anchor.x - current.x;
            double dz = anchor.z - current.z;
            double distance = Math.hypot(dx, dz);
            // near the horizon one pixel covers more and more ground: cap the pan speed (as Google Earth does) at a few
            // times the scale at the screen centre, so a grab near the horizon slides instead of flinging the view
            double cap = Math.min(1536.0, Math.max(1.0, Math.hypot(deltaX, deltaY) * this.blocksPerPixel * PAN_HORIZON_CAP));
            if (distance > cap) {
               double scale = cap / distance;
               dx *= scale;
               dz *= scale;
            }

            if (!this.focusFollowing()) {
               this.viewCenterX += dx;
               this.viewCenterZ += dz;
            }
         }

         this.syncWorldCamera();
         return true;
      } else if (this.rightDragging) {
         if (Math.hypot(event.x() - this.rightPressX, event.y() - this.rightPressY) > 4.0) {
            this.rightPressMoved = true;
         }

         if (!this.mode2D) {
            // right button + up/down: zoom around where it was pressed (Google Maps)
            if (this.rightPressMoved && deltaY != 0.0) {
               this.zoomAt(this.rightPressX, this.rightPressY, Math.exp(deltaY * 0.012));
            }
         } else if (this.rightPressMoved) {
            // 2D: протягивание с ПКМ выделяет прямоугольник по границам чанков
            MapScreen.GroundPoint a = this.mapPointAt(this.rightPressX, this.rightPressY);
            MapScreen.GroundPoint b = this.mapPointAt(event.x(), event.y());
            if (a != null && b != null) {
               this.selecting = true;
               this.selectionMaps = this.mapMode();
               if (this.selectionMaps) {
                  int side = dev.aell.voxymapaddon.client.map.MapMarks.side();
                  this.selectionSide = side;
                  this.selection = new int[]{
                     dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(a.x, side), dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(a.z, side),
                     dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(b.x, side), dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(b.z, side)
                  };
               } else {
                  this.selection = new int[]{Mth.floor(a.x) >> 4, Mth.floor(a.z) >> 4, Mth.floor(b.x) >> 4, Mth.floor(b.z) >> 4};
               }
            }
         }

         return true;
      } else {
         return super.mouseDragged(event, deltaX, deltaY);
      }
   }

   public boolean keyPressed(KeyEvent event) {
      int keyCode = event.key();
      if (this.helpOpen) {
         // справка: H, Esc и клавиша карты закрывают её, остальное не пропускаем
         if (keyCode == 11 || keyCode == 41 || VoxyMapClient.isOpenMapKey(event)) {
            this.helpOpen = false;
         }

         return true;
      }

      if (this.waypointPanel.isOpen() && this.waypointPanel.keyPressed(keyCode, event.hasControlDown())) {
         return true;
      }

      if (this.settingsSearchTyping() && this.textInputKind == null) {
         this.settingsPanel().keyPressed(keyCode, event.hasControlDown());
         return true;
      }

      if (this.modeBar.keyPressed(keyCode)) {
         return true;
      }

      if (keyCode == 58) {
         this.setUiHidden(!this.uiHidden);
         return true;
      }

      if (keyCode == 41 && this.selection != null) {
         this.selection = null;
         return true;
      }

      if (this.shapes.isOpen() && this.textInputKind == null && this.shapes.keyPressed(keyCode, event.hasControlDown())) {
         return true;
      }

      if (this.settingsOpen && this.textInputKind == null && this.settingsPanel().keyPressed(keyCode, event.hasControlDown())) {
         return true;
      }

      if (this.mapShareSelectionActive) {
         if (keyCode == 41 || VoxyMapClient.isOpenMapKey(event)) {
            this.cancelMapShareSelection();
            this.settingsOpen = true;
         }

         return true;
      } else if (this.contextMenu.keyPressed(keyCode)) {
         return true;
      } else if (this.wand != null && this.waypointForm == null && (keyCode == 41 || keyCode == 40 || keyCode == 88 || keyCode == 82 || keyCode == 81)) {
         if (keyCode == 41) {
            this.cancelWand();
         } else if (keyCode == 82 || keyCode == 81) {
            // a margin around the selection, a step at a time
            this.wandRun(this.wand.grow(keyCode == 82 ? 1 : -1), true);
         } else {
            this.confirmWand();
         }
         return true;
      } else if (this.waypointForm != null) {
         if (this.waypointForm.editingShape() && this.waypointForm.editorKey(keyCode, event.hasControlDown(), event.hasShiftDown())) {
            return true;
         }
         if (keyCode == 41) {
            if (!this.waypointForm.escape()) {
               this.closeWaypointForm();
            }
         } else if ((keyCode == 40 || keyCode == 88) && !(this.getFocused() instanceof Button)) {
            ui().click();
            this.waypointForm.submit();
         } else if ((keyCode == 82 || keyCode == 81) && this.waypointForm.arrowKey(keyCode == 82 ? 1 : -1)) {
            // the form used it (widen or trim a shape)
         } else {
            super.keyPressed(event);
         }

         return true;
      } else if (this.textInputKind != null) {
         if (keyCode == 41) {
            this.cancelTextInput();
         } else if (keyCode == 40 || keyCode == 88) {
            this.confirmTextInput();
         } else if (keyCode == 42 && this.nameInputBuffer.length() > 0) {
            this.nameInputBuffer.deleteCharAt(this.nameInputBuffer.length() - 1);
         } else if (event.isPaste()) {
            this.pasteFromClipboard();
         } else {
            if (this.textInputKind == MapScreen.TextInputKind.SYNC_PASSWORD && (event.isCopy() || event.isCut())) {
               return true;
            }

            if (event.isCopy()) {
               this.minecraft.keyboardHandler.setClipboard(this.nameInputBuffer.toString());
            } else if (event.isCut()) {
               this.minecraft.keyboardHandler.setClipboard(this.nameInputBuffer.toString());
               this.nameInputBuffer.setLength(0);
            }
         }

         return true;
      } else if (keyCode == 41 || VoxyMapClient.isOpenMapKey(event)) {
         if (this.selectedWaypointId != null) {
            this.selectedWaypointId = null;
            return true;
         }
         this.onClose();
         return true;
      } else if (keyCode == 11 && !this.isInputCaptured() && !this.modeBar.editing()) {
         this.helpOpen = true;
         return true;
      } else if (keyCode == 10) {
         this.beginGoto();
         return true;
      } else if (keyCode == 25) {
         this.set2D(!this.is2D());
         return true;
      } else if (keyCode == 14 && this.mode2D) {
         this.setCave(!this.caveMap);
         return true;
      } else if (keyCode == 15) {
         this.setLayers(!this.layerMode);
         return true;
      } else if ((keyCode == 47 || keyCode == 48 || keyCode == 75 || keyCode == 78) && (this.layerMode || this.mode2D && this.caveMap)) {
         // [ ] — по 4 блока, PageUp/PageDown — по одному слою
         this.sliceAuto = false;
         int step = keyCode == 47 || keyCode == 48 ? 4 : 1;
         this.addSlice(keyCode == 48 || keyCode == 75 ? step : -step);
         return true;
      } else if (VoxyMapClient.isAddWaypointKey(event)) {
         this.addWaypointAtCursor();
         return true;
      } else if (keyCode == 9 && this.selectedObjectId != null && this.selectedObjectId.startsWith("player:")) {
         this.followingPlayerId = this.selectedObjectId.equals(this.followingPlayerId) ? null : this.selectedObjectId;
         return true;
      } else if (keyCode == 18 && !this.waypointPanel.typing()) {
         // O — список объектов
         if (!this.waypointPanel.isOpen()) {
            this.dimensionBar.close();
         }

         this.waypointPanel.toggle();
         return true;
      } else if (keyCode == 76) {
         this.deleteSelectedWaypoint();
         return true;
      } else if (keyCode != 29 || this.minecraft == null || this.minecraft.getWindow() == null || !keyDown(224) && !keyDown(228)) {
         if (keyCode == 40 || keyCode == 88) {
            WaypointManager.Waypoint selected = this.selectedWaypoint();
            if (selected != null) {
               this.beginEditWaypoint(selected);
               return true;
            }
         }

         if (keyCode == 43 || keyCode == 26 || keyCode == 22 || keyCode == 4 || keyCode == 7 || keyCode == 82 || keyCode == 81 || keyCode == 80 || keyCode == 79) {
            return true;
         } else if (keyCode == 6 && this.minecraft.player != null) {
            this.stopFollowing();
            this.centerOnPlayer();
            this.syncWorldCamera();
            return true;
         } else if (keyCode == 46 || keyCode == 87) {
            this.zoomAt(this.lastZoomMouseX(), this.lastZoomMouseY(), 0.8);
            return true;
         } else if (keyCode != 45 && keyCode != 86) {
            return super.keyPressed(event);
         } else {
            this.zoomAt(this.lastZoomMouseX(), this.lastZoomMouseY(), 1.25);
            return true;
         }
      } else {
         this.undoWaypointDelete();
         return true;
      }
   }

   public boolean charTyped(CharacterEvent event) {
      if (this.waypointPanel.isOpen() && this.waypointPanel.charTyped(event.codepoint())) {
         return true;
      }

      if (this.shapes.isOpen() && this.textInputKind == null && this.shapes.charTyped(event.codepoint())) {
         return true;
      }

      if (this.settingsOpen && this.textInputKind == null && this.settingsPanel().charTyped(event.codepoint())) {
         return true;
      }

      if (this.waypointForm != null) {
         super.charTyped(event);
         return true;
      } else if (this.textInputKind == null) {
         return this.modeBar.charTyped(event.codepoint()) || super.charTyped(event);
      } else {
         boolean allowed = event.isAllowedChatCharacter()
            && (this.textInputKind != MapScreen.TextInputKind.RECEIVE_CODE || Character.isDigit(event.codepoint()))
            && (this.textInputKind != MapScreen.TextInputKind.GOTO || MapGoto.allowedCharacter(event.codepoint()));
         if (allowed && this.nameInputBuffer.length() < this.activeInputMaxLength()) {
            this.nameInputBuffer.append(event.codepointAsString());
         }

         return true;
      }
   }

   private int activeInputMaxLength() {
      return this.textInputMaxLength();
   }

   private void pasteFromClipboard() {
      if (this.minecraft != null) {
         String clipboard = this.minecraft.keyboardHandler.getClipboard();
         if (clipboard != null && !clipboard.isEmpty()) {
            int maxLength = this.activeInputMaxLength();
            boolean digitsOnly = this.textInputKind == MapScreen.TextInputKind.RECEIVE_CODE;

            for (int i = 0; i < clipboard.length() && this.nameInputBuffer.length() < maxLength; i++) {
               char c = clipboard.charAt(i);
               if (digitsOnly) {
                  if (Character.isDigit(c)) {
                     this.nameInputBuffer.append(c);
                  }
               } else if (c != '\n' && c != '\r' && (c >= ' ' || c == '\t')) {
                  this.nameInputBuffer.append(c);
               }
            }
         }
      }
   }

   private double lastZoomMouseX() {
      return Double.isNaN(this.lastMouseX) ? this.width / 2.0 : this.lastMouseX;
   }

   private double lastZoomMouseY() {
      return Double.isNaN(this.lastMouseY) ? this.height / 2.0 : this.lastMouseY;
   }

   public void onClose() {
      this.surfacePickRequest++;
      this.surfacePickPending = false;
      this.hoverCursorPickRequest++;
      this.hoverCursorPickPending = false;
      this.hoverCursorHit = null;
      this.closeMapView();
      super.onClose();
   }

   public void removed() {
      dev.aell.voxymapaddon.client.map.PlayerFocus.mapClosed();
      // Voxy снова рисует мир, где игрок
      dev.aell.voxymapaddon.client.map.MapViewState.foreign3D = false;
      if (dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.restore();
      }

      // плитки 2D остаются в памяти движка: следующее открытие карты мгновенное
      dev.aell.voxymapaddon.client.map.Map2dEngine.setMapOpen(false);
      dev.aell.voxymapaddon.client.map.MapLayers.set3D(false, 0);
      dev.aell.voxymapaddon.client.ui.SettingsModel.cancelCapture();
      this.setUiHidden(false);
      this.waypointPanel.close();
      this.closeWaypointForm();
      this.contextMenu.close();
      this.surfacePickRequest++;
      this.surfacePickPending = false;
      this.hoverCursorPickRequest++;
      this.hoverCursorPickPending = false;
      this.hoverCursorHit = null;
      this.closeMapView();
      if (this.openLogged) {
         VoxyMapClient.LOGGER.info("[VoxyMap] Map closed.");
         this.openLogged = false;
      }

      super.removed();
   }

   private void closeMapView() {
      this.cancelMapShareSelection();
      this.xaeroTransitionActive = false;
      VoxyMapGuiRenderer.close(this.minecraft);
      VoxyMapCameraController.deactivate();
      VoxyBridge.restoreEnvironmentalFogAfterMap();
      MapRenderSettingsGuard.restoreAfterMap(this.minecraft);
   }

   public boolean isPauseScreen() {
      return VoxyMapSettings.pauseSingleplayer()
         && this.minecraft != null
         && this.minecraft.hasSingleplayerServer()
         && this.minecraft.isLocalServer()
         && this.minecraft.getSingleplayerServer() != null
         && !this.minecraft.getSingleplayerServer().isPublished();
   }

   public boolean isInGameUi() {
      return true;
   }

   private record GroundPoint(double x, double z) {
   }

   private record PlayerMarker(String name, double x, double y, double z, boolean local, boolean remote, UUID uuid, float yawDegrees) {
      private boolean isActivePlayer() {
         return !this.local && !this.remote && Float.isFinite(this.yawDegrees);
      }
   }

   private record PlayerMarkerCluster(List<MapScreen.ProjectedPlayerMarker> members, MapScreen.ScreenPoint anchor) {
   }

   private record ProjectedPlayerMarker(MapScreen.PlayerMarker marker, MapScreen.ScreenPoint point) {
   }

   private record ProjectedWaypoint(
      WaypointManager.Waypoint waypoint, MapScreen.ScreenPoint point, String label, int labelX, int labelY, int labelW, int labelH
   ) {
   }

   private record ScreenPoint(int x, int y, float fx, float fy) {
      private ScreenPoint(int x, int y) {
         this(x, y, x, y);
      }
   }

   private record ScreenRect(int x, int y, int width, int height) {
      private int right() {
         return this.x + this.width;
      }

      private int bottom() {
         return this.y + this.height;
      }

      private boolean contains(double pointX, double pointY) {
         return pointX >= this.x && pointX < this.right() && pointY >= this.y && pointY < this.bottom();
      }
   }

   private static enum TextInputKind {
      SYNC_ADDRESS,
      SYNC_PASSWORD,
      TELEPORT_COMMAND,
      MAP_GRID_COLOR,
      RECEIVE_CODE,
      GOTO,
      RENAME_WAYPOINT;
   }
}
