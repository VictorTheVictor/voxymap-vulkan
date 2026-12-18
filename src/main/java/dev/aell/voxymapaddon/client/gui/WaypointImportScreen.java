package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.WaypointChatShare;
import dev.aell.voxymapaddon.client.map.WaypointImport;
import dev.aell.voxymapaddon.client.map.WaypointLabels;
import dev.aell.voxymapaddon.client.map.WaypointText;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

public final class WaypointImportScreen extends Screen {
   private static final int TITLE_BAR_HEIGHT = 28;
   private static final int FOOTER_HEIGHT = 36;
   private static final int ROW_HEIGHT = 28;
   private static final int CONTROL_HEIGHT = 20;
   private static final int MAX_CONTENT_WIDTH = 520;
   private static final int SCROLL_STEP = 28;
   private final Screen parent;
   private final String worldId;
   private CompletableFuture<List<WaypointImport.Found>> scan;
   private List<WaypointImport.Found> found = List.of();
   private final List<WaypointImport.Found> imported = new ArrayList<>();
   private final List<WaypointImportScreen.Row> rows = new ArrayList<>();
   private WaypointImportScreen.State state = WaypointImportScreen.State.LOADING;
   private Component status;
   private int contentLeft;
   private int contentWidth;
   private int viewportTop;
   private int viewportBottom;
   private int contentHeight;
   private int scroll;

   public WaypointImportScreen(Screen parent, String worldId) {
      super(Component.translatable("screen.voxymapaddon.import.title"));
      this.parent = parent;
      this.worldId = worldId;
   }

