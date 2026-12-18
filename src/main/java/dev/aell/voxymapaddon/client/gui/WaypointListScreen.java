package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.DimensionLinks;
import dev.aell.voxymapaddon.client.map.WaypointChatShare;
import dev.aell.voxymapaddon.client.map.WaypointDisplay;
import dev.aell.voxymapaddon.client.map.WaypointLabels;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.map.WaypointPrefs;
import dev.aell.voxymapaddon.client.map.WaypointText;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

public final class WaypointListScreen extends Screen {
   private static final int TITLE_BAR_HEIGHT = 28;
   private static final int TOOLBAR_HEIGHT = 28;
   private static final int FOOTER_HEIGHT = 36;
   private static final int ROW_HEIGHT = 30;
   private static final int CONTROL_HEIGHT = 20;
   private static final int MAX_CONTENT_WIDTH = 520;
   private static final int SIDE_GUTTER = 16;
   private static final int SCROLL_STEP = 30;
   private static final int ICON_SIZE = 16;
   private static WaypointListScreen.Sort sort = WaypointListScreen.Sort.DISTANCE;
   private final Screen parent;
   private final String worldId;
   private final List<WaypointListScreen.Row> rows = new ArrayList<>();
   private EditBox searchBox;
   private String query = "";
   private String pendingDeleteId;
   private Component status;
   private int contentLeft;
   private int contentWidth;
   private int viewportTop;
   private int viewportBottom;
   private int contentHeight;
   private int scroll;
   private int totalWaypoints;

   public WaypointListScreen(Screen parent, String worldId) {
      super(Component.translatable("screen.voxymapaddon.waypoints.title"));
      this.parent = parent;
      this.worldId = worldId;
   }

   protected void init() {
      this.rows.clear();
      this.contentWidth = Math.min(520, this.width - 32);
      this.contentLeft = (this.width - this.contentWidth) / 2;
      this.viewportTop = 60;
      this.viewportBottom = this.height - 36;
      int toolbarY = 32;
      int sortW = Math.min(110, this.contentWidth / 5);
      int addW = Math.min(110, this.contentWidth / 5);
      int importW = Math.min(90, this.contentWidth / 6);
      int searchW = this.contentWidth - sortW - addW - importW - 12;
      this.searchBox = (EditBox)this.addRenderableWidget(
         new EditBox(this.font, this.contentLeft, toolbarY, searchW, 20, Component.translatable("screen.voxymapaddon.objects.search"))
      );
      this.searchBox.setHint(Component.translatable("screen.voxymapaddon.objects.search"));
      this.searchBox.setValue(this.query);
      this.searchBox.setResponder(value -> {
         if (!value.equals(this.query)) {
            this.query = value;
            this.rebuildRowsKeepingSearchFocus();
         }
      });
      this.addRenderableWidget(Button.builder(this.sortLabel(), pressed -> {
         sort = sort == WaypointListScreen.Sort.DISTANCE ? WaypointListScreen.Sort.NAME : WaypointListScreen.Sort.DISTANCE;
         this.rebuildRowsKeepingSearchFocus();
      }).bounds(this.contentLeft + searchW + 4, toolbarY, sortW, 20).build());
      Button add = (Button)this.addRenderableWidget(
         Button.builder(Component.translatable("screen.voxymapaddon.waypoints.add_here"), pressed -> this.openAddHere())
            .bounds(this.contentLeft + searchW + sortW + 8, toolbarY, addW, 20)
            .build()
      );
      Button importButton = (Button)this.addRenderableWidget(
         Button.builder(Component.translatable("screen.voxymapaddon.import.open"), pressed -> {
               if (this.minecraft != null) {
                  this.minecraft.setScreenAndShow(new WaypointImportScreen(this, this.worldId));
               }
            })
            .bounds(this.contentLeft + this.contentWidth - importW, toolbarY, importW, 20)
            .tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.import.tooltip")))
            .build()
      );
      importButton.active = this.worldId != null;
      add.active = this.worldId != null && this.minecraft != null && this.minecraft.player != null;
      this.addRenderableWidget(
         Button.builder(Component.translatable("gui.done"), pressed -> this.onClose()).bounds(this.width / 2 - 100, this.height - 28, 200, 20).build()
      );
      List<WaypointListScreen.Listed> waypoints = new ArrayList<>();
      if (this.worldId != null) {
         for (WaypointManager.Waypoint waypoint : WaypointManager.forWorld(this.worldId)) {
            waypoints.add(new WaypointListScreen.Listed(waypoint, waypoint, this.worldId, null));
         }

         if (this.minecraft != null) {
            for (DimensionLinks.Foreign foreign : DimensionLinks.foreignWaypoints(this.minecraft)) {
               waypoints.add(new WaypointListScreen.Listed(foreign.original(), foreign.local(), foreign.sourceWorldId(), foreign.source()));
            }
         }
      }

      this.totalWaypoints = waypoints.size();
      int buttonW = Math.max(40, Math.min(60, (this.contentWidth / 2 - 12) / 4));
      int buttonsLeft = this.contentLeft + this.contentWidth - (buttonW * 4 + 12) - 4;
      int top = 0;

      for (WaypointListScreen.Listed listed : this.sorted(this.filtered(waypoints))) {
         boolean editable = WaypointManager.editable(listed.worldId(), listed.original());
         Button edit = (Button)this.addRenderableWidget(
            Button.builder(Component.translatable("screen.voxymapaddon.objects.edit"), pressed -> this.openEdit(listed)).bounds(buttonsLeft, 0, buttonW, 20).build()
         );
         Button share = (Button)this.addRenderableWidget(
            Button.builder(Component.translatable("screen.voxymapaddon.waypoints.share"), pressed -> this.share(listed))
               .bounds(buttonsLeft + buttonW + 4, 0, buttonW, 20)
               .tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.waypoints.share.tooltip")))
               .build()
         );
         Button visibility = (Button)this.addRenderableWidget(
            Button.builder(this.visibilityLabel(listed.original()), pressed -> this.cycleVisibility(listed, pressed))
               .bounds(buttonsLeft + (buttonW + 4) * 2, 0, buttonW, 20)
               .tooltip(this.visibilityTooltip(listed.original()))
               .build()
         );
         Button delete = (Button)this.addRenderableWidget(
            Button.builder(this.deleteLabel(listed.original()), pressed -> this.delete(listed)).bounds(buttonsLeft + (buttonW + 4) * 3, 0, buttonW, 20).build()
         );
         edit.active = editable;
         delete.active = editable;
         if (!editable) {
            Tooltip readOnly = Tooltip.create(Component.translatable("message.voxymapaddon.waypoint.read_only"));
            edit.setTooltip(readOnly);
            delete.setTooltip(readOnly);
         }

         this.rows.add(new WaypointListScreen.Row(listed, top, edit, share, visibility, delete));
         top += 30;
      }

      this.contentHeight = top;
      this.scroll = this.clampScroll(this.scroll);
      this.layoutRows();
   }

