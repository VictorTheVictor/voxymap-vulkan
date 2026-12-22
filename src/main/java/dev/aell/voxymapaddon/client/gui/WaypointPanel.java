package dev.aell.voxymapaddon.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.ui.Fx;
import dev.aell.voxymapaddon.client.ui.MapIcon;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.Icons;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Выпадающий список объектов под кнопкой «Объекты»: метки, игроки, территории и схемы Litematica в одном списке.
 * Сверху поле поиска и кнопка сортировки, под ними чипы-фильтры (пустые и недоступные скрыты), строки по 18 px, снизу
 * «+ Метка здесь». Щелчок по строке — центр карты на объекте, при наведении справа вместо расстояния появляются действия
 * строки (у каждого вида свои). Порядок пересчитывается только при плавном обновлении раз в 500 мс, чтобы список не прыгал
 * под курсором. Рисуется через общий стиль интерфейса, раскрывается и сворачивается плавно.
 */
public final class WaypointPanel {
   /** Вид объекта; порядок — порядок при сортировке «По типу». */
   public enum Kind {
      PLAYER,
      WAYPOINT,
      TERRITORY,
      SCHEMATIC,
      /** Разметка карты для мап-арта: группа из 4 угловых меток (ref — id группы). */
      MAP_MARK,
      /** A map object (settlement...); ref is its id. Places nest, shown as a tree under the Places chip. */
      PLACE,
      /** A place the mod found and named itself (villages so far); kept apart from the player's own places. */
      GENERATED
   }

   /** Объект списка. ref — идентификатор размещения схемы, uuid — у игрока, waypoint — у метки; order — место в списке меток. */
   public record Entry(
      Kind kind, String id, String name, double x, double z, int color, double progress, int order,
      boolean hidden, boolean local, String ref, UUID uuid, WaypointManager.Waypoint waypoint
   ) {
   }

   public interface Host {
      String worldId();

      double playerX();

      double playerY();

      double playerZ();

      void centerOn(double x, double z);

      void editWaypoint(WaypointManager.Waypoint waypoint);

      void deleteWaypoint(WaypointManager.Waypoint waypoint);

      void addWaypointHere();

      /** Все объекты, которые есть на карте сейчас (без фильтра и порядка). */
      List<Entry> collectObjects();

      /** Идентификатор выбранного на карте объекта (или null). */
      String selectedObjectId();

      /** Выбрать объект на карте (подсветка метки, схемы и т. п.). */
      void selectObject(Entry entry);

      /** Центр карты на объекте; у игрока — на его живое положение. */
      void centerEntry(Entry entry);

      boolean following(String objectId);

      void toggleFollow(String objectId);

      /** Фокус камеры на игроке доступен (нужен Voxy). */
      default boolean focusAvailable() {
         return false;
      }

      void focusPlayer(UUID uuid, String name);

      void toggleHidden(UUID uuid);

      void selectSchematic(String placementId);

      void editSchematic(String placementId);

      /** Можно ли строить маршруты (нужен Voxy, не чужое измерение): иначе кнопки «Маршрут» нет. */
      default boolean routeAvailable() {
         return false;
      }

      default void routeTo(WaypointManager.Waypoint waypoint) {
      }

      /** Убрать разметку карты целиком (все 4 угловые метки группы). */
      default void deleteMapMark(String groupId) {
      }

      default void editPlace(String placeId) {
      }

      default void deletePlace(String placeId) {
      }

      /** New object inside {@code parentId}. */
      default void addPlacePart(String parentId) {
      }

      default void addPlaceHere() {
      }

      default void routeToPlace(Entry entry) {
      }
   }

   /** Чип-фильтр. */
   private enum Filter {
      ALL("all", null),
      WAYPOINTS("waypoints", Kind.WAYPOINT),
      PLACES("places", Kind.PLACE),
      GENERATED("generated", Kind.GENERATED),
      PLAYERS("players", Kind.PLAYER),
      TERRITORIES("territories", Kind.TERRITORY),
      SCHEMATICS("schematics", Kind.SCHEMATIC),
      MAPS("maps", Kind.MAP_MARK);

      private final String key;
      private final Kind kind;

      private Filter(String key, Kind kind) {
         this.key = key;
         this.kind = kind;
      }

      static Filter parse(String name) {
         for (Filter f : values()) {
            if (f.name().equalsIgnoreCase(name)) {
               return f;
            }
         }

         return ALL;
      }
   }

   /** Порядок списка. */
   private enum Sort {
      NEAREST("nearest"),
      NAME("name"),
      TYPE("type"),
      RECENT("recent"),
      PROGRESS("progress");

      private final String key;

      private Sort(String key) {
         this.key = key;
      }

      static Sort parse(String name) {
         for (Sort s : values()) {
            if (s.name().equalsIgnoreCase(name)) {
               return s;
            }
         }

         return NEAREST;
      }
   }

   /** Действие в строке: значок (или символ), подсказка и вызов. */
   private record Act(Icons icon, String glyph, String tip, boolean active, boolean danger, Runnable run) {
   }

