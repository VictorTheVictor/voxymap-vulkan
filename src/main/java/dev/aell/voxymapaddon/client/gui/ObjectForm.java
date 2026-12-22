package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.WaypointText;
import dev.aell.voxymapaddon.client.objects.MapObject;
import dev.aell.voxymapaddon.client.objects.MapObjectStore;
import dev.aell.voxymapaddon.client.objects.MapObjectType;
import dev.aell.voxymapaddon.client.objects.ObjectSize;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * New / edit form of a map object: name, type, size, the object it is part of, position, and its label (text size,
 * dot shown or hidden, and an optional A-B line bent through C that the name follows). A map click moves the object,
 * or places the label point picked with the A / B / C buttons.
 */
public final class ObjectForm implements MapForm {
   private static final float SCALE_MIN = 0.5F;
   private static final float SCALE_MAX = 3.0F;
   /** Map clicks move the object. */
   private static final int PICK_OBJECT = 0;
   /** Map clicks add terrain with the magic wand (Ctrl+click takes it away). */
   private static final int PICK_WAND = 4;
   /** Shape editing for areas and rivers: made on first use, from the traced selection or the saved outline. */
   private dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand;
   private boolean clickRemoves;
   private Button undoButton;
   private final String worldId;
   private final MapObject existing;
   private final MapObject values;
   private final ObjectForm.Listener listener;
   private String xText;
   private String yText;
   private String zText;
   private int pick = PICK_OBJECT;
   private Component error;
   private Component hint;
   private boolean selectNameOnFocus = true;
   private EditBox nameBox;
   private EditBox xBox;
   private EditBox yBox;
   private EditBox zBox;
   private Dropdown<MapObjectType> typeBox;
   private Dropdown<ObjectSize> sizeBox;
   private Dropdown<String> parentBox;
   private Button rollButton;
   private final Button[] pointButtons = new Button[4];
   private final List<AbstractWidget> widgets = new ArrayList<>();
   private int panelX;
   private int panelY;
   private int panelW;
   private int panelH;
   private int rightX;
   private int typeLabelY;
   private int coordinatesLabelY;
   private int messageY;
   private int messageLines = 2;
   private int mouseX = -1;
   private int mouseY = -1;

   private ObjectForm(String worldId, MapObject existing, MapObject values, ObjectForm.Listener listener) {
      this.worldId = worldId;
      this.existing = existing;
      this.values = values;
      this.listener = listener;
      this.xText = blockText(values.x);
      this.yText = blockText(values.y);
      this.zText = blockText(values.z);
      this.hint = Component.translatable("screen.voxymapaddon.object.hint");
   }

   public static ObjectForm create(String worldId, double x, double y, double z, ObjectForm.Listener listener) {
      return create(worldId, x, y, z, null, listener);
   }

   /** A new object, part of {@code parentId} (or top level when null). */
   public static ObjectForm create(String worldId, double x, double y, double z, String parentId, ObjectForm.Listener listener) {
      MapObject values = new MapObject();
      values.parentId = parentId;
      values.worldId = worldId;
      values.type = MapObjectType.SETTLEMENT.name();
      values.size = ObjectSize.VILLAGE.name();
      values.name = "";
      values.x = x;
      values.y = y;
      values.z = z;
      ObjectForm form = new ObjectForm(worldId, null, values, listener);
      // a ready name, selected so typing replaces it
      form.rollName();
      return form;
   }

   /** A new object from a traced shape (river, sea, peak, wand region), with a name to suit it. */
   public static ObjectForm create(String worldId, MapObject template, ObjectForm.Listener listener) {
      return create(worldId, template, null, listener);
   }

   /** As above, keeping the magic wand the shape was selected with, so it can be added to and undone. */
   public static ObjectForm create(String worldId, MapObject template, dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand,
      ObjectForm.Listener listener) {
      MapObject values = template.copy();
      values.worldId = worldId;
      values.name = "";
      ObjectForm form = new ObjectForm(worldId, null, values, listener);
      form.wand = wand;
      if (wand != null) {
         wand.keep();
      }
      form.rollName();
      return form;
   }

   public static ObjectForm edit(MapObject object, ObjectForm.Listener listener) {
      return new ObjectForm(object.worldId, object, object.copy(), listener);
   }

