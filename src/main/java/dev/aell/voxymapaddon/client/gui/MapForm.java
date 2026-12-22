package dev.aell.voxymapaddon.client.gui;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;

/** A form panel over the map (waypoint, map object): the map screen hosts whichever one is open the same way. */
interface MapForm {
   List<AbstractWidget> widgets();

   List<AbstractWidget> layout(Font font, int screenWidth, int screenHeight, int preferredTop);

   EditBox nameBox();

   boolean typing(GuiEventListener focused);

   boolean contains(double x, double y);

   /** A click on the map while the form is open. */
   void moveTo(double x, double y, double z);

   double[] previewPosition();

   void submit();

   void setHint(Component hint);

   void extractPanel(GuiGraphicsExtractor graphics, Font font);

   void extractOverlay(GuiGraphicsExtractor graphics, Font font);

   int color();

   /** Where the mouse is, before the panel is drawn. */
   default void mouse(int x, int y) {
   }

   /** Esc: closes an open list first; false when there was nothing to close. */
   default boolean escape() {
      return false;
   }

   /** Up (+1) or Down (-1) while the form is open; true when the form used it. */
   default boolean arrowKey(int delta) {
      return false;
   }

   /** How the form's shape editor reaches the map. */
   default void setMap(ShapeEditor.MapAccess map) {
   }

   /** The shape editor is open: map presses, drags, keys go to it first. */
   default boolean editingShape() {
      return false;
   }

   /** A press on the map while editing; true when the editor takes it (and its drag). */
   default boolean mapPress(double x, double y, int button, boolean shift, boolean ctrl) {
      return false;
   }

   default void mapDrag(double x, double y) {
   }

   /** Every left release while editing, taken or not (a wand click waits for it). */
   default void mapRelease(double x, double y) {
   }

   default boolean editorKey(int keyCode, boolean ctrl, boolean shift) {
      return false;
   }

   /** Drawn over the map objects: the editor's corners and pencil stroke. */
   default void extractMap(GuiGraphicsExtractor graphics) {
   }
}