   private record Hit(int x0, int y0, int x1, int y1, Runnable click, Runnable alt, boolean silent) {
      Hit(int x0, int y0, int x1, int y1, Runnable click, Runnable alt) {
         this(x0, y0, x1, y1, click, alt, false);
      }

      boolean contains(double x, double y) {
         return x >= this.x0 && x < this.x1 && y >= this.y0 && y < this.y1;
      }
   }

   private static final int ITEM_H = 18;
   private static final int CHIP_H = 16;
   private static final int LIST_ROWS = 8;
   private static final int LIST_W = 264;
   private static final int ICON_W = 14;
   private static final float OPEN_ANIM_MS = 190.0F;
   private static final long REFRESH_NANOS = 500_000_000L;
   private static final int RED = 0xFFEF4444;
   private static final int PLAYER_SELF = 0xFF55FF55;
   private static final int PLAYER_OTHER = 0xFF7FA6FF;

   private final Host host;
   private final Minecraft mc = Minecraft.getInstance();
   private final Fx fx = new Fx();
   private final List<Hit> hits = new ArrayList<>();
   private List<Entry> all = List.of();
   private List<Entry> view = List.of();
   private long lastRefreshNanos;
   private Filter filter = Filter.parse(VoxyMapSettings.objectsFilter());
   private Sort sort = Sort.parse(VoxyMapSettings.objectsSort());
   private boolean open;
   private float animValue;
   private String searchQuery = "";
   private boolean searchFocused;
   private int scroll;
   /** Объект, для которого ждём подтверждения удаления. */
   private String confirmId;
   /** Places tree: folded places, and for the current view each row's depth and which rows have parts. */
   private final java.util.Set<String> collapsed = new java.util.HashSet<>();
   private java.util.Map<String, Integer> depth = java.util.Map.of();
   private java.util.Set<String> branches = java.util.Set.of();
   private int anchorX = 12;
   private int anchorY = 40;
   private int anchorW = 86;
   private int lx;
   private int ly;
   private int lw;
   private int lh;
   private String tip;
   private int tipX;
   private int tipY;
   private int screenW;
   private int screenH;

   /** Поле поиска в фокусе: клавиши идут в него, а не в хоткеи карты. */
   public boolean typing() {
      return this.open && this.searchFocused;
   }

   public WaypointPanel(Host host) {
      this.host = host;
   }

   public boolean isOpen() {
      return this.open;
   }

   /** Виден ли список (открыт или ещё сворачивается). */
   public boolean isVisible() {
      return this.open || this.animValue > 0.0F;
   }

   public void open() {
      this.open = true;
      this.scroll = 0;
      this.confirmId = null;
      this.refresh();
      this.revealSelected(true);
   }

   public void close() {
      this.open = false;
      this.searchFocused = false;
      this.confirmId = null;
   }

   public void toggle() {
      if (this.open) {
         this.close();
      } else {
         this.open();
      }
   }

   /** Откуда выпадает список: левый край и нижний край кнопки «Объекты». */
   public void setAnchor(int x, int bottomY, int w) {
      this.anchorX = x;
      this.anchorY = bottomY;
      this.anchorW = w;
   }

   public boolean contains(double mouseX, double mouseY) {
      return this.isVisible() && mouseX >= this.lx && mouseX < this.lx + this.lw && mouseY >= this.ly && mouseY < this.ly + this.lh;
   }

   private static String t(String key) {
      return Component.translatable(key).getString();
   }

   private static String ellipsize(Font font, String text, int maxW) {
      if (font.width(text) <= maxW) {
         return text;
      }

      int end = text.length();
      while (end > 0 && font.width(text.substring(0, end) + "…") > maxW) {
         end--;
      }

      return text.substring(0, end) + "…";
   }

   // ------------------------------------------------------------------ данные и порядок

   private Sort effectiveSort() {
      // «По прогрессу» есть только на чипе «Схемы»
      return this.sort == Sort.PROGRESS && this.filter != Filter.SCHEMATICS ? Sort.NEAREST : this.sort;
   }

   private boolean hasKind(Kind kind) {
      for (Entry e : this.all) {
         if (e.kind() == kind) {
            return true;
         }
      }

      return false;
   }

   private static double dist2(Entry e, double px, double pz) {
      return (e.x() - px) * (e.x() - px) + (e.z() - pz) * (e.z() - pz);
   }