   public String editedId() {
      return this.existing == null ? null : this.existing.id;
   }

   /** The object as the form has it now, for drawing while editing. */
   public MapObject preview() {
      this.keepValues();
      MapObject out = this.values.copy();
      double[] p = this.previewPosition();
      out.x = p[0];
      out.y = p[1];
      out.z = p[2];
      return out;
   }

   /** 0 none, 1..3: the label point (A, B, C) the next map click places. */
   public int pickingPoint() {
      return this.pick;
   }

   @Override
   public int color() {
      return this.values.objectSize().color;
   }

   @Override
   public void setHint(Component hint) {
      this.hint = hint;
   }

   @Override
   public List<AbstractWidget> layout(Font font, int screenWidth, int screenHeight, int preferredTop) {
      this.keepValues();
      this.widgets.clear();
      // two columns, so the form fits a short screen (240 GUI pixels at scale 3 on 720p)
      this.panelW = Math.max(300, Math.min(420, screenWidth - 24));
      int inner = this.panelW - 20;
      this.messageLines = inner >= 360 ? 1 : 2;
      int messageH = this.messageLines * (9 + 2) + 2;
      this.panelH = 24 + 34 * 3 + 24 + 24 + messageH + 20 + 8;
      this.panelX = (screenWidth - this.panelW) / 2;
      int top = preferredTop >= 0 ? preferredTop : (screenHeight - this.panelH) / 2;
      this.panelY = Math.max(2, Math.min(top, screenHeight - this.panelH - 2));
      int left = this.panelX + 10;
      int half = (inner - 6) / 2;
      this.rightX = left + half + 6;
      int rightW = inner - half - 6;
      int y = this.panelY + 24;

      this.nameBox = this.add(new EditBox(font, left, y + 10, half - 24, 20, Component.translatable("screen.voxymapaddon.object.field.name")));
      this.rollButton = this.add(Button.builder(Component.empty(), pressed -> this.rollName())
         .bounds(left + half - 20, y + 10, 20, 20)
         .tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.object.random_name.tooltip")))
         .build());
      this.nameBox.setMaxLength(64);
      this.nameBox.setValue(this.values.name == null ? "" : this.values.name);
      this.nameBox.setResponder(value -> {
         this.values.name = value;
         this.error = null;
      });
      if (this.selectNameOnFocus) {
         this.nameBox.moveCursorToEnd(false);
         this.nameBox.setHighlightPos(0);
      }
      // lists open downwards over the rows below: added before them, so their clicks win
      List<String> parents = this.parentChoices();
      this.parentBox = this.add(new Dropdown<>(font, this.rightX, y + 10, rightW, 20, Component.translatable("screen.voxymapaddon.object.field.parent"),
         parents, this.values.parentId, this::parentLabel, id -> this.values.parentId = id));
      y += 34;

      this.typeLabelY = y;
      this.typeBox = this.add(new Dropdown<>(font, left, y + 10, half, 20, Component.translatable("screen.voxymapaddon.object.field.type"),
         List.of(MapObjectType.values()), this.values.kind(), type -> Component.translatable(type.translationKey()), type -> {
            this.values.type = type.name();
            if (!type.sizes().contains(this.values.objectSize())) {
               this.values.size = type.sizes().get(0).name();
            }
            this.sizeBox.setOptions(type.sizes(), this.values.objectSize());
         }));
      this.sizeBox = this.add(new Dropdown<>(font, this.rightX, y + 10, rightW, 20, Component.translatable("screen.voxymapaddon.object.field.size"),
         this.values.kind().sizes(), this.values.objectSize(), size -> Component.translatable(size.translationKey()), size -> this.values.size = size.name()));
      y += 34;

      this.coordinatesLabelY = y;
      int coordW = (inner - 8) / 3;
      this.xBox = this.add(coordinateBox(font, left, y + 10, coordW, "x", this.xText));
      this.yBox = this.add(coordinateBox(font, left + coordW + 4, y + 10, coordW, "y", this.yText));
      this.zBox = this.add(coordinateBox(font, left + (coordW + 4) * 2, y + 10, inner - (coordW + 4) * 2, "z", this.zText));
      y += 34;

      if (this.shapeEditable()) {
         // a lake, sea, region or river: its shape can be added to with the wand, undone, widened or trimmed
         int bw = Math.max(44, (int)(inner * 0.62F - 12) / 4);
         int sliderW = inner - 4 * bw - 16;
         this.add(new ScaleSlider(left, y, sliderW, 20));
         int bx = left + sliderW + 4;
         String[] keys = {"add", "undo", "shrink", "grow"};
         for (int i = 0; i < 4; i++) {
            int index = i;
            Button button = this.add(Button.builder(Component.translatable("screen.voxymapaddon.object.wand." + keys[i]), pressed -> this.shapeAction(index))
               .bounds(bx, y, i == 3 ? left + inner - bx : bw, 20)
               .tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.object.wand." + keys[i] + ".tooltip")))
               .build());
            if (i == 1) {
               this.undoButton = button;
               button.active = this.wand != null && this.wand.canUndo();
            }
            bx += bw + 4;
         }
      } else {
         int dotW = 84;
         this.add(new ScaleSlider(left, y, inner - dotW - 6, 20));
         this.add(Button.builder(this.dotLabel(), pressed -> {
            this.values.hideDot = !this.values.hideDot;
            pressed.setMessage(this.dotLabel());
         }).bounds(left + inner - dotW, y, dotW, 20).tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.object.dot.tooltip"))).build());
      }
      y += 24;

      int pointW = (inner - 3 * 4) / 4;
      for (int i = 0; i < 4; i++) {
         int index = i;
         int bx = left + i * (pointW + 4);
         int bw = i == 3 ? left + inner - bx : pointW;
         Button button = this.add(Button.builder(Component.empty(), pressed -> this.pointPressed(index)).bounds(bx, y, bw, 20).build());
         button.setTooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.object.point." + "abcs".charAt(i) + ".tooltip")));
         this.pointButtons[i] = button;
      }
      this.refreshPointButtons();
      y += 24;

      this.messageY = y + 2;
      y += messageH;
      int buttons = this.existing == null ? 2 : 3;
      int buttonW = (inner - 6 * (buttons - 1)) / buttons;
      int bx = left;
      this.add(Button.builder(Component.translatable("screen.voxymapaddon.object.save"), pressed -> this.submit()).bounds(bx, y, buttonW, 20).build());
      bx += buttonW + 6;
      if (this.existing != null) {
         this.add(Button.builder(Component.translatable("screen.voxymapaddon.object.delete").withStyle(ChatFormatting.RED), pressed -> {
            MapObjectStore.remove(this.existing);
            this.listener.deleted(this.existing);
         }).bounds(bx, y, buttonW, 20).build());
         bx += buttonW + 6;
      }
      this.add(Button.builder(Component.translatable("gui.cancel"), pressed -> this.listener.cancelled()).bounds(bx, y, left + inner - bx, 20).build());
      return List.copyOf(this.widgets);
   }

   private boolean shapeEditable() {
      return this.values.rings != null && !this.values.rings.isEmpty();
   }

   /** 0 wand, 1 undo, 2 shrink, 3 grow. */
   private void shapeAction(int index) {
      this.error = null;
      if (index == 0) {
         this.pick = this.pick == PICK_WAND ? PICK_OBJECT : PICK_WAND;
         this.refreshPointButtons();
         return;
      }
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand = this.wand();
      if (wand == null) {
         return;
      }
      this.track(index == 1 ? wand.undo() : wand.grow(index == 3 ? 1 : -1), index != 1);
   }

   /** Up and Down widen or trim the shape, as the Grow and Shrink buttons do. */
   @Override
   public boolean arrowKey(int delta) {
      for (Dropdown<?> box : this.dropdowns()) {
         if (box != null && box.isOpen()) {
            return false;
         }
      }
      if (!this.shapeEditable()) {
         return false;
      }
      this.shapeAction(delta > 0 ? 3 : 2);
      return true;
   }

   @Override
   public void clickModifiers(boolean shift, boolean removes) {
      this.clickRemoves = removes;
   }

   private dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand() {
      if (this.wand == null && this.shapeEditable()) {
         dev.aell.voxymapaddon.client.objects.FeatureTracer.Sampler sampler = dev.aell.voxymapaddon.client.objects.FeatureTracer.sampler();
         if (sampler != null) {
            this.wand = new dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand(sampler, this.values.rings);
         }
      }
      return this.wand;
   }

   /** Takes a wand result into the form when it is ready: the new outline, and the name's spot if it was not moved. */
   private void track(java.util.concurrent.CompletableFuture<dev.aell.voxymapaddon.client.objects.FeatureTracer.Result> future, boolean showMargin) {
      dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand = this.wand;
      future.whenComplete((result, failure) -> net.minecraft.client.Minecraft.getInstance().execute(() -> {
         if (wand != this.wand) {
            return;
         }
         if (result == null) {
            this.error = Component.translatable("screen.voxymapaddon.feature.failed");
         } else if (result.template() == null) {
            this.error = Component.translatable(result.error());
         } else {
            MapObject shape = result.template();
            this.keepValues();
            boolean labelUntouched = this.xText.equals(blockText(this.values.x)) && this.zText.equals(blockText(this.values.z));
            this.values.rings = shape.rings;
            if (this.values.shape() == MapObjectType.Geometry.AREA && labelUntouched && !this.values.hasPath()) {
               this.values.x = shape.x;
               this.values.z = shape.z;
               this.xText = blockText(shape.x);
               this.zText = blockText(shape.z);
               if (this.xBox != null) {
                  this.xBox.setValue(this.xText);
                  this.zBox.setValue(this.zText);
               }
            }
            if (showMargin) {
               this.hint = Component.translatable("screen.voxymapaddon.object.wand.margin", (wand.marginBlocks() > 0 ? "+" : "") + wand.marginBlocks());
            }
         }
         if (this.undoButton != null) {
            this.undoButton.active = wand.canUndo();
         }
      }));
   }

   /** A made-up name (name-engine, US towns), not one already used in this world. */
   private void rollName() {
      java.util.Set<String> taken = new java.util.HashSet<>();
      for (MapObject object : MapObjectStore.forWorld(this.worldId)) {
         if (object.name != null) {
            taken.add(object.name.trim().toLowerCase(Locale.ROOT));
         }
      }
      String name = dev.aell.voxymapaddon.client.objects.PlaceNames.styled(this.values, taken);
      if (name != null) {
         this.values.name = name;
         if (this.nameBox != null) {
            this.nameBox.setValue(name);
            this.nameBox.moveCursorToEnd(false);
            this.nameBox.setHighlightPos(0);
         }
         this.error = null;
      }
   }

   /** None, then the nearest other objects (not this one or its own parts). */
   private List<String> parentChoices() {
      List<MapObject> candidates = new ArrayList<>();
      for (MapObject object : MapObjectStore.forWorld(this.worldId)) {
         if (this.existing != null && MapObjectStore.isWithin(object.id, this.existing.id)) {
            continue;
         }
         candidates.add(object);
      }
      double x = this.values.x;
      double z = this.values.z;
      candidates.sort(Comparator.comparingDouble(o -> (o.x - x) * (o.x - x) + (o.z - z) * (o.z - z)));
      List<String> out = new ArrayList<>();
      out.add(null);
      for (MapObject object : candidates) {
         if (out.size() > 24) {
            break;
         }
         out.add(object.id);
      }
      if (this.values.parentId != null && !out.contains(this.values.parentId) && MapObjectStore.get(this.values.parentId) != null) {
         out.add(1, this.values.parentId);
      }
      return out;
   }

   private Component parentLabel(String id) {
      MapObject parent = id == null ? null : MapObjectStore.get(id);
      if (parent == null) {
         return Component.translatable("screen.voxymapaddon.object.parent.none");
      }
      return Component.literal(parent.name + " (").append(Component.translatable(parent.objectSize().translationKey())).append(")");
   }

   private void pointPressed(int index) {
      this.error = null;
      if (index == 3) {
         // back to a plain label at the point
         this.values.labelA = null;
         this.values.labelB = null;
         this.values.labelC = null;
         this.pick = PICK_OBJECT;
      } else {
         int target = index + 1;
         this.pick = this.pick == target ? PICK_OBJECT : target;
      }
      this.refreshPointButtons();
   }

   private void refreshPointButtons() {
      if (this.pointButtons[0] == null) {
         return;
      }
      double[][] points = {this.values.labelA, this.values.labelB, this.values.labelC};
      for (int i = 0; i < 3; i++) {
         String key = "screen.voxymapaddon.object.point." + "abc".charAt(i);
         Component text = Component.translatable(key);
         if (this.pick == i + 1) {
            text = Component.literal("\u25B6 ").append(text).withStyle(ChatFormatting.YELLOW);
         } else if (points[i] != null) {
            text = Component.literal("\u2714 ").append(text).withStyle(ChatFormatting.GREEN);
         }
         this.pointButtons[i].setMessage(text);
      }
      this.pointButtons[2].active = this.values.labelA != null && this.values.labelB != null || this.pick == 3;
      this.pointButtons[3].setMessage(Component.translatable("screen.voxymapaddon.object.point.straight"));
      this.pointButtons[3].active = this.values.labelA != null || this.values.labelB != null;
      // placing a label point: the panel steps aside so the whole map can be clicked
      for (AbstractWidget widget : this.widgets) {
         widget.setVisible(this.pick == PICK_OBJECT);
      }
      this.hint = Component.translatable(switch (this.pick) {
         case 1 -> "screen.voxymapaddon.object.pick.a";
         case 2 -> "screen.voxymapaddon.object.pick.b";
         case 3 -> "screen.voxymapaddon.object.pick.c";
         case PICK_WAND -> "screen.voxymapaddon.object.wand.pick";
         default -> "screen.voxymapaddon.object.hint";
      });
   }

   @Override
   public List<AbstractWidget> widgets() {
      return List.copyOf(this.widgets);
   }

   @Override
   public EditBox nameBox() {
      return this.nameBox;
   }

   @Override
   public boolean typing(GuiEventListener focused) {
      return focused instanceof EditBox && focused instanceof AbstractWidget widget && this.widgets.contains(widget);
   }

   @Override
   public boolean contains(double x, double y) {
      return this.pick == PICK_OBJECT && x >= this.panelX && x < this.panelX + this.panelW && y >= this.panelY && y < this.panelY + this.panelH
         || this.typeBox != null && (this.typeBox.listContains(x, y) || this.sizeBox.listContains(x, y) || this.parentBox.listContains(x, y));
   }

   @Override
   public boolean escape() {
      boolean any = false;
      for (Dropdown<?> box : this.dropdowns()) {
         if (box != null && box.isOpen()) {
            box.close();
            any = true;
         }
      }
      if (!any && this.pick != PICK_OBJECT) {
         this.pick = PICK_OBJECT;
         this.refreshPointButtons();
         return true;
      }
      return any;
   }

   private List<Dropdown<?>> dropdowns() {
      List<Dropdown<?>> out = new ArrayList<>();
      out.add(this.typeBox);
      out.add(this.sizeBox);
      out.add(this.parentBox);
      return out;
   }

   @Override
   public void moveTo(double x, double y, double z) {
      this.error = null;
      double[] point = {x, y, z};
      switch (this.pick) {
         case 1 -> {
            this.values.labelA = point;
            this.pick = this.values.labelB == null ? 2 : PICK_OBJECT;
         }
         case 2 -> {
            this.values.labelB = point;
            this.pick = PICK_OBJECT;
         }
         case 3 -> {
            this.values.labelC = point;
            this.pick = PICK_OBJECT;
         }
         case PICK_WAND -> {
            dev.aell.voxymapaddon.client.objects.FeatureTracer.Wand wand = this.wand();
            if (wand != null) {
               this.track(wand.click(x, z, this.clickRemoves ? 2 : 1), false);
            }
         }
         default -> {
            this.values.x = x;
            this.values.y = y;
            this.values.z = z;
            this.xText = blockText(x);
            this.yText = blockText(y);
            this.zText = blockText(z);
            if (this.xBox != null) {
               this.xBox.setValue(this.xText);
               this.yBox.setValue(this.yText);
               this.zBox.setValue(this.zText);
            }
         }
      }
      this.refreshPointButtons();
   }

   @Override
   public double[] previewPosition() {
      Integer x = WaypointText.parseCoordinate(this.xBox == null ? this.xText : this.xBox.getValue());
      Integer y = WaypointText.parseCoordinate(this.yBox == null ? this.yText : this.yBox.getValue());
      Integer z = WaypointText.parseCoordinate(this.zBox == null ? this.zText : this.zBox.getValue());
      if (x == null || y == null || z == null) {
         return new double[]{this.values.x, this.values.y, this.values.z};
      }
      return new double[]{
         sameBlock(this.values.x, x) ? this.values.x : x + 0.5,
         sameBlock(this.values.y, y) ? this.values.y : y,
         sameBlock(this.values.z, z) ? this.values.z : z + 0.5
      };
   }

   @Override
   public void submit() {
      this.keepValues();
      String name = this.values.name == null ? "" : this.values.name.trim();
      if (name.isEmpty()) {
         this.error = Component.translatable("screen.voxymapaddon.object.error.name");
         return;
      }
      if (WaypointText.parseCoordinate(this.xText) == null || WaypointText.parseCoordinate(this.yText) == null
         || WaypointText.parseCoordinate(this.zText) == null) {
         this.error = Component.translatable("screen.voxymapaddon.waypoint.error.coordinates");
         return;
      }
      MapObject result = this.preview();
      result.name = name;
      if (result.labelA == null || result.labelB == null) {
         result.labelA = null;
         result.labelB = null;
         result.labelC = null;
      }
      if (this.existing != null) {
         MapObjectStore.update(this.existing, result);
         result = this.existing;
      } else {
         result = MapObjectStore.add(this.worldId, result);
      }
      this.listener.saved(result);
   }

   private Component title() {
      return Component.translatable(this.existing == null ? "screen.voxymapaddon.object.add_title" : "screen.voxymapaddon.object.edit_title");
   }

   @Override
   public void extractPanel(GuiGraphicsExtractor graphics, Font font) {
      UiStyle style = UiStyles.current();
      if (this.pick != PICK_OBJECT) {
         // just the instruction, in a strip at the top
         Component text = Component.translatable(switch (this.pick) {
            case 1 -> "screen.voxymapaddon.object.pick.a";
            case 2 -> "screen.voxymapaddon.object.pick.b";
            case PICK_WAND -> "screen.voxymapaddon.object.wand.pick";
            default -> "screen.voxymapaddon.object.pick.c";
         }).append(" ").append(Component.translatable("screen.voxymapaddon.object.pick.esc"));
         int w = font.width(text) + 16;
         int x = this.panelX + (this.panelW - w) / 2;
         Shape.fill(graphics, x, 4, w, 18, Ui.R_PANEL, Ui.PANEL);
         Shape.stroke(graphics, x, 4, w, 18, Ui.R_PANEL, 1.0F, Ui.ACCENT);
         graphics.text(font, text, x + 8, 9, 0xFFFFD866);
         return;
      }
      int left = this.panelX + 10;
      int muted;
      if (style.vanilla()) {
         style.popup(graphics, this.panelX, this.panelY, this.panelW, this.panelH, 1.0F);
         graphics.text(font, this.title(), left, this.panelY + 8, 0xFFFFFFFF);
         style.headerSeparator(graphics, this.panelX + 4, this.panelY + 21, this.panelW - 8, 1.0F);
         muted = 0xFFA0A0A0;
      } else {
         Shape.fill(graphics, this.panelX, this.panelY, this.panelW, this.panelH, Ui.R_PANEL, Ui.PANEL);
         Shape.stroke(graphics, this.panelX, this.panelY, this.panelW, this.panelH, Ui.R_PANEL, 1.0F, Ui.EDGE);
         graphics.fill(this.panelX, this.panelY, this.panelX + this.panelW, this.panelY + 22, Ui.CHROME);
         graphics.fill(this.panelX, this.panelY + 22, this.panelX + this.panelW, this.panelY + 23, Ui.DIVIDER);
         graphics.text(font, this.title(), left, this.panelY + 7, Ui.TEXT);
         muted = Ui.TEXT_2;
      }
      graphics.text(font, Component.translatable("screen.voxymapaddon.object.field.name"), left, this.panelY + 25, muted);
      graphics.text(font, Component.translatable("screen.voxymapaddon.object.field.type"), left, this.typeLabelY, muted);
      graphics.text(font, Component.translatable("screen.voxymapaddon.object.field.size"), this.rightX, this.typeLabelY, muted);
      graphics.text(font, Component.translatable("screen.voxymapaddon.object.field.parent"), this.rightX, this.panelY + 25, muted);
      graphics.text(font, Component.translatable("screen.voxymapaddon.waypoint.field.coordinates"), left, this.coordinatesLabelY, muted);
      // the size's colour, as it will show on the map
      int swatch = this.values.objectSize().color;
      int sx = this.panelX + this.panelW - 16;
      Shape.fill(graphics, sx, this.panelY + 7, 8, 8, 4, swatch);
   }

   @Override
   public void mouse(int x, int y) {
      this.mouseX = x;
      this.mouseY = y;
   }

   @Override
   public void extractOverlay(GuiGraphicsExtractor graphics, Font font) {
      if (this.pick != PICK_OBJECT) {
         return;
      }
      Component message = this.error != null ? this.error : this.hint;
      if (message != null) {
         int lineY = this.messageY;
         List<FormattedCharSequence> lines = font.split(message, this.panelW - 20);
         boolean vanilla = UiStyles.current().vanilla();
         for (int i = 0; i < Math.min(this.messageLines, lines.size()); i++) {
            int color = this.error != null ? (vanilla ? 0xFFFF5555 : Ui.DANGER) : (this.pick != PICK_OBJECT ? 0xFFFFD866 : (vanilla ? 0xFFA0A0A0 : Ui.TEXT_3));
            graphics.text(font, lines.get(i), this.panelX + 10, lineY, color);
            lineY += 9 + 2;
         }
      }
      if (this.rollButton != null) {
         dev.aell.voxymapaddon.client.ui.style.Icons.DICE.draw(graphics, this.rollButton.getX() + 6, this.rollButton.getY() + 6, 0xFFFFFFFF);
      }
      int mouseX = this.mouseX;
      int mouseY = this.mouseY;
      // open lists last, over the fields below them
      for (Dropdown<?> box : this.dropdowns()) {
         if (box != null) {
            box.extractList(graphics, mouseX, mouseY);
         }
      }
   }

   private <T extends AbstractWidget> T add(T widget) {
      this.widgets.add(widget);
      return widget;
   }

   private void keepValues() {
      if (this.nameBox != null && this.xBox != null && this.zBox != null) {
         this.values.name = this.nameBox.getValue();
         this.xText = this.xBox.getValue();
         this.yText = this.yBox.getValue();
         this.zText = this.zBox.getValue();
         this.selectNameOnFocus = false;
      }
   }

   private Component dotLabel() {
      return Component.translatable(this.values.hideDot ? "screen.voxymapaddon.object.dot.hidden" : "screen.voxymapaddon.object.dot.shown");
   }

   private static EditBox coordinateBox(Font font, int x, int y, int w, String axis, String value) {
      EditBox box = new EditBox(font, x, y, w, 20, Component.literal(axis.toUpperCase(Locale.ROOT)));
      box.setMaxLength(9);
      box.setValue(value);
      box.setHint(Component.literal(axis.toUpperCase(Locale.ROOT)));
      return box;
   }

   private static String blockText(double value) {
      return Integer.toString((int)Math.floor(value));
   }

   private static boolean sameBlock(double original, int typed) {
      return (int)Math.floor(original) == typed;
   }

   /** Label text size, 50%..300% of the size's own. */
   private final class ScaleSlider extends AbstractSliderButton {
      ScaleSlider(int x, int y, int w, int h) {
         super(x, y, w, h, Component.empty(), (Math.clamp(ObjectForm.this.values.labelScale, SCALE_MIN, SCALE_MAX) - SCALE_MIN) / (SCALE_MAX - SCALE_MIN));
         this.updateMessage();
      }

      private float scale() {
         // whole 10% steps
         return Math.round((SCALE_MIN + (float)this.value * (SCALE_MAX - SCALE_MIN)) * 10.0F) / 10.0F;
      }

      @Override
      protected void updateMessage() {
         this.setMessage(Component.translatable("screen.voxymapaddon.object.text_size", Math.round(this.scale() * 100.0F)));
      }

      @Override
      protected void applyValue() {
         ObjectForm.this.values.labelScale = this.scale();
      }
   }

   public interface Listener {
      void saved(MapObject object);

      void deleted(MapObject object);

      void cancelled();
   }
}
