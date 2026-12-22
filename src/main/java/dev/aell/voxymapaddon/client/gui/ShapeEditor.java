package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.objects.FeatureTracer;
import dev.aell.voxymapaddon.client.objects.HeightCache;
import dev.aell.voxymapaddon.client.objects.MapObject;
import dev.aell.voxymapaddon.client.objects.MapObjectType;
import dev.aell.voxymapaddon.client.objects.ShapeOps;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Edits the shape of an area (lake, sea, region, country) or the course of a river, on the map:
 * <ul>
 *    <li>Pencil: draw round a piece of land to add it (Ctrl: cut it out). The first loop is the shape itself; later
 *    ones join it. For a river, the line drawn becomes its course.</li>
 *    <li>Points: drag a corner, drag an edge to bend it, Ctrl+click (or Delete over it) to drop a corner.</li>
 *    <li>Wand: click to add the same-biome patch, Ctrl+click to take it away.</li>
 * </ul>
 * Undo and redo, widen and trim, Done and Cancel are on its toolbar along the top. Dragging with Shift (or with the
 * Points and Wand tools, anywhere off the shape) still moves the map.
 */
final class ShapeEditor {
   /** What the editor needs of the map screen. */
   interface MapAccess {
      /** Ground point (x, z) under the mouse on the level {@code y}, or null. */
      double[] ground(double screenX, double screenY, double y);

      MapObjectLayer.Projector projector();

      double blocksPerPixel();
   }

   enum Tool {
      PENCIL("pencil"),
      POINTS("points"),
      WAND("wand");

      final String key;

      Tool(String key) {
         this.key = key;
      }
   }

   /** The shape's own state, for undo. */
   record Snapshot(List<List<double[]>> rings, List<double[]> line, double width, String geometry) {
      static Snapshot of(MapObject values) {
         return new Snapshot(MapObject.copyRings(values.rings), MapObject.copyPoints(values.line), values.width, values.geometry);
      }

      void apply(MapObject values) {
         values.rings = MapObject.copyRings(this.rings);
         values.line = MapObject.copyPoints(this.line);
         values.width = this.width;
         values.geometry = this.geometry;
      }
   }

   /** Undo and redo of shape changes; kept by the form, so its own Undo button reaches edits made here too. */
   static final class History {
      private static final int MAX = 80;
      private final Deque<Snapshot> undo = new ArrayDeque<>();
      private final Deque<Snapshot> redo = new ArrayDeque<>();

      void push(MapObject values) {
         this.undo.push(Snapshot.of(values));
         while (this.undo.size() > MAX) {
            this.undo.removeLast();
         }
         this.redo.clear();
      }

      boolean canUndo() {
         return !this.undo.isEmpty();
      }

      boolean canRedo() {
         return !this.redo.isEmpty();
      }

      boolean undo(MapObject values) {
         if (this.undo.isEmpty()) {
            return false;
         }
         this.redo.push(Snapshot.of(values));
         this.undo.pop().apply(values);
         return true;
      }

      boolean redo(MapObject values) {
         if (this.redo.isEmpty()) {
            return false;
         }
         this.undo.push(Snapshot.of(values));
         this.redo.pop().apply(values);
         return true;
      }
   }

   /** The form behind the editor. */
   interface Owner {
      /** The shape changed: the form moves the name to suit, if it was not placed by hand. */
      void shapeChanged();

      /** The editor closed (kept or not). */
      void closed(boolean kept);
   }

   private record Button(int x, int y, int w, int h, String key, Runnable action, boolean active, boolean on) {
      boolean contains(double mx, double my) {
         return mx >= this.x && mx < this.x + this.w && my >= this.y && my < this.y + this.h;
      }
   }

   private static final int BAR_Y = 3;
   private static final int BAR_H = 16;
   private static final float VERTEX_REACH = 6.0F;
   private static final float EDGE_REACH = 5.0F;
   private static final double DEFAULT_RIVER_WIDTH = 8.0;

   private final MapObject values;
   private final History history;
   private final Owner owner;
   private final MapAccess map;
   private final Snapshot start;
   private final int historyAtStart;
   private Tool tool;
   private List<Button> buttons = List.of();
   private int barX0;
   private int barX1;
   private int mouseX = -1000;
   private int mouseY = -1000;
   private boolean busy;
   private Component message;
   private long messageUntil;

   // a pencil stroke being drawn
   private List<double[]> stroke;
   private boolean strokeRemoves;
   private float lastStrokeX;
   private float lastStrokeY;