   /** Собирает объекты, применяет фильтр и поиск, сортирует. Зовётся раз в 500 мс и после правки фильтра, поиска, порядка. */
   private void refresh() {
      this.lastRefreshNanos = System.nanoTime();
      String selected = this.host.selectedObjectId();
      int before = this.indexOf(selected);
      boolean wasVisible = before >= this.scroll && before < this.scroll + this.rowCount();
      this.all = this.host.collectObjects();
      String query = this.searchQuery.trim().toLowerCase(Locale.ROOT);
      List<Entry> out = new ArrayList<>();
      for (Entry e : this.all) {
         // generated places only under their own chip: dozens of villages would bury everything else in All
         boolean shown = this.filter.kind == null ? e.kind() != Kind.GENERATED : e.kind() == this.filter.kind;
         if (shown && (query.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(query))) {
            out.add(e);
         }
      }

      double px = this.host.playerX();
      double pz = this.host.playerZ();
      // при равенстве всегда по имени: порядок не мигает
      Comparator<Entry> byName = Comparator.comparing((Entry e) -> e.name().toLowerCase(Locale.ROOT)).thenComparing(Entry::id);
      Comparator<Entry> byDist = Comparator.comparingDouble((Entry e) -> dist2(e, px, pz)).thenComparing(byName);
      Comparator<Entry> order = switch (this.effectiveSort()) {
         case NAME -> byName;
         case TYPE -> Comparator.comparingInt((Entry e) -> e.kind().ordinal()).thenComparing(byDist);
         // новые метки сверху (по месту в списке), остальные — по расстоянию
         case RECENT -> Comparator.comparingInt((Entry e) -> e.kind() == Kind.WAYPOINT ? 0 : 1)
            .thenComparingInt((Entry e) -> e.kind() == Kind.WAYPOINT ? -e.order() : 0)
            .thenComparing(byDist);
         case PROGRESS -> Comparator.comparingInt((Entry e) -> e.kind() == Kind.SCHEMATIC ? 0 : 1)
            .thenComparingDouble((Entry e) -> e.progress() < 0.0 ? 2.0 : -e.progress())
            .thenComparing(byDist);
         default -> byDist;
      };
      out.sort(order);
      this.depth = java.util.Map.of();
      this.branches = java.util.Set.of();
      if (this.treeMode()) {
         out = this.tree(out);
      }
      this.view = out;
      if (wasVisible) {
         this.revealSelected(false);
      } else {
         this.scroll = Math.max(0, Math.min(Math.max(0, this.view.size() - this.rowCount()), this.scroll));
      }
   }

   /** Places as a tree: under the Places chip, while not searching. */
   private boolean treeMode() {
      return (this.filter == Filter.PLACES || this.filter == Filter.GENERATED) && this.searchQuery.isBlank();
   }

   /** Parts right under their place (in the current order), indented; folded places hide their parts. */
   private List<Entry> tree(List<Entry> sorted) {
      java.util.Map<String, Entry> byRef = new java.util.HashMap<>();
      for (Entry e : sorted) {
         byRef.put(e.ref(), e);
      }
      java.util.Map<String, List<Entry>> children = new java.util.HashMap<>();
      List<Entry> roots = new ArrayList<>();
      for (Entry e : sorted) {
         dev.aell.voxymapaddon.client.objects.MapObject object = dev.aell.voxymapaddon.client.objects.MapObjectStore.get(e.ref());
         String parent = object == null ? null : object.parentId;
         if (parent != null && byRef.containsKey(parent)) {
            children.computeIfAbsent(parent, k -> new ArrayList<>()).add(e);
         } else {
            roots.add(e);
         }
      }
      List<Entry> out = new ArrayList<>();
      java.util.Map<String, Integer> depths = new java.util.HashMap<>();
      java.util.Set<String> hasParts = new java.util.HashSet<>();
      java.util.Set<String> seen = new java.util.HashSet<>();
      java.util.ArrayDeque<Object[]> stack = new java.util.ArrayDeque<>();
      for (int i = roots.size() - 1; i >= 0; i--) {
         stack.push(new Object[]{roots.get(i), 0});
      }
      while (!stack.isEmpty()) {
         Object[] top = stack.pop();
         Entry e = (Entry)top[0];
         int d = (Integer)top[1];
         if (!seen.add(e.ref())) {
            continue;
         }
         out.add(e);
         depths.put(e.id(), d);
         List<Entry> parts = children.get(e.ref());
         if (parts != null && !parts.isEmpty()) {
            hasParts.add(e.id());
            if (!this.collapsed.contains(e.ref())) {
               for (int i = parts.size() - 1; i >= 0; i--) {
                  stack.push(new Object[]{parts.get(i), d + 1});
               }
            }
         }
      }
      this.depth = depths;
      this.branches = hasParts;
      return out;
   }

   private void toggleFold(Entry e) {
      if (!this.collapsed.remove(e.ref())) {
         this.collapsed.add(e.ref());
      }
      this.refresh();
   }

   private int rowCount() {
      return Math.min(LIST_ROWS, Math.max(1, this.view.size()));
   }

   private int indexOf(String id) {
      if (id != null) {
         for (int i = 0; i < this.view.size(); i++) {
            if (this.view.get(i).id().equals(id)) {
               return i;
            }
         }
      }

      return -1;
   }

   /** Прокручивает так, чтобы выбранная строка была на виду; при открытии ставит её в окно, даже если была далеко. */
   private void revealSelected(boolean force) {
      int index = this.indexOf(this.host.selectedObjectId());
      int rows = this.rowCount();
      if (index >= 0 && (force || index < this.scroll || index >= this.scroll + rows)) {
         if (index < this.scroll) {
            this.scroll = index;
         } else if (index >= this.scroll + rows) {
            this.scroll = index - rows + 1;
         }
      }

      this.scroll = Math.max(0, Math.min(Math.max(0, this.view.size() - rows), this.scroll));
   }