   protected void init() {
      if (this.scan == null && this.minecraft != null) {
         this.scan = WaypointImport.scan(this.minecraft.gameDirectory.toPath());
      }

      this.rows.clear();
      this.contentWidth = Math.min(520, this.width - 32);
      this.contentLeft = (this.width - this.contentWidth) / 2;
      this.viewportTop = 48;
      this.viewportBottom = this.height - 36;
      this.addRenderableWidget(
         Button.builder(Component.translatable("gui.done"), pressed -> this.onClose()).bounds(this.width / 2 - 100, this.height - 28, 200, 20).build()
      );
      WaypointText.Dimension here = this.minecraft == null ? null : WaypointChatShare.currentDimension(this.minecraft);
      int buttonW = 90;
      int top = 0;

      for (WaypointImport.Found entry : this.found) {
         boolean sameDimension = entry.dimension() == here;
         boolean done = this.imported.contains(entry);
         Button button = (Button)this.addRenderableWidget(
            Button.builder(Component.translatable(done ? "screen.voxymapaddon.import.done" : "screen.voxymapaddon.import.button"), pressed -> this.importFound(entry))
               .bounds(this.contentLeft + this.contentWidth - buttonW - 4, 0, buttonW, 20)
               .build()
         );
         button.active = sameDimension && !done && this.worldId != null;
         if (!sameDimension) {
            button.setTooltip(
               Tooltip.create(Component.translatable("screen.voxymapaddon.import.other_dimension", new Object[]{WaypointLabels.dimensionName(entry.dimension())}))
            );
         }

         this.rows.add(new WaypointImportScreen.Row(entry, top, button));
         top += 28;
      }

      this.contentHeight = top;
      this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll));
      this.layoutRows();
   }

   public void tick() {
      super.tick();
      if (this.state == WaypointImportScreen.State.LOADING && this.scan != null && this.scan.isDone()) {
         try {
            ServerData server = this.minecraft == null ? null : this.minecraft.getCurrentServer();
            this.found = WaypointImport.rank(
               this.scan.join(), server == null ? null : server.ip, this.minecraft == null ? null : WaypointChatShare.currentDimension(this.minecraft)
            );
            this.state = WaypointImportScreen.State.READY;
         } catch (RuntimeException var2) {
            this.state = WaypointImportScreen.State.FAILED;
         }

         this.rebuildWidgets();
      }
   }

   private void importFound(WaypointImport.Found entry) {
      if (this.worldId != null && this.minecraft != null && this.minecraft.player != null) {
         WaypointImport.Result result = WaypointImport.importInto(this.worldId, entry.waypoints(), this.minecraft.player.getY());
         this.imported.add(entry);
         this.status = Component.translatable("screen.voxymapaddon.import.result", new Object[]{result.imported(), result.skipped()});
         this.rebuildWidgets();
      }
   }

   private int maxScroll() {
      return Math.max(0, this.contentHeight - (this.viewportBottom - this.viewportTop));
   }

   private void layoutRows() {
      for (WaypointImportScreen.Row row : this.rows) {
         int y = this.viewportTop + row.top() - this.scroll + 4;
         row.button().setY(y);
         row.button().setVisible(y >= this.viewportTop && y + 20 <= this.viewportBottom);
      }
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (scrollY != 0.0 && this.maxScroll() != 0) {
         this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int)Math.signum(scrollY) * 28));
         this.layoutRows();
         return true;
      } else {
         return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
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
         graphics.text(this.font, Component.translatable("screen.voxymapaddon.import.where"), this.contentLeft, 34, 0xFFA0A0A0);
      } else {
         graphics.fill(0, 0, this.width, 28, Ui.CHROME);
         graphics.fill(0, 27, this.width, 28, Ui.DIVIDER);
         graphics.centeredText(this.font, this.title, this.width / 2, 9, Ui.TEXT);
         graphics.text(this.font, Component.translatable("screen.voxymapaddon.import.where"), this.contentLeft, 34, Ui.TEXT_2);
      }

      graphics.enableScissor(0, this.viewportTop, this.width, this.viewportBottom);
      WaypointText.Dimension here = this.minecraft == null ? null : WaypointChatShare.currentDimension(this.minecraft);

      for (WaypointImportScreen.Row row : this.rows) {
         int y = this.viewportTop + row.top() - this.scroll;
         if (y + 28 >= this.viewportTop && y <= this.viewportBottom) {
            WaypointImport.Found entry = row.found();
            boolean sameDimension = entry.dimension() == here;
            if (vanilla) {
               // ваниль: строка списка — чёрная плашка, рамка у доступных
               graphics.fill(this.contentLeft, y, this.contentLeft + this.contentWidth, y + 26, 0xFF000000);
               if (sameDimension) {
                  graphics.outline(this.contentLeft, y, this.contentWidth, 26, 0xFF808080);
               }

               String vsource = entry.source() == WaypointImport.Source.XAERO ? "Xaero" : "JourneyMap";
               String vset = entry.set().isEmpty() ? "" : " / " + entry.set();
               graphics.text(this.font, vsource + "  " + entry.world() + vset, this.contentLeft + 8, y + 4, sameDimension ? 0xFFFFFFFF : 0xFF707070);
               graphics.text(
                  this.font,
                  Component.translatable("screen.voxymapaddon.import.count", new Object[]{entry.waypoints().size(), WaypointLabels.dimensionName(entry.dimension())}),
                  this.contentLeft + 8,
                  y + 15,
                  0xFFA0A0A0
               );
               continue;
            }

            Shape.fill(graphics, this.contentLeft, y, this.contentWidth, 26, Ui.R_ROW, Ui.PANEL);
            Shape.stroke(graphics, this.contentLeft, y, this.contentWidth, 26, Ui.R_ROW, 1.0F, Ui.EDGE);
            graphics.fill(this.contentLeft, y + 2, this.contentLeft + 2, y + 24, sameDimension ? Ui.ACCENT : Ui.EDGE);
            String source = entry.source() == WaypointImport.Source.XAERO ? "Xaero" : "JourneyMap";
            String set = entry.set().isEmpty() ? "" : " / " + entry.set();
            graphics.text(this.font, source + "  " + entry.world() + set, this.contentLeft + 8, y + 4, sameDimension ? Ui.TEXT : Ui.TEXT_OFF);
            graphics.text(
               this.font,
               Component.translatable("screen.voxymapaddon.import.count", new Object[]{entry.waypoints().size(), WaypointLabels.dimensionName(entry.dimension())}),
               this.contentLeft + 8,
               y + 15,
               Ui.TEXT_3
            );
         }
      }

      if (this.rows.isEmpty()) {
         int centerY = (this.viewportTop + this.viewportBottom) / 2;

         Component message = Component.translatable(switch (this.state) {
            case LOADING -> "screen.voxymapaddon.import.loading";
            case READY -> "screen.voxymapaddon.import.empty";
            case FAILED -> "screen.voxymapaddon.import.failed";
         });
         graphics.centeredText(this.font, message, this.width / 2, centerY - 4, vanilla ? 0xFFA0A0A0 : Ui.TEXT_3);
      }

      graphics.disableScissor();
      if (this.status != null) {
         graphics.text(this.font, this.status, this.contentLeft, this.height - 36 + 4, vanilla ? 0xFF55FF55 : Ui.ACCENT);
      }

      super.extractRenderState(graphics);
   }

   public void onClose() {
      if (this.minecraft != null) {
         this.minecraft.setScreenAndShow(this.parent);
      }
   }

   public boolean isPauseScreen() {
      return false;
   }

   private record Row(WaypointImport.Found found, int top, Button button) {
   }

   private static enum State {
      LOADING,
      READY,
      FAILED;
   }
}