   // a point being dragged
   private List<double[]> dragList;
   private int dragIndex = -1;
   private boolean dragMoved;
   private boolean dragPushed;

   // a wand click waits for the release, so a drag still pans
   private boolean wandPending;
   private boolean wandRemoves;
   private double pressX;
   private double pressY;

   ShapeEditor(MapObject values, History history, Owner owner, MapAccess map, Tool tool) {
      this.values = values;
      this.history = history;
      this.owner = owner;
      this.map = map;
      this.start = Snapshot.of(values);
      this.historyAtStart = history.undo.size();
      this.tool = tool == Tool.WAND && this.line() ? Tool.POINTS : tool;
   }

   /** A river (its course is a line) rather than an area. */
   boolean line() {
      return this.values.kind().geometry() == MapObjectType.Geometry.LINE;
   }

   private boolean empty() {
      return this.line() ? this.values.line == null || this.values.line.size() < 2 : this.values.rings == null || this.values.rings.isEmpty();
   }

   // ------------------------------------------------------------------ edits

   private void setRings(List<List<double[]>> rings) {
      this.history.push(this.values);
      this.values.rings = rings;
      this.values.geometry = MapObjectType.Geometry.AREA.name();
      this.owner.shapeChanged();
   }

   private void setLine(List<double[]> line) {
      this.history.push(this.values);
      this.values.line = line;
      if (this.values.width <= 0.0) {
         this.values.width = DEFAULT_RIVER_WIDTH;
      }
      this.values.geometry = MapObjectType.Geometry.LINE.name();
      this.rebuildWater();
      this.owner.shapeChanged();
   }

   /** A river's water, drawn from its course and width. */
   private void rebuildWater() {
      this.values.rings = ShapeOps.buffer(this.values.line, this.values.width);
   }

   void undo() {
      if (this.history.undo(this.values)) {
         this.owner.shapeChanged();
      }
   }

   void redo() {
      if (this.history.redo(this.values)) {
         this.owner.shapeChanged();
      }
   }

   /** Up: widen (a margin round an area, a wider river), Down: trim. A step is a few pixels at this zoom. */
   void grow(int direction) {
      Component said = this.growBy(direction);
      if (said != null) {
         this.say(said);
      }
   }

   /** As {@link #grow}, saying how much (or null when nothing changed). */
   Component growBy(int direction) {
      double bpp = this.map.blocksPerPixel();
      if (this.line()) {
         if (this.empty()) {
            return null;
         }
         double step = Math.max(2.0, Math.round(2.0 * bpp));
         this.history.push(this.values);
         this.values.width = Math.clamp(this.values.width + direction * step, 2.0, 4096.0);
         this.rebuildWater();
         this.owner.shapeChanged();
         return Component.translatable("screen.voxymapaddon.shape.width", Math.round(this.values.width));
      }
      if (this.empty()) {
         return null;
      }
      double step = Math.max(4.0, Math.round(6.0 * bpp));
      List<List<double[]>> grown = ShapeOps.offset(this.values.rings, direction * step);
      if (grown.isEmpty()) {
         return Component.translatable("screen.voxymapaddon.shape.too_small");
      }
      this.setRings(grown);
      return Component.translatable("screen.voxymapaddon.shape.margin", (direction > 0 ? "+" : "-") + Math.round(step));
   }

   private void wand(double x, double z, boolean removes) {
      FeatureTracer.Sampler sampler = FeatureTracer.sampler();
      if (sampler == null || this.busy) {
         return;
      }
      this.busy = true;
      FeatureTracer.wandEdit(sampler, MapObject.copyRings(this.values.rings), x, z, removes).whenComplete((rings, error) ->
         Minecraft.getInstance().execute(() -> {
            this.busy = false;
            if (rings == null) {
               this.say(Component.translatable(error == null ? "screen.voxymapaddon.wand.too_far" : "screen.voxymapaddon.feature.failed"));
            } else if (rings.isEmpty() && !removes) {
               this.say(Component.translatable("screen.voxymapaddon.wand.empty"));
            } else {
               this.setRings(rings);
            }
         }));
   }

   void done() {
      this.owner.closed(true);
   }

   void cancel() {
      // back to how it was, and its undo steps with it
      this.start.apply(this.values);
      while (this.history.undo.size() > this.historyAtStart) {
         this.history.undo.pop();
      }
      this.history.redo.clear();
      this.owner.closed(false);
   }