   private void setFilter(Filter value) {
      this.filter = value;
      VoxyMapSettings.setObjectsFilter(value.name().toLowerCase(Locale.ROOT));
      this.scroll = 0;
      this.refresh();
   }

   private void cycleSort() {
      List<Sort> modes = new ArrayList<>(List.of(Sort.NEAREST, Sort.NAME, Sort.TYPE, Sort.RECENT));
      if (this.filter == Filter.SCHEMATICS) {
         modes.add(Sort.PROGRESS);
      }

      int index = modes.indexOf(this.effectiveSort());
      this.sort = modes.get((index + 1) % modes.size());
      VoxyMapSettings.setObjectsSort(this.sort.name().toLowerCase(Locale.ROOT));
      this.refresh();
   }

   private List<Act> actions(Entry e) {
      List<Act> acts = new ArrayList<>();
      switch (e.kind()) {
         case WAYPOINT -> {
            WaypointManager.Waypoint wp = e.waypoint();
            if (this.host.routeAvailable()) {
               acts.add(new Act(Icons.ROUTE, null, t("screen.voxymapaddon.waypoint.route"), false, false, () -> this.host.routeTo(wp)));
            }

            acts.add(new Act(null, "✎", t("screen.voxymapaddon.objects.edit"), false, false, () -> this.host.editWaypoint(wp)));
            acts.add(new Act(Icons.CLOSE, null, t("screen.voxymapaddon.objects.delete"), false, true, () -> this.confirmId = e.id()));
         }
         case PLAYER -> {
            if (!e.local() && e.uuid() != null) {
               boolean following = this.host.following(e.id());
               acts.add(new Act(Icons.PIN, null, t(following ? "screen.voxymapaddon.objects.follow_off" : "screen.voxymapaddon.objects.follow"),
                  following, false, () -> this.host.toggleFollow(e.id())));
               if (this.host.focusAvailable()) {
                  acts.add(new Act(Icons.SEARCH, null, t("screen.voxymapaddon.focus.on"), false, false, () -> this.host.focusPlayer(e.uuid(), e.name())));
               }

               acts.add(new Act(e.hidden() ? Icons.EYE_OFF : Icons.EYE, null,
                  t(e.hidden() ? "screen.voxymapaddon.focus.unhide" : "screen.voxymapaddon.focus.hide"), e.hidden(), false,
                  () -> this.host.toggleHidden(e.uuid())));
            }
         }
         case MAP_MARK -> acts.add(new Act(Icons.CLOSE, null, t("screen.voxymapaddon.objects.delete"), false, true, () -> this.confirmId = e.id()));
         case PLACE, GENERATED -> {
            if (this.host.routeAvailable()) {
               acts.add(new Act(Icons.ROUTE, null, t("screen.voxymapaddon.waypoint.route"), false, false, () -> this.host.routeToPlace(e)));
            }
            acts.add(new Act(null, "+", t("screen.voxymapaddon.objects.add_part"), false, false, () -> {
               this.close();
               this.host.addPlacePart(e.ref());
            }));
            acts.add(new Act(null, "✎", t("screen.voxymapaddon.objects.edit"), false, false, () -> {
               this.close();
               this.host.editPlace(e.ref());
            }));
            acts.add(new Act(Icons.CLOSE, null, t("screen.voxymapaddon.objects.delete"), false, true, () -> this.confirmId = e.id()));
         }
         case SCHEMATIC -> {
            acts.add(new Act(Icons.LAYERS, null, t("screen.voxymapaddon.objects.select"), false, false, () -> this.host.selectSchematic(e.ref())));
            acts.add(new Act(null, "✎", t("screen.voxymapaddon.objects.edit"), false, false, () -> this.host.editSchematic(e.ref())));
         }
         default -> {
         }
      }

      return acts;
   }

   private static String distText(double dist) {
      return dist >= 1000.0 ? String.format(Locale.ROOT, "%.1fкм", dist / 1000.0) : Math.round(dist) + "м";
   }

   // ------------------------------------------------------------------ рисование

