package dev.aell.voxymapaddon.client.shapes;

import java.util.ArrayList;
import java.util.List;

/** Одна нарисованная фигура: где (мир) и какие именно метки ей принадлежат (по id меток нашей карты). */
public final class ShapeRecord {
   public String id;
   public String worldId;
   public String shapeType;
   public String displayName;
   public int centerX;
   public int centerZ;
   public long createdAt;
   public Double width;
   public Double height;
   public Integer rotation;
   public String densityMode;
   public Integer count;
   public Integer spacing;
   public Integer colorIndex;
   public String symbol;
   public List<String> waypointIds = new ArrayList<>();
}