   private void say(Component text) {
      this.message = text;
      this.messageUntil = System.nanoTime() + 2_500_000_000L;
   }

   // ------------------------------------------------------------------ mouse and keys

   /** Ground under the mouse, on the terrain there (a few rounds: guess a height, look it up, look again). */
   private double[] ground(double sx, double sy) {
      // Within a stroke, start from the last point's height: the ground changes little between two samples, and a
      // fresh guess each time would flip between a roof and the street beside it, which in a tilted view are far apart
      // on the map and make the stroke jagged. The lowest ground nearby is used for the same reason.
      double y = Double.isNaN(this.pickY) ? this.values.y : this.pickY;
      double[] at = this.map.ground(sx, sy, y);
      for (int i = 0; i < 4 && at != null; i++) {
         double h = MapObjectLayer.lowGround(at[0], at[1], y, MapObjectLayer.water(this.values));
         if (Math.abs(h - y) < 1.0) {
            break;
         }
         // move part of the way, so an edge between two heights settles instead of bouncing
         y += (h - y) * 0.6;
         double[] next = this.map.ground(sx, sy, y);
         if (next == null) {
            break;
         }
         at = next;
      }
      if (at != null) {
         this.pickY = y;
      }
      return at;
   }

   /** Height the last picked point was found at during this press (NaN: none yet). */
   private double pickY = Double.NaN;

   /** @return true when the editor takes this press (and the drag that follows); false lets the map pan. */
   boolean press(double sx, double sy, int button, boolean shift, boolean ctrl) {
      this.pickY = Double.NaN;
      this.mouseX = (int)sx;
      this.mouseY = (int)sy;
      if (button == 1 && sy >= BAR_Y - 2 && sy < BAR_Y + BAR_H + 2 && sx >= this.barX0 && sx < this.barX1) {
         for (Button b : this.buttons) {
            if (b.contains(sx, sy) && b.active) {
               dev.aell.voxymapaddon.client.ui.style.UiStyles.current().click();
               b.action.run();
            }
         }
         return true;
      }
      if (button != 1 || shift && this.tool != Tool.POINTS) {
         return false;
      }
      this.pressX = sx;
      this.pressY = sy;
      switch (this.tool) {
         case PENCIL -> {
            double[] at = this.ground(sx, sy);
            if (at == null) {
               return false;
            }
            this.stroke = new ArrayList<>();
            this.stroke.add(at);
            this.strokeRemoves = ctrl;
            this.lastStrokeX = (float)sx;
            this.lastStrokeY = (float)sy;
            return true;
         }
         case POINTS -> {
            return this.pressPoints(sx, sy, shift, ctrl);
         }
         case WAND -> {
            this.wandPending = true;
            this.wandRemoves = ctrl;
            return false;
         }
      }
      return false;
   }

   private boolean pressPoints(double sx, double sy, boolean shift, boolean ctrl) {
      int[] vertex = this.vertexAt(sx, sy);
      if (vertex != null) {
         List<double[]> list = this.list(vertex[0]);
         if (ctrl) {
            this.deleteVertex(vertex);
            return true;
         }
         this.dragList = list;
         this.dragIndex = vertex[1];
         this.dragMoved = false;
         this.dragPushed = false;
         return true;
      }
      int[] edge = this.edgeAt(sx, sy);
      if (edge != null && !ctrl) {
         double[] at = this.ground(sx, sy);
         if (at == null) {
            return false;
         }
         this.history.push(this.values);
         List<double[]> list = this.list(edge[0]);
         list.add(edge[1] + 1, at);
         this.dragList = list;
         this.dragIndex = edge[1] + 1;
         this.dragMoved = true;
         this.dragPushed = true;
         this.changedPoints();
         return true;
      }
      if (shift && this.line() && !this.empty()) {
         // Shift+click past an end carries the river on to there
         double[] at = this.ground(sx, sy);
         if (at == null) {
            return false;
         }
         List<double[]> line = this.values.line;
         double[] first = line.get(0);
         double[] last = line.get(line.size() - 1);
         this.history.push(this.values);
         int index;
         if (Math.hypot(at[0] - first[0], at[1] - first[1]) < Math.hypot(at[0] - last[0], at[1] - last[1])) {
            line.add(0, at);
            index = 0;
         } else {
            line.add(at);
            index = line.size() - 1;
         }
         this.dragList = line;
         this.dragIndex = index;
         this.dragMoved = true;
         this.dragPushed = true;
         this.changedPoints();
         return true;
      }
      return false;
   }