   private void rebuildRowsKeepingSearchFocus() {
      this.rebuildWidgets();
      this.setFocused(this.searchBox);
   }

   private List<WaypointListScreen.Listed> filtered(List<WaypointListScreen.Listed> waypoints) {
      String needle = this.query.trim().toLowerCase(Locale.ROOT);
      return needle.isEmpty() ? waypoints : waypoints.stream().filter(listed -> listed.local().name().toLowerCase(Locale.ROOT).contains(needle)).toList();
   }

   private List<WaypointListScreen.Listed> sorted(List<WaypointListScreen.Listed> waypoints) {
      List<WaypointListScreen.Listed> copy = new ArrayList<>(waypoints);
      Player player = this.minecraft == null ? null : this.minecraft.player;
      if (sort == WaypointListScreen.Sort.DISTANCE && player != null) {
         copy.sort(Comparator.comparingDouble(listed -> distance(player, listed.local())));
      } else {
         copy.sort(Comparator.comparing(listed -> listed.local().name().toLowerCase(Locale.ROOT)));
      }

      return copy;
   }

   private static double distance(Player player, WaypointManager.Waypoint waypoint) {
      return Math.sqrt(player.distanceToSqr(waypoint.x(), waypoint.y(), waypoint.z()));
   }

   private Component sortLabel() {
      return Component.translatable(sort.translationKey);
   }

   private Component deleteLabel(WaypointManager.Waypoint waypoint) {
      return waypoint.id().equals(this.pendingDeleteId)
         ? Component.translatable("screen.voxymapaddon.waypoints.confirm_delete").withStyle(ChatFormatting.RED)
         : Component.translatable("screen.voxymapaddon.objects.delete");
   }