   /** Рисуется последним, поверх остального интерфейса (после g.nextStratum()). */
   public void render(GuiGraphicsExtractor g, int mx, int my, float delta, int screenWidth, int screenHeight) {
      this.fx.frame();
      // в ванильном дизайне список открывается мгновенно
      this.animValue = UiStyles.current().vanilla() ? (this.open ? 1.0F : 0.0F) : this.fx.glide("open", this.open ? 1.0F : 0.0F, OPEN_ANIM_MS, 0.0F);
      this.hits.clear();
      this.tip = null;
      if (this.animValue <= 0.0F && !this.open) {
         this.lw = this.lh = 0;
         return;
      }

      if (this.open && System.nanoTime() - this.lastRefreshNanos >= REFRESH_NANOS) {
         this.refresh();
      }

      this.screenW = screenWidth;
      this.screenH = screenHeight;
      UiStyle st = UiStyles.current();
      float a = Math.max(0.0F, Math.min(1.0F, this.animValue));
      float ea = Fx.inOut(a);
      float alpha = ea;
      boolean settled = this.open && a > 0.6F;
      Font font = this.mc.font;
      int rows = this.rowCount();
      int w = Math.min(LIST_W, screenWidth - this.anchorX - 8);
      int x = this.anchorX;
      int y = this.anchorY + 2;
      // поиск + чипы + строки + «Метка здесь» + отступы
      boolean van = st.vanilla();
      // у ванильной подсказки рамка с отступом 4 px
      int p0 = van ? 4 : 3;
      int p1 = van ? 4 : 6;
      int fullH = p0 + ITEM_H + 2 + CHIP_H + 2 + rows * ITEM_H + 2 + ITEM_H + p1;
      int h = Math.max(4, Math.round(fullH * ea));
      this.lx = x;
      this.ly = y;
      this.lw = w;
      this.lh = h;
      if (van) {
         st.popup(g, x, y, w, h, alpha);
      } else {
         st.tooltip(g, x, y, w, h, alpha);
      }

      g.enableScissor(x, y, x + w, y + h);

      int textDy = (ITEM_H - 8) / 2;
      int cText = st.color(UiStyle.Role.TEXT);
      int cMuted = st.color(UiStyle.Role.MUTED);
      int cFaint = st.color(UiStyle.Role.FAINT);
      int cAccent = st.color(UiStyle.Role.ACCENT);

      // 1. поиск и кнопка сортировки
      int sy = y + p0;
      String sortLabel = t("screen.voxymapaddon.objects.sort." + this.effectiveSort().key);
      int sortW = 22 + font.width(sortLabel);
      int sortX = x + w - 4 - sortW;
      int fieldW = sortX - 3 - (x + 4);
      boolean sOver = settled && mx >= x + 4 && mx < x + 4 + fieldW && my >= sy && my < sy + ITEM_H;
      float sh = st.ease(this.fx, "search", this.searchFocused || sOver ? 1.0F : 0.0F, Ui.HOVER_MS);
      st.field(g, x + 4, sy, fieldW, ITEM_H, sh, alpha);
      Icons.SEARCH.draw(g, x + 8, sy + (ITEM_H - 9) / 2, Ui.withAlpha(cFaint, alpha));
      if (this.searchQuery.isEmpty() && !this.searchFocused) {
         st.text(g, font, t("screen.voxymapaddon.objects.search_all"), x + 21, sy + textDy, cFaint, alpha);
      } else {
         String cursor = this.searchFocused && (System.currentTimeMillis() / 450) % 2 == 0 ? (van ? "_" : "▎") : "";
         st.text(g, font, ellipsize(font, this.searchQuery, fieldW - 24) + cursor, x + 21, sy + textDy, cText, alpha);
      }

      boolean bOver = settled && mx >= sortX && mx < sortX + sortW && my >= sy && my < sy + ITEM_H;
      float bh = st.ease(this.fx, "sort", bOver ? 1.0F : 0.0F, Ui.HOVER_MS);
      st.button(g, sortX, sy, sortW, ITEM_H, bh, 0.0F, true, alpha);
      int sortColor = st.labelColor(bh, 0.0F, true);
      Icons.SORT.draw(g, sortX + 5, sy + (ITEM_H - 9) / 2, Ui.withAlpha(sortColor, alpha));
      st.text(g, font, sortLabel, sortX + 17, sy + textDy, sortColor, alpha);
      if (settled) {
         this.hits.add(new Hit(x + 4, sy, x + 4 + fieldW, sy + ITEM_H, () -> this.searchFocused = true, null, true));
         this.hits.add(new Hit(sortX, sy, sortX + sortW, sy + ITEM_H, this::cycleSort, null));
         if (bOver) {
            this.setTip(Component.translatable("screen.voxymapaddon.objects.sort.tip", sortLabel).getString(), mx, my);
         }
      }

      // 2. чипы фильтров: пустые и недоступные скрыты, активный виден всегда
      int cy = sy + ITEM_H + 2;
      int cx = x + 4;
      List<Filter> chips = new ArrayList<>();
      for (Filter f : Filter.values()) {
         if (f == Filter.ALL || f == this.filter || this.hasKind(f.kind)) {
            chips.add(f);
         }
      }

      int pad = 6;
      int need = 0;
      for (Filter f : chips) {
         need += font.width(t("screen.voxymapaddon.objects.filter." + f.key)) + pad * 2 + 2;
      }

      if (need > w - 8) {
         pad = 3;
      }

      for (Filter f : chips) {
         String label = t("screen.voxymapaddon.objects.filter." + f.key);
         int cw = font.width(label) + pad * 2;
         boolean on = f == this.filter;
         boolean over = settled && mx >= cx && mx < cx + cw && my >= cy && my < cy + CHIP_H;
         float onK = st.ease(this.fx, "chip" + f, on ? 1.0F : 0.0F, Ui.HOVER_MS);
         float hv = st.ease(this.fx, "chipH" + f, over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (van) {
            // ванильная вкладка: выбранная — button_disabled с белой чертой
            st.selectedButton(g, font, cx, cy, cw, CHIP_H, label, hv, on, true, alpha);
         } else {
            st.chip(g, cx, cy, cw, CHIP_H, onK, hv, alpha);
            st.text(g, font, label, cx + pad, cy + (CHIP_H - 8) / 2, st.labelColor(hv, onK, true), alpha);
         }

         if (settled) {
            this.hits.add(new Hit(cx, cy, cx + cw, cy + CHIP_H, () -> this.setFilter(f), null));
         }

         cx += cw + 2;
      }

      // 3. строки объектов
      int top = cy + CHIP_H + 2;
      int maxFirst = Math.max(0, this.view.size() - rows);
      this.scroll = Math.max(0, Math.min(maxFirst, this.scroll));
      if (this.view.isEmpty()) {
         String text = t(this.all.isEmpty() ? "screen.voxymapaddon.objects.empty" : "screen.voxymapaddon.waypoints.not_found");
         st.text(g, font, text, x + 10, top + textDy, cFaint, alpha);
      }

      String selectedId = this.host.selectedObjectId();
      double px = this.host.playerX();
      double pz = this.host.playerZ();
      int sbW = this.view.size() > rows ? st.scrollbarWidth() + 2 : 0;
      for (int i = 0; i < rows && this.scroll + i < this.view.size(); i++) {
         Entry e = this.view.get(this.scroll + i);
         int ry = top + i * ITEM_H;
         int rw = w - 8 - sbW;
         int rx = x + 4;
         boolean over = settled && mx >= rx && mx < rx + rw && my >= ry && my < ry + ITEM_H;
         boolean confirming = e.id().equals(this.confirmId);
         float hv = st.ease(this.fx, "row" + e.id(), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (confirming) {
            if (van) {
               g.fill(rx, ry, rx + rw, ry + ITEM_H, Ui.withAlpha(Ui.withAlpha(st.color(UiStyle.Role.DANGER), 0.25F), alpha));
            } else {
               Shape.fill(g, rx, ry, rw, ITEM_H, Ui.R_ROW, Ui.withAlpha(Ui.withAlpha(st.color(UiStyle.Role.DANGER), 0.25F), alpha));
            }
         } else if (e.id().equals(selectedId)) {
            st.rowSelected(g, rx, ry, rw, ITEM_H, alpha);
         } else if (hv > 0.01F) {
            st.rowHover(g, rx, ry, rw, ITEM_H, hv, alpha);
         }

         // цветной квадрат объекта с гранями канона (верх светлее, свет слева); у разметки карт — значок карты
         int c = e.color() & 0xFFFFFF;
         boolean treeRow = this.treeMode();
         int indent = treeRow ? 10 * this.depth.getOrDefault(e.id(), 0) : 0;
         int gx = rx + 6 + indent + (treeRow ? 6 : 0);
         int gy = ry + 5;
         if (e.kind() == Kind.MAP_MARK) {
            MapIcon.draw(g, gx - 2, gy - 2, 12);
         } else {
            g.fill(gx, gy, gx + 8, gy + 8, Ui.withAlpha(Ui.mix(0xFF000000 | c, 0xFF000000, 0.18F), alpha));
            g.fill(gx, gy, gx + 4, gy + 8, Ui.withAlpha(0xFF000000 | c, alpha));
            g.fill(gx, gy, gx + 8, gy + 2, Ui.withAlpha(Ui.mix(0xFF000000 | c, 0xFFFFFFFF, 0.25F), alpha));
         }

         int ry8 = ry + textDy;
         int nameX = gx + 14;
         boolean branch = treeRow && this.branches.contains(e.id());
         if (branch) {
            boolean folded = this.collapsed.contains(e.ref());
            st.text(g, font, folded ? "▸" : "▾", rx + 3 + indent, ry8, cMuted, alpha);
         }
         if (confirming) {
            // подтверждение: «Удалить?» [✓] [✕]
            int yesX = rx + rw - ICON_W * 2 - 4;
            int noX = rx + rw - ICON_W - 2;
            st.text(g, font, ellipsize(font, t("screen.voxymapaddon.waypoints.delete_confirm"), yesX - nameX - 4), nameX, ry8, cText, alpha);
            boolean yesOver = settled && mx >= yesX && mx < yesX + ICON_W && my >= ry && my < ry + ITEM_H;
            boolean noOver = settled && mx >= noX && mx < noX + ICON_W && my >= ry && my < ry + ITEM_H;
            if (van) {
               st.labelButton(g, font, yesX, ry, ICON_W, ITEM_H, "✓", yesOver ? 1.0F : 0.0F, true, alpha);
               st.labelButton(g, font, noX, ry, ICON_W, ITEM_H, "✕", noOver ? 1.0F : 0.0F, true, alpha);
            } else {
               st.centered(g, font, "✓", yesX + ICON_W / 2, ry8, yesOver ? RED : cMuted, alpha);
               st.centered(g, font, "✕", noX + ICON_W / 2, ry8, noOver ? cText : cMuted, alpha);
            }
            if (settled) {
               WaypointManager.Waypoint wp = e.waypoint();
               this.hits.add(new Hit(yesX, ry, yesX + ICON_W, ry + ITEM_H, () -> {
                  this.confirmId = null;
                  // the row below takes over the selection (the one above when the last row goes), as in a file list
                  int at = this.view.indexOf(e);
                  String nextId = null;
                  if (at >= 0 && at + 1 < this.view.size()) {
                     nextId = this.view.get(at + 1).id();
                  } else if (at > 0) {
                     nextId = this.view.get(at - 1).id();
                  }
                  if (e.kind() == Kind.MAP_MARK) {
                     this.host.deleteMapMark(e.ref());
                  } else if (e.kind() == Kind.PLACE || e.kind() == Kind.GENERATED) {
                     this.host.deletePlace(e.ref());
                  } else if (wp != null) {
                     this.host.deleteWaypoint(wp);
                  }

                  this.refresh();
                  if (nextId != null) {
                     int next = this.indexOf(nextId);
                     if (next >= 0) {
                        Entry pick = this.view.get(next);
                        this.host.selectObject(pick);
                        this.host.centerEntry(pick);
                        this.revealSelected(false);
                     }
                  }
               }, null));
               this.hits.add(new Hit(noX, ry, noX + ICON_W, ry + ITEM_H, () -> this.confirmId = null, null));
               this.hits.add(new Hit(rx, ry, rx + rw, ry + ITEM_H, () -> this.confirmId = null, null));
            }

            continue;
         }

         String distStr = distText(Math.sqrt(dist2(e, px, pz)));
         if (e.kind() == Kind.SCHEMATIC && e.progress() >= 0.0) {
            distStr = Math.round(e.progress() * 100.0) + "% · " + distStr;
         }

         int distW = font.width(distStr);
         List<Act> acts = this.actions(e);
         int iconsX = rx + rw - ICON_W * acts.size() - 4;
         // при наведении вместо расстояния — действия строки
         if (hv > 0.01F) {
            for (int k = 0; k < acts.size(); k++) {
               Act act = acts.get(k);
               int ax = iconsX + k * ICON_W;
               boolean aOver = settled && mx >= ax && mx < ax + ICON_W && my >= ry && my < ry + ITEM_H;
               int col = aOver ? (act.danger() ? RED : cAccent) : act.active() ? cAccent : cMuted;
               if (van) {
                  // ванильные кнопки действий строки
                  float av = aOver ? 1.0F : 0.0F;
                  if (act.icon() != null) {
                     st.iconButton(g, ax, ry + 1, ICON_W, ITEM_H - 2, act.icon(), av, act.active() ? 1.0F : 0.0F, true, alpha * hv);
                  } else {
                     st.labelButton(g, font, ax, ry + 1, ICON_W, ITEM_H - 2, act.glyph(), av, true, alpha * hv);
                  }
               } else if (act.icon() != null) {
                  act.icon().draw(g, ax + (ICON_W - 9) / 2, ry + (ITEM_H - 9) / 2, Ui.withAlpha(col, alpha * hv));
               } else {
                  st.centered(g, font, act.glyph(), ax + ICON_W / 2, ry8, col, alpha * hv);
               }

               if (settled) {
                  this.hits.add(new Hit(ax, ry, ax + ICON_W, ry + ITEM_H, act.run(), null));
                  if (aOver) {
                     this.setTip(act.tip(), mx, my);
                  }
               }
            }
         }

         st.text(g, font, distStr, rx + rw - distW - 6, ry8, cFaint, alpha * (1.0F - hv));
         int nameW = (hv > 0.5F && !acts.isEmpty() ? iconsX : rx + rw - distW - 6) - nameX - 4;
         st.text(g, font, ellipsize(font, e.name(), nameW), nameX, ry8, e.hidden() ? cFaint : cText, alpha);
         if (settled) {
            Runnable alt = e.kind() == Kind.WAYPOINT ? () -> this.host.editWaypoint(e.waypoint())
               : e.kind() == Kind.PLACE || e.kind() == Kind.GENERATED ? () -> {
                  this.close();
                  this.host.editPlace(e.ref());
               } : null;
            this.hits.add(new Hit(rx, ry, rx + rw, ry + ITEM_H, () -> {
               this.host.selectObject(e);
               this.host.centerEntry(e);
            }, alt));
            if (branch) {
               // the fold arrow, over the row's own click
               this.hits.add(new Hit(rx, ry, rx + 10 + indent, ry + ITEM_H, () -> this.toggleFold(e), null));
            }
         }
      }

      // полоса прокрутки
      if (this.view.size() > rows) {
         int trackH = rows * ITEM_H;
         int thumbH = Math.max(8, trackH * rows / this.view.size());
         int thumbY = top + (trackH - thumbH) * this.scroll / Math.max(1, maxFirst);
         st.scrollbar(g, x + w - st.scrollbarWidth() - 2, top, top + trackH, thumbY, thumbH, alpha);
      }

      // 4. «+ Метка здесь»
      int ay = top + rows * ITEM_H + 2;
      boolean places = this.filter == Filter.PLACES;
      String addLabel = "+ " + t(places ? "screen.voxymapaddon.objects.place_here" : "screen.voxymapaddon.waypoints.add_here");
      boolean aOver = settled && mx >= x + 4 && mx < x + w - 4 && my >= ay && my < ay + ITEM_H;
      float ah = st.ease(this.fx, "add", aOver ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (van) {
         st.labelButton(g, font, x + 4, ay, w - 8, ITEM_H, addLabel, ah, true, alpha);
      } else {
         st.rowHover(g, x + 4, ay, w - 8, ITEM_H, ah, alpha);
         st.text(g, font, addLabel, x + 10, ay + textDy, Ui.mix(cMuted, cAccent, ah), alpha);
      }
      if (settled) {
         this.hits.add(new Hit(x + 4, ay, x + w - 4, ay + ITEM_H, () -> {
            this.close();
            if (places) {
               this.host.addPlaceHere();
            } else {
               this.host.addWaypointHere();
            }
         }, null));
      }

      g.disableScissor();
      if (this.tip != null && settled) {
         int tw = font.width(this.tip) + 8;
         int tx = Math.max(2, Math.min(this.screenW - tw - 2, this.tipX - tw / 2));
         if (van) {
            // ванильная подсказка: рамка с отступом 4 px, высота 16
            int ty = Math.min(this.screenH - 18, this.tipY + 14);
            st.popup(g, tx, ty, tw, 16, 1.0F);
            st.text(g, font, this.tip, tx + 4, ty + 4, cText, 1.0F);
         } else {
            int ty = Math.min(this.screenH - 14, this.tipY + 14);
            st.tooltip(g, tx, ty, tw, 13, 1.0F);
            st.text(g, font, this.tip, tx + 4, ty + 3, cText, 1.0F);
         }
      }
   }

   private void setTip(String text, int mx, int my) {
      this.tip = text;
      this.tipX = mx;
      this.tipY = my;
   }

   // ------------------------------------------------------------------ ввод

   /** Ванильный щелчок активации (в Aell — тишина). */
   private void sound() {
      UiStyles.current().click();
   }

   /** Щелчок внутри списка (снаружи его обрабатывает MapScreen и закрывает список). */
   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      if (!this.isVisible() || !this.contains(mouseX, mouseY)) {
         return false;
      }

      // пока список раскрывается или сворачивается, щелчок съедается без действия
      for (int i = this.hits.size() - 1; i >= 0; i--) {
         Hit hit = this.hits.get(i);
         if (hit.contains(mouseX, mouseY)) {
            if (button == 3 && hit.alt() != null) {
               // правая кнопка по строке метки — сразу правка
               hit.alt().run();
               this.sound();
               return true;
            }

            if (button != 1) {
               return true;
            }

            this.searchFocused = false;
            hit.click().run();
            if (!hit.silent()) {
               this.sound();
            }

            return true;
         }
      }

      if (button == 1) {
         this.searchFocused = false;
         this.confirmId = null;
      }

      return true;
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
      if (this.open && this.contains(mouseX, mouseY)) {
         this.scroll = Math.max(0, Math.min(Math.max(0, this.view.size() - this.rowCount()), this.scroll + (scrollY > 0 ? -1 : 1)));
         return true;
      }

      return false;
   }

   public boolean keyPressed(int keyCode, boolean hasControl) {
      if (!this.open) {
         return false;
      }

      if (keyCode == InputConstants.KEY_ESCAPE) {
         this.close();
         return true;
      }

      if (this.searchFocused) {
         if (keyCode == InputConstants.KEY_BACKSPACE) {
            if (!this.searchQuery.isEmpty()) {
               this.searchQuery = this.searchQuery.substring(0, this.searchQuery.length() - 1);
               this.scroll = 0;
               this.refresh();
            }

            return true;
         }

         if (hasControl && keyCode == InputConstants.KEY_V) {
            String clip = this.mc.keyboardHandler.getClipboard();
            if (clip != null) {
               this.searchQuery = (this.searchQuery + clip.replaceAll("[\\r\\n]", " ")).substring(0, Math.min(40, (this.searchQuery + clip).length()));
               this.scroll = 0;
               this.refresh();
            }

            return true;
         }

         if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
            this.searchFocused = false;
            return true;
         }
      }

      return false;
   }

   public boolean charTyped(int codePoint) {
      if (this.open && this.searchFocused && codePoint >= 32 && this.searchQuery.length() < 40) {
         this.searchQuery = this.searchQuery + new String(Character.toChars(codePoint));
         this.scroll = 0;
         this.refresh();
         return true;
      }

      return false;
   }
}