   void drag(double sx, double sy) {
      this.mouseX = (int)sx;
      this.mouseY = (int)sy;
      if (this.stroke != null) {
         // a point every couple of pixels is as fine as a hand draws
         if (Math.hypot(sx - this.lastStrokeX, sy - this.lastStrokeY) >= 2.0) {
            double[] at = this.ground(sx, sy);
            if (at != null) {
               this.stroke.add(at);
               this.lastStrokeX = (float)sx;
               this.lastStrokeY = (float)sy;
            }
         }
      } else if (this.dragList != null) {
         double[] at = this.ground(sx, sy);
         if (at != null && this.dragIndex < this.dragList.size()) {
            if (!this.dragPushed) {
               this.history.push(this.values);
               this.dragPushed = true;
               // the history copy is apart from the live lists: the drag goes on in the same list
            }
            this.dragList.set(this.dragIndex, at);
            this.dragMoved = true;
         }
      }
   }

   void release(double sx, double sy) {
      if (this.stroke != null) {
         List<double[]> drawn = this.stroke;
         this.stroke = null;
         this.finishStroke(drawn, this.strokeRemoves);
      }
      if (this.dragList != null) {
         this.dragList = null;
         this.dragIndex = -1;
         if (this.dragMoved) {
            this.changedPoints();
         }
      }
      if (this.wandPending) {
         this.wandPending = false;
         if (Math.hypot(sx - this.pressX, sy - this.pressY) <= 4.0) {
            double[] at = this.ground(sx, sy);
            if (at != null) {
               this.wand(at[0], at[1], this.wandRemoves);
            }
         }
      }
   }

   private void finishStroke(List<double[]> drawn, boolean removes) {
      double bpp = this.map.blocksPerPixel();
      if (drawn.size() < 3) {
         return;
      }
      List<double[]> simple = ShapeOps.simplify(drawn, Math.max(0.5, bpp * 1.2));
      if (this.line()) {
         if (simple.size() >= 2) {
            this.setLine(simple);
         }
         return;
      }
      if (simple.size() < 3) {
         return;
      }
      List<List<double[]>> rings = ShapeOps.combine(this.values.rings, simple, removes, bpp * 0.75);
      if (rings.isEmpty() && !removes) {
         this.say(Component.translatable("screen.voxymapaddon.shape.too_small"));
         return;
      }
      this.setRings(rings);
   }

   private void changedPoints() {
      if (this.line()) {
         this.rebuildWater();
      }
      this.owner.shapeChanged();
   }

   private void deleteVertex(int[] vertex) {
      this.history.push(this.values);
      List<double[]> list = this.list(vertex[0]);
      list.remove(vertex[1]);
      if (!this.line() && list.size() < 3) {
         this.values.rings.remove(vertex[0]);
      }
      this.changedPoints();
   }

   /** @return true when the key was the editor's. Key numbers are the map screen's (USB usage codes). */
   boolean key(int keyCode, boolean ctrl, boolean shift) {
      switch (keyCode) {
         case 41 -> this.cancel();
         case 40, 88 -> this.done();
         case 82 -> this.grow(1);
         case 81 -> this.grow(-1);
         case 29 -> {
            if (!ctrl) {
               return false;
            }
            if (shift) {
               this.redo();
            } else {
               this.undo();
            }
         }
         case 28 -> {
            if (!ctrl) {
               return false;
            }
            this.redo();
         }
         case 30 -> this.tool = Tool.PENCIL;
         case 31 -> this.tool = Tool.POINTS;
         case 32 -> {
            if (!this.line()) {
               this.tool = Tool.WAND;
            }
         }
         case 76, 42 -> {
            int[] vertex = this.tool == Tool.POINTS ? this.vertexAt(this.mouseX, this.mouseY) : null;
            if (vertex == null) {
               return false;
            }
            this.deleteVertex(vertex);
         }
         default -> {
            return false;
         }
      }
      return true;
   }

   void mouse(int x, int y) {
      if (this.stroke == null && this.dragList == null) {
         this.mouseX = x;
         this.mouseY = y;
      }
   }

   // ------------------------------------------------------------------ hit tests on the drawn shape

   /** The point lists edited: the river's line, or each ring of an area. */
   private int lists() {
      if (this.line()) {
         return this.values.line == null ? 0 : 1;
      }
      return this.values.rings == null ? 0 : this.values.rings.size();
   }