   private Component visibilityLabel(WaypointManager.Waypoint waypoint) {
      return Component.translatable(WaypointPrefs.display(waypoint.id()).shortTranslationKey());
   }

   private Tooltip visibilityTooltip(WaypointManager.Waypoint waypoint) {
      WaypointDisplay display = WaypointPrefs.display(waypoint.id());
      return Tooltip.create(
         Component.translatable("screen.voxymapaddon.waypoint.display", new Object[]{Component.translatable(display.translationKey())})
            .append("\n")
            .append(Component.translatable(display.tooltipTranslationKey()))
            .append("\n")
            .append(Component.translatable("screen.voxymapaddon.waypoints.display_cycle"))
      );
   }

   private void cycleVisibility(WaypointListScreen.Listed listed, Button button) {
      String id = listed.original().id();
      WaypointPrefs.setDisplay(id, WaypointPrefs.display(id).next());
      button.setMessage(this.visibilityLabel(listed.original()));
      button.setTooltip(this.visibilityTooltip(listed.original()));
   }

   private void delete(WaypointListScreen.Listed listed) {
      WaypointManager.Waypoint waypoint = listed.original();
      if (waypoint.id().equals(this.pendingDeleteId)) {
         this.pendingDeleteId = null;
         WaypointManager.remove(listed.worldId(), waypoint.id());
         this.status = Component.translatable("screen.voxymapaddon.waypoints.deleted", new Object[]{waypoint.name()});
         this.rebuildWidgets();
      } else {
         this.pendingDeleteId = waypoint.id();

         for (WaypointListScreen.Row row : this.rows) {
            row.delete().setMessage(this.deleteLabel(row.listed().original()));
         }
      }
   }

   private void share(WaypointListScreen.Listed listed) {
      WaypointManager.Waypoint waypoint = listed.original();
      boolean sent = listed.source() == null
         ? WaypointChatShare.send(this.minecraft, waypoint)
         : WaypointChatShare.send(this.minecraft, waypoint, listed.source());
      this.status = sent
         ? Component.translatable("screen.voxymapaddon.waypoints.shared", new Object[]{waypoint.name()})
         : Component.translatable("screen.voxymapaddon.waypoints.share_failed");
   }

   private void openEdit(WaypointListScreen.Listed listed) {
      if (this.minecraft != null) {
         this.minecraft.setScreenAndShow(WaypointEditScreen.edit(this, listed.worldId(), listed.original()));
      }
   }

   private void openAddHere() {
      if (this.minecraft != null && this.minecraft.player != null && this.worldId != null) {
         Player player = this.minecraft.player;
         this.minecraft.setScreenAndShow(WaypointEditScreen.create(this, this.worldId, player.getX(), player.getY(), player.getZ()));
      }
   }

   private int viewportHeight() {
      return Math.max(1, this.viewportBottom - this.viewportTop);
   }

   private int maxScroll() {
      return Math.max(0, this.contentHeight - this.viewportHeight());
   }

   private int clampScroll(int requested) {
      return Math.max(0, Math.min(this.maxScroll(), requested));
   }

   private void layoutRows() {
      for (WaypointListScreen.Row row : this.rows) {
         int y = this.viewportTop + row.top() - this.scroll + 5;
         boolean inside = y >= this.viewportTop && y + 20 <= this.viewportBottom;

         for (Button button : List.of(row.edit(), row.share(), row.visibility(), row.delete())) {
            button.setY(y);
            button.setVisible(inside);
         }
      }
   }

   private void scrollTo(int requested) {
      this.scroll = this.clampScroll(requested);
      this.layoutRows();
   }

   public void setFocused(GuiEventListener focused) {
      super.setFocused(focused);
      if (focused != null) {
         for (WaypointListScreen.Row row : this.rows) {
            if (row.edit() == focused || row.share() == focused || row.visibility() == focused || row.delete() == focused) {
               if (row.top() < this.scroll) {
                  this.scrollTo(row.top());
               } else if (row.top() + 30 > this.scroll + this.viewportHeight()) {
                  this.scrollTo(row.top() + 30 - this.viewportHeight());
               }

               return;
            }
         }
      }
   }

   public void extractBackground(GuiGraphicsExtractor graphics) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = graphics.mouseX();
      int mouseY = graphics.mouseY();
      float tickDelta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      if (UiStyles.current().vanilla()) {
         // ваниль: размытый внутримировой фон меню
         super.extractBackground(graphics);
         return;
      }

