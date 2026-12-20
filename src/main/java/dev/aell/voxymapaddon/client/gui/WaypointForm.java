package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.TeleportCommand;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.WaypointDisplay;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.map.WaypointPrefs;
import dev.aell.voxymapaddon.client.map.WaypointText;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

public final class WaypointForm implements MapForm {
   public static final int NAME_MAX_LENGTH = 64;
   private static final int PANEL_MAX_WIDTH = 320;
   private static final int FIELD_HEIGHT = 20;
   private static final int ROW_GAP = 4;
   private static final int SWATCH_SIZE = 16;
   private static final int SWATCH_GAP = 4;
   private static final int MESSAGE_LINES = 2;
   private final String worldId;
   private final WaypointManager.Waypoint existing;
   private final WaypointForm.Listener listener;
   private double anchorX;
   private double anchorY;
   private double anchorZ;
   private String name;
   private String symbol;
   private String xText;
   private String yText;
   private String zText;
   private int color;
   private WaypointDisplay display;
   private boolean temporary;
   private boolean shared;
   private Component error;
   private Component hint;
   private boolean selectNameOnFocus = true;
   private EditBox nameBox;
   private EditBox symbolBox;
   private EditBox xBox;
   private EditBox yBox;
   private EditBox zBox;
   private Button sharedButton;
   private final List<AbstractWidget> widgets = new ArrayList<>();
   private final List<Button> swatches = new ArrayList<>();
   private final List<Integer> swatchColors = new ArrayList<>();
   private int panelX;
   private int panelY;
   private int panelW;
   private int panelH;
   private int symbolX;
   private int coordinatesLabelY;
   private int colorLabelY;
   private int messageY;

   private WaypointForm(String worldId, WaypointManager.Waypoint existing, double x, double y, double z, String name, int color, WaypointForm.Listener listener) {
      this.worldId = worldId;
      this.existing = existing;
      this.listener = listener;
      this.anchorX = x;
      this.anchorY = y;
      this.anchorZ = z;
      this.name = name;
      this.symbol = existing == null ? "" : nullToEmpty(WaypointPrefs.customSymbol(existing.id()));
      this.xText = blockText(x);
      this.yText = blockText(y);
      this.zText = blockText(z);
      this.color = color;
      this.display = existing == null ? VoxyMapSettings.newWaypointDisplay() : WaypointPrefs.display(existing.id());
      this.shared = existing == null && WaypointManager.canShare(worldId);
      this.hint = Component.translatable("screen.voxymapaddon.waypoint.hint");
   }

   public static WaypointForm create(String worldId, double x, double y, double z, WaypointForm.Listener listener) {
      int index = WaypointManager.forWorld(worldId).size() + 1;
      String name = Component.translatable("screen.voxymapaddon.waypoint.default_name", new Object[]{index}).getString();
      return new WaypointForm(worldId, null, x, y, z, name, WaypointManager.suggestedColor(worldId), listener);
   }

   public static WaypointForm edit(String worldId, WaypointManager.Waypoint waypoint, WaypointForm.Listener listener) {
      return new WaypointForm(worldId, waypoint, waypoint.x(), waypoint.y(), waypoint.z(), waypoint.name(), waypoint.color(), listener);
   }

   public Component title() {
      return Component.translatable(this.existing == null ? "screen.voxymapaddon.waypoint.add_title" : "screen.voxymapaddon.waypoint.edit_title");
   }

   public boolean isNew() {
      return this.existing == null;
   }

   public String editedId() {
      return this.existing == null ? null : this.existing.id();
   }

   public int color() {
      return this.color;
   }

   public void setHint(Component hint) {
      this.hint = hint;
   }