   private List<double[]> list(int index) {
      return this.line() ? this.values.line : this.values.rings.get(index);
   }

   private float[] screen(List<double[]> list) {
      return MapObjectLayer.project(this.map.projector(), list, this.values.y, MapObjectLayer.water(this.values));
   }

   /** {list, index} of the corner under the mouse, or null. */
   private int[] vertexAt(double sx, double sy) {
      int[] best = null;
      double bestD = VERTEX_REACH;
      for (int l = 0; l < this.lists(); l++) {
         float[] s = this.screen(this.list(l));
         if (s == null) {
            continue;
         }
         for (int i = 0; i + 1 < s.length; i += 2) {
            double d = Math.hypot(sx - s[i], sy - s[i + 1]);
            if (d <= bestD) {
               bestD = d;
               best = new int[]{l, i / 2};
            }
         }
      }
      return best;
   }

   /** {list, index of the edge's first corner} of the edge under the mouse, or null. */
   private int[] edgeAt(double sx, double sy) {
      int[] best = null;
      double bestD = EDGE_REACH;
      for (int l = 0; l < this.lists(); l++) {
         float[] s = this.screen(this.list(l));
         if (s == null) {
            continue;
         }
         int n = s.length / 2;
         int edges = this.line() ? n - 1 : n;
         for (int i = 0; i < edges; i++) {
            int j = (i + 1) % n;
            double d = ShapeOps.segmentDistance(sx, sy, s[i * 2], s[i * 2 + 1], s[j * 2], s[j * 2 + 1]);
            if (d <= bestD) {
               bestD = d;
               best = new int[]{l, i};
            }
         }
      }
      return best;
   }

   // ------------------------------------------------------------------ drawing

   /** Corners, the stroke being drawn, the brush of each tool. Over the map, under the panels. */
   void extractMap(GuiGraphicsExtractor g) {
      if (this.tool == Tool.POINTS) {
         int[] hoverVertex = this.dragList != null ? null : this.vertexAt(this.mouseX, this.mouseY);
         int total = 0;
         for (int l = 0; l < this.lists(); l++) {
            total += this.list(l).size();
         }
         for (int l = 0; l < this.lists(); l++) {
            float[] s = this.screen(this.list(l));
            if (s == null) {
               continue;
            }
            for (int i = 0; i + 1 < s.length; i += 2) {
               float x = s[i];
               float y = s[i + 1];
               // a big outline shows its corners near the mouse only
               if (total > 600 && Math.hypot(x - this.mouseX, y - this.mouseY) > 80.0) {
                  continue;
               }
               boolean hot = hoverVertex != null && hoverVertex[0] == l && hoverVertex[1] == i / 2
                  || this.dragList == this.list(l) && this.dragIndex == i / 2;
               float r = hot ? 3.5F : 2.0F;
               g.fill(Math.round(x - r - 1), Math.round(y - r - 1), Math.round(x + r + 1), Math.round(y + r + 1), 0xC0000000);
               g.fill(Math.round(x - r), Math.round(y - r), Math.round(x + r), Math.round(y + r), hot ? Ui.ACCENT : 0xFFFFFFFF);
            }
         }
         if (hoverVertex == null && this.dragList == null) {
            int[] edge = this.edgeAt(this.mouseX, this.mouseY);
            if (edge != null) {
               // where a new corner would go
               g.fill(this.mouseX - 2, this.mouseY - 2, this.mouseX + 2, this.mouseY + 2, 0xFFFFD866);
            }
         }
      }
      if (this.stroke != null && this.stroke.size() >= 2) {
         float[] s = this.screen(this.stroke);
         if (s != null) {
            int color = this.strokeRemoves ? 0xFFFF6B5B : 0xFFFFFFFF;
            MapObjectLayer.polyline(g, s, false, 1.5F, color);
            if (!this.line()) {
               // the loop closes back to where it began
               MapObjectLayer.polyline(g, new float[]{s[s.length - 2], s[s.length - 1], s[0], s[1]}, false, 1.0F, Ui.withAlpha(color, 0.45F));
            }
         }
      }
      if (this.tool == Tool.PENCIL && this.stroke == null && this.mouseY > BAR_Y + BAR_H + 14) {
         // a small cross for the pencil's tip
         g.fill(this.mouseX - 4, this.mouseY, this.mouseX + 5, this.mouseY + 1, 0xC0FFFFFF);
         g.fill(this.mouseX, this.mouseY - 4, this.mouseX + 1, this.mouseY + 5, 0xC0FFFFFF);
      }
   }

