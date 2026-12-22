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
   /** Shape changes made here or in the shape editor, for Undo. */
   private final ShapeEditor.History history = new ShapeEditor.History();
   /** Open while the shape is edited on the map; the form steps aside meanwhile. */
   private ShapeEditor editor;
   private ShapeEditor.MapAccess map;
   /** Made by drawing it: cancelling the first drawing cancels the object. */
   private boolean drawing;
   private Button undoButton;
   private int screenWidth = 400;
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

   private static ObjectForm create(String worldId, MapObject template, Object unused, ObjectForm.Listener listener) {
      MapObject values = template.copy();
      values.worldId = worldId;
      values.name = "";
      ObjectForm form = new ObjectForm(worldId, null, values, listener);
      form.rollName();
      return form;
   }

   /** A new region drawn with the pencil: the form opens straight into the shape editor. */
   public static ObjectForm draw(String worldId, double x, double y, double z, ObjectForm.Listener listener) {
      MapObject values = new MapObject();
      values.worldId = worldId;
      values.type = MapObjectType.REGION.name();
      values.size = ObjectSize.AREA.name();
      values.geometry = MapObjectType.Geometry.AREA.name();
      values.rings = new ArrayList<>();
      values.hideDot = true;
      values.name = "";
      values.x = x;
      values.y = y;
      values.z = z;
      ObjectForm form = new ObjectForm(worldId, null, values, listener);
      form.rollName();
      form.drawing = true;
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
      this.screenWidth = screenWidth;
      this.panelW = Math.max(300, Math.min(420, screenWidth - 24));
      int inner = this.panelW - 20;
      this.messageLines = inner >= 360 ? 1 : 2;
      int messageH = this.messageLines * (9 + 2) + 2;
      this.panelH = 24 + 34 * 3 + 24 + messageH + 20 + 8;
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
            boolean wasShape = this.shapeEditable();
            this.values.type = type.name();
            if (wasShape != this.shapeEditable()) {
               // a point became a shape or back: the row of shape buttons comes or goes
               net.minecraft.client.Minecraft.getInstance().execute(this.listener::relayout);
            }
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
         String[] keys = {"edit", "undo", "shrink", "grow"};
         for (int i = 0; i < 4; i++) {
            int index = i;
            Button button = this.add(Button.builder(Component.translatable("screen.voxymapaddon.object.wand." + keys[i]), pressed -> this.shapeAction(index))
               .bounds(bx, y, i == 3 ? left + inner - bx : bw, 20)
               .tooltip(Tooltip.create(Component.translatable("screen.voxymapaddon.object.wand." + keys[i] + ".tooltip")))
               .build());
            if (i == 1) {
               this.undoButton = button;
               button.active = this.history.canUndo();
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

      this.refreshPointButtons();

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

   /** A lake, sea, region or river: a shape (drawn or traced) rather than a point. */
   private boolean shapeEditable() {
      return this.values.kind().geometry() != MapObjectType.Geometry.POINT;
   }

   /** 0 edit on the map, 1 undo, 2 shrink, 3 grow. */
   private void shapeAction(int index) {
      this.error = null;
      if (this.map == null) {
         return;
      }
      switch (index) {
         case 0 -> this.openEditor(null);
         case 1 -> {
            if (this.history.undo(this.values)) {
               this.shapeChanged();
            }
         }
         default -> {
            Component said = new ShapeEditor(this.values, this.history, this.editorOwner(), this.map, ShapeEditor.Tool.POINTS).growBy(index == 3 ? 1 : -1);
            if (said != null) {
               this.hint = said;
            }
         }
      }
      this.refreshUndo();
   }

   /** Opens the shape editor: the pencil for a shape not drawn yet, the corners for one that is. */
   private void openEditor(ShapeEditor.Tool tool) {
      if (this.map == null) {
         return;
      }
      this.keepValues();
      boolean empty = this.values.shape() == MapObjectType.Geometry.POINT;
      this.labelAuto = this.labelAuto || empty;
      ShapeEditor.Tool start = tool != null ? tool : empty ? ShapeEditor.Tool.PENCIL : ShapeEditor.Tool.POINTS;
      this.editor = new ShapeEditor(this.values, this.history, this.editorOwner(), this.map, start);
      this.pick = PICK_OBJECT;
      this.refreshPointButtons();
   }

   /** The name follows the shape (to the middle of it) until it is placed by hand. */
   private boolean labelAuto;

   private ShapeEditor.Owner editorOwner() {
      return new ShapeEditor.Owner() {
         @Override
         public void shapeChanged() {
            ObjectForm.this.shapeChanged();
         }

         @Override
         public void closed(boolean kept) {
            ObjectForm.this.editor = null;
            boolean nothing = ObjectForm.this.values.shape() == MapObjectType.Geometry.POINT;
            if (ObjectForm.this.drawing && nothing) {
               // the first drawing was given up: so is the new object
               ObjectForm.this.listener.cancelled();
               return;
            }
            ObjectForm.this.drawing = false;
            if (kept && ObjectForm.this.existing == null) {
               ObjectForm.this.fitSize();
            }
            ObjectForm.this.refreshPointButtons();
            ObjectForm.this.refreshUndo();
            if (ObjectForm.this.nameBox != null) {
               // ready for a name straight away, like a freshly opened form
               ObjectForm.this.nameBox.moveCursorToEnd(false);
               ObjectForm.this.nameBox.setHighlightPos(0);
            }
            ObjectForm.this.listener.focusName();
         }
      };
   }

   private void refreshUndo() {
      if (this.undoButton != null) {
         this.undoButton.active = this.history.canUndo();
      }
   }

   /** A new area's size class from how big it came out. */
   private void fitSize() {
      if (this.values.shape() != MapObjectType.Geometry.AREA) {
         return;
      }
      double blocks = dev.aell.voxymapaddon.client.objects.ShapeOps.area(this.values.rings);
      ObjectSize size = switch (this.values.kind()) {
         case REGION -> blocks > 4_000_000 ? ObjectSize.LAND : ObjectSize.AREA;
         case WATER -> blocks > 9_000_000 ? ObjectSize.OCEAN : blocks > 600_000 ? ObjectSize.SEA : ObjectSize.LAKE;
         default -> null;
      };
      if (size != null && size != this.values.objectSize()) {
         this.values.size = size.name();
         if (this.sizeBox != null) {
            this.sizeBox.setOptions(this.values.kind().sizes(), size);
         }
      }
   }

   /** The shape moved: the name goes to its middle, unless it was put somewhere by hand. */
   private void shapeChanged() {
      this.refreshUndo();
      if (!this.labelAuto || this.values.hasPath()) {
         return;
      }
      double[] at = null;
      if (this.values.shape() == MapObjectType.Geometry.AREA) {
         at = dev.aell.voxymapaddon.client.objects.ShapeOps.pole(this.values.rings);
      } else if (this.values.shape() == MapObjectType.Geometry.LINE) {
         at = this.values.line.get(this.values.line.size() / 2);
      }
      if (at == null) {
         return;
      }
      this.values.x = Math.round(at[0]);
      this.values.z = Math.round(at[1]);
      this.xText = blockText(this.values.x);
      this.zText = blockText(this.values.z);
      if (this.xBox != null) {
         this.xBox.setValue(this.xText);
         this.zBox.setValue(this.zText);
      }
   }

   /** Up and Down widen or trim the shape, as the Grow and Shrink buttons do. */
   @Override
   public boolean arrowKey(int delta) {
      for (Dropdown<?> box : this.dropdowns()) {
         if (box != null && box.isOpen()) {
            return false;
         }
      }
      if (!this.shapeEditable() || this.values.shape() == MapObjectType.Geometry.POINT) {
         return false;
      }
      this.shapeAction(delta > 0 ? 3 : 2);
      return true;
   }

   // ------------------------------------------------------------------ the shape editor, through the map screen

   @Override
   public void setMap(ShapeEditor.MapAccess map) {
      this.map = map;
      if (this.drawing && this.editor == null) {
         this.openEditor(ShapeEditor.Tool.PENCIL);
      }
   }

   @Override
   public boolean editingShape() {
      return this.editor != null;
   }

   @Override
   public boolean mapPress(double x, double y, int button, boolean shift, boolean ctrl) {
      if (this.editor != null) {
         return this.editor.press(x, y, button, shift, ctrl);
      }
      return button == 1 && this.dotPress(x, y, ctrl);
   }

   @Override
   public void mapDrag(double x, double y) {
      if (this.editor != null) {
         this.editor.drag(x, y);
      } else if (this.dotDrag >= 0 && this.values.hasPath()) {
         this.dotDrag(x, y);
      }
   }

   @Override
   public void mapRelease(double x, double y) {
      if (this.editor != null) {
         this.editor.release(x, y);
      }
      this.dotDrag = -1;
   }

   @Override
   public boolean editorKey(int keyCode, boolean ctrl, boolean shift) {
      return this.editor != null && this.editor.key(keyCode, ctrl, shift);
   }

   @Override
   public void extractMap(GuiGraphicsExtractor graphics) {
      if (this.editor != null) {
         this.editor.extractMap(graphics);
      } else {
         this.drawDots(graphics);
      }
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
      // while the shape is edited the panel steps aside so the whole map can be used
      for (AbstractWidget widget : this.widgets) {
         widget.setVisible(this.editor == null);
      }
      this.hint = Component.translatable("screen.voxymapaddon.object.hint");
   }

   // ------------------------------------------------------------------ the name's line: red start, blue direction, green bend

   private static final int DOT_A = 0;
   private static final int DOT_B = 1;
   private static final int DOT_C = 2;
   private static final int[] DOT_COLORS = {0xFFE5484D, 0xFF3E8BFF, 0xFF46C25A};
   /** The dot being dragged, or -1. */
   private int dotDrag = -1;

   private boolean dotsShown() {
      // a river's name runs along it by itself: its dots only once it has a line of its own
      return this.map != null && this.editor == null
         && (this.values.shape() != MapObjectType.Geometry.LINE || this.values.hasPath());
   }

   /** Height the name sits at: the ground for a shape (as drawn), the object's own height for a point. */
   private double labelY() {
      double[] p = this.previewPosition();
      if (this.values.shape() == MapObjectType.Geometry.POINT) {
         return p[1];
      }
      return MapObjectLayer.groundY(p[0], p[2], p[1], MapObjectLayer.water(this.values));
   }

   /**
    * Screen positions of the three dots: where the line is, or (no line yet) along the plain name, from the start of
    * its text to the end, so the first drag starts from what is on screen.
    */
   private float[][] dotScreens() {
      MapObjectLayer.Projector projector = this.map.projector();
      if (this.values.hasPath()) {
         double[][] world = {this.values.labelA, this.values.labelB, this.values.labelC};
         float[][] out = new float[3][];
         for (int i = 0; i < 3; i++) {
            double[] w = world[i];
            if (w == null) {
               continue;
            }
            out[i] = projector.project(w[0], w[1], w[2]);
         }
         if (out[0] == null || out[1] == null) {
            return null;
         }
         if (out[2] == null) {
            out[2] = new float[]{(out[0][0] + out[1][0]) / 2.0F, (out[0][1] + out[1][1]) / 2.0F};
         }
         return out;
      }
      double[] p = this.previewPosition();
      float[] at = projector.project(p[0], this.labelY(), p[2]);
      if (at == null) {
         return null;
      }
      Font font = net.minecraft.client.Minecraft.getInstance().font;
      float scale = this.values.scale();
      String name = this.nameBox != null ? this.nameBox.getValue() : this.values.name == null ? "" : this.values.name;
      float half = Math.max(16.0F, font.width(name) * scale / 2.0F);
      float textH = 8.0F * scale;
      // the middle of the text, as the plain name is drawn
      float cy = this.values.hideDot || this.values.shape() != MapObjectType.Geometry.POINT ? at[1]
         : at[1] - this.values.objectSize().dot - 3.0F - textH / 2.0F;
      // the line runs just under the text, which sits on it
      float line = cy + 6.0F * scale;
      return new float[][]{{at[0] - half, line}, {at[0] + half, line}, {at[0], line}};
   }

   /** Turns the dots on screen into a line on the ground, the first time one is dragged. */
   private boolean makePath(float[][] screens) {
      double y = this.labelY();
      double[][] world = new double[3][];
      for (int i = 0; i < 3; i++) {
         double[] g = this.map.ground(screens[i][0], screens[i][1], y);
         if (g == null) {
            return false;
         }
         world[i] = new double[]{g[0], y, g[1]};
      }
      this.values.labelA = world[DOT_A];
      this.values.labelB = world[DOT_B];
      this.values.labelC = world[DOT_C];
      return true;
   }

   private boolean dotPress(double x, double y, boolean ctrl) {
      if (!this.dotsShown() || this.contains(x, y)) {
         return false;
      }
      float[][] screens = this.dotScreens();
      if (screens == null) {
         return false;
      }
      int best = -1;
      double bestD = 7.0;
      // the bend dot first: at a straight line it sits between the others
      for (int i : new int[]{DOT_C, DOT_A, DOT_B}) {
         double d = Math.hypot(x - screens[i][0], y - screens[i][1]);
         if (d < bestD) {
            bestD = d;
            best = i;
         }
      }
      if (best < 0) {
         return false;
      }
      if (ctrl) {
         // Ctrl+click: a plain name again
         this.values.labelA = null;
         this.values.labelB = null;
         this.values.labelC = null;
         return true;
      }
      if (!this.values.hasPath() && !this.makePath(screens)) {
         return false;
      }
      if (this.values.labelC == null) {
         double[] a = this.values.labelA;
         double[] b = this.values.labelB;
         this.values.labelC = new double[]{(a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0, (a[2] + b[2]) / 2.0};
      }
      this.dotDrag = best;
      return true;
   }

   private void dotDrag(double x, double y) {
      double[][] dots = {this.values.labelA, this.values.labelB, this.values.labelC};
      double[] moving = dots[this.dotDrag];
      double[] g = this.map.ground(x, y, moving[1]);
      if (g == null) {
         return;
      }
      if (this.dotDrag == DOT_C) {
         moving[0] = g[0];
         moving[2] = g[1];
         return;
      }
      // the bend keeps its place relative to the two ends: along the line and off to its side
      double[] a = this.values.labelA;
      double[] b = this.values.labelB;
      double[] c = this.values.labelC;
      double dx = b[0] - a[0];
      double dz = b[2] - a[2];
      double len2 = dx * dx + dz * dz;
      double t = len2 < 1.0E-9 ? 0.5 : ((c[0] - a[0]) * dx + (c[2] - a[2]) * dz) / len2;
      double side = len2 < 1.0E-9 ? 0.0 : ((c[0] - a[0]) * -dz + (c[2] - a[2]) * dx) / len2;
      moving[0] = g[0];
      moving[2] = g[1];
      dx = b[0] - a[0];
      dz = b[2] - a[2];
      c[0] = a[0] + dx * t - dz * side;
      c[2] = a[2] + dz * t + dx * side;
   }

   private void drawDots(GuiGraphicsExtractor g) {
      if (!this.dotsShown()) {
         return;
      }
      float[][] screens = this.dotScreens();
      if (screens == null) {
         return;
      }
      if (!this.values.hasPath()) {
         // where the name's line is now: a thin guide from start to end
         MapObjectLayer.polyline(g, new float[]{screens[0][0], screens[0][1], screens[1][0], screens[1][1]}, false, 1.0F, 0x80FFFFFF);
      }
      for (int i : new int[]{DOT_A, DOT_B, DOT_C}) {
         float x = screens[i][0];
         float y = screens[i][1];
         float r = i == this.dotDrag ? 3.5F : 2.5F;
         Shape.fill(g, x - r - 1.0F, y - r - 1.0F, 2.0F * r + 2.0F, 2.0F * r + 2.0F, r + 1.0F, 0xE0101014);
         Shape.fill(g, x - r, y - r, 2.0F * r, 2.0F * r, r, DOT_COLORS[i]);
      }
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
      if (this.editor != null) {
         return false;
      }
      return this.pick == PICK_OBJECT && x >= this.panelX && x < this.panelX + this.panelW && y >= this.panelY && y < this.panelY + this.panelH
         || this.typeBox != null && (this.typeBox.listContains(x, y) || this.sizeBox.listContains(x, y) || this.parentBox.listContains(x, y));
   }

   @Override
   public boolean escape() {
      if (this.editor != null) {
         this.editor.cancel();
         return true;
      }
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
      if (this.editor != null) {
         return;
      }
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
         default -> {
            // put by hand: no longer follows the shape
            this.labelAuto = false;
            // the name's line comes along
            double dx = x - this.previewPosition()[0];
            double dz = z - this.previewPosition()[2];
            for (double[] dot : new double[][]{this.values.labelA, this.values.labelB, this.values.labelC}) {
               if (dot != null) {
                  dot[0] += dx;
                  dot[2] += dz;
               }
            }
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
      if (this.editor != null) {
         this.editor.done();
         return;
      }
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
      if (this.editor != null) {
         this.editor.extractToolbar(graphics, font, this.screenWidth);
         return;
      }
      if (this.pick != PICK_OBJECT) {
         // just the instruction, in a strip at the top
         Component text = Component.translatable(switch (this.pick) {
            case 1 -> "screen.voxymapaddon.object.pick.a";
            case 2 -> "screen.voxymapaddon.object.pick.b";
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
      if (this.editor != null) {
         this.editor.mouse(x, y);
      }
   }

   @Override
   public void extractOverlay(GuiGraphicsExtractor graphics, Font font) {
      if (this.pick != PICK_OBJECT || this.editor != null) {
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
         dev.aell.voxymapaddon.client.ui.style.Icons.SHUFFLE.draw(graphics, this.rollButton.getX() + 6, this.rollButton.getY() + 6, 0xFFFFFFFF);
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

      /** The form's rows changed: lay it out again. */
      default void relayout() {
      }

      /** Typing should go to the name again (the shape editor had the keys). */
      default void focusName() {
      }
   }
}