   public List<AbstractWidget> layout(Font font, int screenWidth, int screenHeight, int preferredTop) {
      this.keepValues();
      this.widgets.clear();
      this.swatches.clear();
      this.swatchColors.clear();
      this.sharedButton = null;
      this.panelW = Math.max(160, Math.min(320, screenWidth - 32));
      int inner = this.panelW - 20;
      int[] palette = WaypointManager.palette();
      int perRow = Math.max(1, Math.min(palette.length, (inner + 4) / 20));
      int swatchRows = (palette.length + perRow - 1) / perRow;
      boolean showShare = this.existing == null && WaypointManager.canShare(this.worldId);
      int toggleRows = 1 + (this.existing == null ? 1 : 0) + (showShare ? 1 : 0);
      int messageH = 2 * (9 + 2);
      this.panelH = 104 + swatchRows * 20 + toggleRows * 24 + messageH + 20 + 10;
      this.panelX = (screenWidth - this.panelW) / 2;
      int top = preferredTop >= 0 ? preferredTop : (screenHeight - this.panelH) / 2;
      this.panelY = Math.max(8, Math.min(top, screenHeight - this.panelH - 8));
      int left = this.panelX + 10;
      int y = this.panelY + 24;
      int symbolW = 44;
      this.nameBox = this.add(new EditBox(font, left, y + 10, inner - symbolW - 6, 20, Component.translatable("screen.voxymapaddon.waypoint.field.name")));
      this.nameBox.setMaxLength(64);
      this.nameBox.setValue(this.name);
      this.symbolX = left + inner - symbolW;
      this.symbolBox = this.add(new EditBox(font, this.symbolX, y + 10, symbolW, 20, Component.translatable("screen.voxymapaddon.waypoint.field.symbol")));
      this.symbolBox.setMaxLength(2);
      this.symbolBox.setValue(this.symbol);
      this.symbolBox.setHint(Component.literal(WaypointText.initial(this.name)));
      this.symbolBox.setTooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.waypoint.field.symbol.tooltip")));
      this.nameBox.setResponder(value -> {
         this.name = value;
         this.symbolBox.setHint(Component.literal(WaypointText.initial(value)));
      });
      if (this.selectNameOnFocus) {
         this.nameBox.moveCursorToEnd(false);
         this.nameBox.setHighlightPos(0);
      }

      y += 34;
      this.coordinatesLabelY = y;
      int coordW = (inner - 8) / 3;
      this.xBox = this.add(this.coordinateBox(font, left, y + 10, coordW, "x", this.xText));
      this.yBox = this.add(this.coordinateBox(font, left + coordW + 4, y + 10, coordW, "y", this.yText));
      this.zBox = this.add(this.coordinateBox(font, left + (coordW + 4) * 2, y + 10, coordW, "z", this.zText));
      y += 34;
      this.colorLabelY = y;
      y += 12;

      for (int i = 0; i < palette.length; i++) {
         int swatchColor = palette[i];
         int sx = left + i % perRow * 20;
         int sy = y + i / perRow * 20;
         Button swatch = this.add(
            Button.builder(Component.literal(String.format(Locale.ROOT, "#%06X", swatchColor & 16777215)), pressed -> this.color = swatchColor)
               .bounds(sx, sy, 16, 16)
               .build()
         );
         this.swatches.add(swatch);
         this.swatchColors.add(swatchColor);
      }

      y += swatchRows * 20;
      Button displayButton = this.add(Button.builder(this.displayLabel(), pressed -> {
         this.display = this.display.next();
         pressed.setMessage(this.displayLabel());
         pressed.setTooltip(this.displayTooltip());
      }).bounds(left, y, inner, 20).build());
      displayButton.setTooltip(this.displayTooltip());
      y += 24;
      if (this.existing == null) {
         this.add(Button.builder(this.temporaryLabel(), pressed -> {
            this.temporary = !this.temporary;
            pressed.setMessage(this.temporaryLabel());
            if (this.sharedButton != null) {
               this.sharedButton.active = !this.temporary;
            }
         }).bounds(left, y, inner, 20).tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.waypoint.temporary.tooltip"))).build());
         y += 24;
         if (showShare) {
            this.sharedButton = this.add(Button.builder(this.sharedLabel(), pressed -> {
               this.shared = !this.shared;
               pressed.setMessage(this.sharedLabel());
            }).bounds(left, y, inner, 20).build());
            this.sharedButton.active = !this.temporary;
            y += 24;
         }
      }

      this.messageY = y + 2;
      y += messageH;
      boolean teleport = this.canTeleport();
      int buttons = teleport ? 3 : 2;
      int buttonW = (inner - 6 * (buttons - 1)) / buttons;
      this.add(Button.builder(Component.translatable("screen.voxymapaddon.waypoint.save"), pressed -> this.submit()).bounds(left, y, buttonW, 20).build());
      int var32 = left + buttonW + 6;
      if (teleport) {
         this.add(Button.builder(Component.translatable("screen.voxymapaddon.waypoint.teleport"), pressed -> this.teleport()).bounds(var32, y, buttonW, 20).build());
         var32 += buttonW + 6;
      }

      this.add(Button.builder(Component.translatable("gui.cancel"), pressed -> this.listener.cancelled()).bounds(var32, y, buttonW, 20).build());
      return List.copyOf(this.widgets);
   }

   public List<AbstractWidget> widgets() {
      return List.copyOf(this.widgets);
   }

   public EditBox nameBox() {
      return this.nameBox;
   }

   public boolean owns(GuiEventListener listener) {
      return listener instanceof AbstractWidget widget && this.widgets.contains(widget);
   }

   public boolean typing(GuiEventListener focused) {
      return focused instanceof EditBox && this.owns(focused);
   }

   public boolean contains(double x, double y) {
      return x >= this.panelX && x < this.panelX + this.panelW && y >= this.panelY && y < this.panelY + this.panelH;
   }

   public void moveTo(double x, double y, double z) {
      this.anchorX = x;
      this.anchorY = y;
      this.anchorZ = z;
      this.xText = blockText(x);
      this.yText = blockText(y);
      this.zText = blockText(z);
      if (this.xBox != null) {
         this.xBox.setValue(this.xText);
         this.yBox.setValue(this.yText);
         this.zBox.setValue(this.zText);
      }

      this.error = null;
   }

   public double[] previewPosition() {
      Integer x = WaypointText.parseCoordinate(this.xBox == null ? this.xText : this.xBox.getValue());
      Integer y = WaypointText.parseCoordinate(this.yBox == null ? this.yText : this.yBox.getValue());
      Integer z = WaypointText.parseCoordinate(this.zBox == null ? this.zText : this.zBox.getValue());
      return x != null && y != null && z != null
         ? new double[]{
            sameBlock(this.anchorX, x) ? this.anchorX : x.intValue() + 0.5,
            sameBlock(this.anchorY, y) ? this.anchorY : y.intValue(),
            sameBlock(this.anchorZ, z) ? this.anchorZ : z.intValue() + 0.5
         }
         : new double[]{this.anchorX, this.anchorY, this.anchorZ};
   }

   public void submit() {
      this.keepValues();
      String trimmed = this.name.trim();
      if (trimmed.isEmpty()) {
         this.error = Component.translatable("screen.voxymapaddon.waypoint.error.name");
      } else {
         Integer x = WaypointText.parseCoordinate(this.xText);
         Integer y = WaypointText.parseCoordinate(this.yText);
         Integer z = WaypointText.parseCoordinate(this.zText);
         if (x != null && y != null && z != null) {
            double[] position = this.previewPosition();
            WaypointManager.Waypoint result;
            if (this.existing != null) {
               boolean updated = WaypointManager.update(this.worldId, this.existing.id(), trimmed, position[0], position[1], position[2], this.color);
               result = updated ? this.existing : null;
            } else if (this.temporary) {
               result = WaypointManager.addTemporary(this.worldId, trimmed, position[0], position[1], position[2], this.color);
            } else {
               result = WaypointManager.add(this.worldId, trimmed, position[0], position[1], position[2], this.color, this.shared);
            }

            if (result == null) {
               this.error = Component.translatable("screen.voxymapaddon.waypoint.error.save");
            } else {
               WaypointPrefs.setSymbol(result.id(), this.symbol);
               WaypointPrefs.setDisplay(result.id(), this.display);
               this.listener.saved(result);
            }
         } else {
            this.error = Component.translatable("screen.voxymapaddon.waypoint.error.coordinates");
         }
      }
   }

   public void extractPanel(GuiGraphicsExtractor graphics, Font font) {
      UiStyle style = UiStyles.current();
      if (style.vanilla()) {
         // ваниль: карточка подсказки, белые подписи с тенью
         style.popup(graphics, this.panelX, this.panelY, this.panelW, this.panelH, 1.0F);
         graphics.text(font, this.title(), this.panelX + 10, this.panelY + 8, 0xFFFFFFFF);
         style.headerSeparator(graphics, this.panelX + 4, this.panelY + 21, this.panelW - 8, 1.0F);
         int left = this.panelX + 10;
         int muted = 0xFFA0A0A0;
         graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.name"), left, this.panelY + 25, muted);
         graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.symbol"), this.symbolX, this.panelY + 25, muted);
         graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.coordinates"), left, this.coordinatesLabelY, muted);
         graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.color"), left, this.colorLabelY, muted);
         return;
      }

      Shape.fill(graphics, this.panelX, this.panelY, this.panelW, this.panelH, Ui.R_PANEL, Ui.PANEL);
      Shape.stroke(graphics, this.panelX, this.panelY, this.panelW, this.panelH, Ui.R_PANEL, 1.0F, Ui.EDGE);
      graphics.fill(this.panelX, this.panelY, this.panelX + this.panelW, this.panelY + 22, Ui.CHROME);
      graphics.fill(this.panelX, this.panelY + 22, this.panelX + this.panelW, this.panelY + 23, Ui.DIVIDER);
      graphics.text(font, this.title(), this.panelX + 10, this.panelY + 7, Ui.TEXT);
      int left = this.panelX + 10;
      graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.name"), left, this.panelY + 25, Ui.TEXT_2);
      graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.symbol"), this.symbolX, this.panelY + 25, Ui.TEXT_2);
      graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.coordinates"), left, this.coordinatesLabelY, Ui.TEXT_2);
      graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.color"), left, this.colorLabelY, Ui.TEXT_2);
   }

   public void extractOverlay(GuiGraphicsExtractor graphics, Font font) {
      for (int i = 0; i < this.swatches.size(); i++) {
         Button swatch = this.swatches.get(i);
         int swatchColor = this.swatchColors.get(i);
         int x0 = swatch.getX();
         int y0 = swatch.getY();
         boolean selected = swatchColor == this.color;
         boolean focused = (swatch.isHovered() || swatch.isFocused());
         if (UiStyles.current().vanilla()) {
            // ваниль: плитка-кнопка, цветной квадрат, у выбранной белая рамка
            UiStyles.current().labelButton(graphics, font, x0, y0, 16, 16, "", focused ? 1.0F : 0.0F, true, 1.0F);
            graphics.fill(x0 + 3, y0 + 3, x0 + 13, y0 + 13, swatchColor | 0xFF000000);
            if (selected) {
               int white = 0xFFFFFFFF;
               graphics.fill(x0 + 2, y0 + 2, x0 + 14, y0 + 3, white);
               graphics.fill(x0 + 2, y0 + 13, x0 + 14, y0 + 14, white);
               graphics.fill(x0 + 2, y0 + 3, x0 + 3, y0 + 13, white);
               graphics.fill(x0 + 13, y0 + 3, x0 + 14, y0 + 13, white);
            }

            continue;
         }

         Shape.fill(graphics, x0, y0, 16, 16, Ui.R_CTRL, selected ? Ui.withAlpha(Ui.ACCENT, 0.35F) : (focused ? Ui.ROW_HOVER : Ui.ROW));
         Shape.stroke(graphics, x0, y0, 16, 16, Ui.R_CTRL, 1.0F, selected ? Ui.ACCENT : (focused ? Ui.EDGE : Ui.withAlpha(Ui.EDGE, 0.6F)));
         Shape.fill(graphics, x0 + 3, y0 + 3, 10, 10, Ui.R_ROW, swatchColor);
         if (selected) {
            Shape.stroke(graphics, x0 + 3, y0 + 3, 10, 10, Ui.R_ROW, 1.0F, 0xFFFFFFFF);
         }
      }

      Component message = this.error != null ? this.error : this.hint;
      if (message != null) {
         int lineY = this.messageY;
         List<FormattedCharSequence> lines = font.split(message, this.panelW - 20);

         for (int ix = 0; ix < Math.min(2, lines.size()); ix++) {
            graphics.text(font, lines.get(ix), this.panelX + 10, lineY, UiStyles.current().vanilla() ? (this.error != null ? 0xFFFF5555 : 0xFFA0A0A0) : (this.error != null ? Ui.DANGER : Ui.TEXT_3));
            lineY += 9 + 2;
         }
      }
   }

   private <T extends AbstractWidget> T add(T widget) {
      this.widgets.add(widget);
      return widget;
   }

   private void keepValues() {
      if (this.nameBox != null) {
         this.name = this.nameBox.getValue();
         this.symbol = this.symbolBox.getValue();
         this.xText = this.xBox.getValue();
         this.yText = this.yBox.getValue();
         this.zText = this.zBox.getValue();
         this.selectNameOnFocus = false;
      }
   }

   private EditBox coordinateBox(Font font, int x, int y, int w, String axis, String value) {
      EditBox box = new EditBox(font, x, y, w, 20, Component.literal(axis.toUpperCase(Locale.ROOT)));
      box.setMaxLength(9);
      box.setValue(value);
      box.setHint(Component.literal(axis.toUpperCase(Locale.ROOT)));
      return box;
   }

   private Component displayLabel() {
      return Component.translatable("screen.voxymapaddon.waypoint.display", new Object[]{Component.translatable(this.display.translationKey())});
   }

   private Tooltip displayTooltip() {
      return Tooltip.create(Component.translatable(this.display.tooltipTranslationKey()));
   }

   private Component temporaryLabel() {
      return Component.translatable(this.temporary ? "screen.voxymapaddon.waypoint.temporary.on" : "screen.voxymapaddon.waypoint.temporary.off")
         .withStyle(this.temporary ? ChatFormatting.YELLOW : ChatFormatting.WHITE);
   }

   private Component sharedLabel() {
      return Component.translatable(this.shared ? "screen.voxymapaddon.waypoint.share.shared" : "screen.voxymapaddon.waypoint.share.local")
         .withStyle(this.shared ? ChatFormatting.GREEN : ChatFormatting.WHITE);
   }

   private boolean canTeleport() {
      Minecraft minecraft = Minecraft.getInstance();
      return minecraft.player != null && minecraft.getConnection() != null
         ? this.worldId.equals(MinimapRenderer.currentWorldId(minecraft)) && TeleportCommand.available(minecraft)
         : false;
   }

   private void teleport() {
      this.keepValues();
      Integer x = WaypointText.parseCoordinate(this.xText);
      Integer y = WaypointText.parseCoordinate(this.yText);
      Integer z = WaypointText.parseCoordinate(this.zText);
      Minecraft minecraft = Minecraft.getInstance();
      if (x != null && y != null && z != null && TeleportCommand.send(minecraft, x, y, z)) {
         this.listener.teleported();
      } else {
         this.error = Component.translatable("screen.voxymapaddon.waypoint.error.coordinates");
      }
   }

   private static String nullToEmpty(String value) {
      return value == null ? "" : value;
   }

   private static String blockText(double value) {
      return Integer.toString((int)Math.floor(value));
   }

   private static boolean sameBlock(double original, int typed) {
      return (int)Math.floor(original) == typed;
   }

   public interface Listener {
      void saved(WaypointManager.Waypoint var1);

      void cancelled();

      void teleported();
   }
}