   /** The toolbar along the top and the line of help under it. */
   void extractToolbar(GuiGraphicsExtractor g, Font font, int screenWidth) {
      List<Button> out = new ArrayList<>();
      String[] keys = {"pencil", "points", "wand", "|", "undo", "redo", "|", "shrink", "grow", "|", "done", "cancel"};
      int gap = 2;
      int total = 0;
      for (String key : keys) {
         total += key.equals("|") ? 6 : font.width(this.label(key)) + 10 + gap;
      }
      int x = (screenWidth - total) / 2;
      this.barX0 = x - 4;
      this.barX1 = x + total + 2;
      Shape.fill(g, this.barX0, BAR_Y - 2, this.barX1 - this.barX0, BAR_H + 4, Ui.R_PANEL, Ui.PANEL);
      Shape.stroke(g, this.barX0, BAR_Y - 2, this.barX1 - this.barX0, BAR_H + 4, Ui.R_PANEL, 1.0F, Ui.EDGE);
      Button hovered = null;
      for (String key : keys) {
         if (key.equals("|")) {
            g.fill(x + 2, BAR_Y + 3, x + 3, BAR_Y + BAR_H - 3, Ui.EDGE);
            x += 6;
            continue;
         }
         int w = font.width(this.label(key)) + 10;
         Button b = new Button(x, BAR_Y, w, BAR_H, key, this.action(key), this.active(key), this.on(key));
         out.add(b);
         boolean over = b.contains(this.mouseX, this.mouseY);
         if (over) {
            hovered = b;
         }
         int fill = b.on ? Ui.ACCENT : over && b.active ? 0x40FFFFFF : 0x18FFFFFF;
         Shape.fill(g, b.x, b.y, b.w, b.h, 4.0F, fill);
         int text = !b.active ? 0xFF6A6A74 : b.on ? 0xFFFFFFFF : Ui.TEXT;
         g.text(font, this.label(key), b.x + 5, b.y + 4, text, false);
         x += w + gap;
      }
      this.buttons = out;

      // help: a recent message, else what the button under the mouse does, else how the tool works
      Component help;
      int color = 0xFFFFD866;
      if (this.message != null && System.nanoTime() < this.messageUntil) {
         help = this.message;
         color = 0xFFFFFFFF;
      } else if (this.busy) {
         help = Component.translatable("screen.voxymapaddon.wand.busy");
      } else if (hovered != null) {
         help = Component.translatable("screen.voxymapaddon.shape." + hovered.key + ".tip");
      } else {
         String which = this.line() ? "line_" + this.tool.key : this.tool.key;
         help = Component.translatable("screen.voxymapaddon.shape.help." + (this.empty() && this.tool == Tool.PENCIL && !this.line() ? "first" : which));
      }
      List<net.minecraft.util.FormattedCharSequence> lines = font.split(help, Math.min(screenWidth - 20, 400));
      int w = 0;
      for (net.minecraft.util.FormattedCharSequence line : lines) {
         w = Math.max(w, font.width(line));
      }
      int hy = BAR_Y + BAR_H + 4;
      int hx = (screenWidth - w) / 2 - 6;
      Shape.fill(g, hx, hy, w + 12, lines.size() * 10 + 4, 4.0F, 0xD0141418);
      for (int i = 0; i < lines.size(); i++) {
         g.text(font, lines.get(i), (screenWidth - font.width(lines.get(i))) / 2, hy + 3 + i * 10, color, false);
      }
   }

   private Component label(String key) {
      return Component.translatable("screen.voxymapaddon.shape." + key);
   }

   private Runnable action(String key) {
      return switch (key) {
         case "pencil" -> () -> this.tool = Tool.PENCIL;
         case "points" -> () -> this.tool = Tool.POINTS;
         case "wand" -> () -> this.tool = Tool.WAND;
         case "undo" -> this::undo;
         case "redo" -> this::redo;
         case "shrink" -> () -> this.grow(-1);
         case "grow" -> () -> this.grow(1);
         case "done" -> this::done;
         default -> this::cancel;
      };
   }

   private boolean active(String key) {
      return switch (key) {
         case "wand" -> !this.line();
         case "undo" -> this.history.canUndo();
         case "redo" -> this.history.canRedo();
         case "shrink", "grow" -> !this.empty();
         default -> true;
      };
   }

   private boolean on(String key) {
      return key.equals(this.tool.key);
   }
}