      graphics.fill(0, 0, this.width, this.height, Ui.DIM);
   }

   public void extractRenderState(GuiGraphicsExtractor graphics) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = graphics.mouseX();
      int mouseY = graphics.mouseY();
      float tickDelta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      boolean vanilla = UiStyles.current().vanilla();
      if (vanilla) {
         // ваниль: список на внутримировом фоне между разделителями шапки и подвала
         UiStyles.current().bigPanel(graphics, 0, 28, this.width, this.viewportBottom - 28, 1.0F);
         UiStyles.current().headerSeparator(graphics, 0, 26, this.width, 1.0F);
         UiStyles.current().footerSeparator(graphics, 0, this.viewportBottom, this.width, 1.0F);
         graphics.centeredText(this.font, this.title, this.width / 2, 9, 0xFFFFFFFF);
      } else {
         graphics.fill(0, 0, this.width, 28, Ui.CHROME);
         graphics.fill(0, 27, this.width, 28, Ui.DIVIDER);
         graphics.centeredText(this.font, this.title, this.width / 2, 9, Ui.TEXT);
      }

      graphics.enableScissor(0, this.viewportTop, this.width, this.viewportBottom);
      Player player = this.minecraft == null ? null : this.minecraft.player;

      for (WaypointListScreen.Row row : this.rows) {
         int y = this.viewportTop + row.top() - this.scroll;
         if (y + 30 >= this.viewportTop && y <= this.viewportBottom) {
            this.drawRow(graphics, row, y, player);
         }
      }

      if (this.rows.isEmpty()) {
         this.drawEmptyState(graphics);
      }

      graphics.disableScissor();
      int maxScroll = this.maxScroll();
      if (maxScroll > 0) {
         int trackX = this.contentLeft + this.contentWidth + 6;
         int trackH = this.viewportHeight();
         int thumbH = Math.max(18, trackH * trackH / Math.max(1, this.contentHeight));
         int thumbY = this.viewportTop + (trackH - thumbH) * this.scroll / maxScroll;
         if (vanilla) {
            UiStyles.current().scrollbar(graphics, trackX, this.viewportTop, this.viewportTop + trackH, thumbY, thumbH, 1.0F);
         } else {
            graphics.fill(trackX, this.viewportTop, trackX + 2, this.viewportTop + trackH, Ui.TRACK);
            graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, Ui.THUMB);
         }
      }

      if (this.status != null) {
         graphics.text(this.font, this.status, this.contentLeft, this.height - 36 + 4, vanilla ? 0xFF55FF55 : Ui.ACCENT);
      }

      super.extractRenderState(graphics);
   }

   private void drawRow(GuiGraphicsExtractor graphics, WaypointListScreen.Row row, int y, Player player) {
      WaypointManager.Waypoint waypoint = row.waypoint();
      boolean vanilla = UiStyles.current().vanilla();
      boolean foreign = row.listed().source() != null;
      if (vanilla) {
         // ваниль: чёрная плашка строки с серой рамкой, как выбранная запись ванильного списка
         graphics.fill(this.contentLeft, y, this.contentLeft + this.contentWidth, y + 28, 0xFF000000);
         graphics.outline(this.contentLeft, y, this.contentWidth, 28, 0xFF808080);
      } else {
         Shape.fill(graphics, this.contentLeft, y, this.contentWidth, 28, Ui.R_ROW, Ui.PANEL);
         Shape.stroke(graphics, this.contentLeft, y, this.contentWidth, 28, Ui.R_ROW, 1.0F, Ui.EDGE);
         int barColor = foreign ? Ui.FOREIGN : (waypoint.temporary() ? Ui.CHANGED : (waypoint.shared() ? Ui.ON : Ui.ACCENT));
         graphics.fill(this.contentLeft, y + 2, this.contentLeft + 2, y + 26, barColor);
      }

      int iconX = this.contentLeft + 8;
      int iconY = y + 6;
      WaypointIcons.draw(graphics, this.font, iconX, iconY, 16, waypoint.color(), waypoint.initial(), foreign ? 153 : 255);
      int textX = iconX + 16 + 8;
      int textRight = row.edit().getX() - 8;
      boolean hidden = WaypointPrefs.hidden(row.listed().original().id());
      String tag = hidden
         ? Component.translatable("screen.voxymapaddon.waypoints.tag.hidden").getString()
         : (
            foreign
               ? WaypointLabels.dimensionName(row.listed().source())
               : (
                  waypoint.temporary()
                     ? Component.translatable("screen.voxymapaddon.waypoints.tag.temporary").getString()
                     : (waypoint.shared() ? Component.translatable("screen.voxymapaddon.waypoints.tag.shared").getString() : "")
               )
         );
      int tagWidth = tag.isEmpty() ? 0 : this.font.width(tag) + 6;
      graphics.text(this.font, this.fit(waypoint.name(), textRight - textX - tagWidth), textX, y + 5, vanilla ? (hidden ? 0xFF707070 : 0xFFFFFFFF) : (hidden ? Ui.TEXT_OFF : Ui.TEXT));
      if (!tag.isEmpty()) {
         int nameWidth = this.font.width(this.fit(waypoint.name(), textRight - textX - tagWidth));
         int tagColor = vanilla
            ? (hidden ? 0xFF707070 : (foreign ? 0xFFAAAAAA : (waypoint.temporary() ? 0xFFFFFF55 : 0xFF55FF55)))
            : (hidden ? Ui.TEXT_OFF : (foreign ? Ui.FOREIGN : (waypoint.temporary() ? Ui.CHANGED : Ui.ON)));
         graphics.text(this.font, tag, textX + nameWidth + 6, y + 5, tagColor);
      }

      String detail = (int)Math.floor(waypoint.x()) + ", " + (int)Math.floor(waypoint.y()) + ", " + (int)Math.floor(waypoint.z());
      if (player != null) {
         detail = detail + "  ·  " + WaypointLabels.distanceText(distance(player, waypoint));
      }

      graphics.text(this.font, this.fit(detail, textRight - textX), textX, y + 16, vanilla ? 0xFFA0A0A0 : Ui.TEXT_3);
   }

   private void drawEmptyState(GuiGraphicsExtractor graphics) {
      int centerY = (this.viewportTop + this.viewportBottom) / 2;
      boolean filtering = this.totalWaypoints > 0;
      Component headline = Component.translatable(filtering ? "screen.voxymapaddon.objects.empty" : "screen.voxymapaddon.waypoints.empty");
      boolean vanilla = UiStyles.current().vanilla();
      graphics.centeredText(this.font, headline, this.width / 2, centerY - 10, vanilla ? 0xFFFFFFFF : Ui.TEXT);
      if (!filtering) {
         graphics.centeredText(this.font, Component.translatable("screen.voxymapaddon.waypoints.empty_hint"), this.width / 2, centerY + 4, vanilla ? 0xFFA0A0A0 : Ui.TEXT_3);
      }
   }

   private String fit(String text, int maxWidth) {
      if (maxWidth <= 0) {
         return "";
      } else if (this.font.width(text) <= maxWidth) {
         return text;
      } else {
         String ellipsis = "...";
         int end = text.length();

         while (end > 0 && this.font.width(text.substring(0, end) + ellipsis) > maxWidth) {
            end--;
         }

         return text.substring(0, end) + ellipsis;
      }
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (scrollY != 0.0 && this.maxScroll() != 0) {
         this.scrollTo(this.scroll - (int)Math.signum(scrollY) * 30);
         return true;
      } else {
         return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
      }
   }

   public boolean keyPressed(KeyEvent event) {
      int key = event.key();
      if (key == 78) {
         this.scrollTo(this.scroll + this.viewportHeight());
         return true;
      } else if (key == 75) {
         this.scrollTo(this.scroll - this.viewportHeight());
         return true;
      } else {
         return super.keyPressed(event);
      }
   }

   public void onClose() {
      if (this.minecraft != null) {
         this.minecraft.setScreenAndShow(this.parent);
      }
   }

   public boolean isPauseScreen() {
      return false;
   }

   private record Listed(WaypointManager.Waypoint original, WaypointManager.Waypoint local, String worldId, WaypointText.Dimension source) {
   }

   private record Row(WaypointListScreen.Listed listed, int top, Button edit, Button share, Button visibility, Button delete) {
      WaypointManager.Waypoint waypoint() {
         return this.listed.local();
      }
   }

   public static enum Sort {
      DISTANCE("screen.voxymapaddon.waypoints.sort.distance"),
      NAME("screen.voxymapaddon.waypoints.sort.name");

      private final String translationKey;

      private Sort(String translationKey) {
         this.translationKey = translationKey;
      }
   }
}
