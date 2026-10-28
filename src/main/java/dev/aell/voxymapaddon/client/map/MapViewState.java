package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.bobby.WorldKey;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Режим большой карты между открытиями (в пределах сеанса игры): 2D/3D, пещеры, слои и высота среза с «Авто».
 * Из него же миникарта берёт режим, если включено «Миникарта повторяет режим карты».
 */
public final class MapViewState {
   public static boolean twoD = true;
   public static boolean cave;
   public static boolean layers;
   /** Высота среза; Integer.MIN_VALUE — ещё не выставлялась. */
   public static int sliceY = Integer.MIN_VALUE;
   public static boolean sliceAuto = true;
   /** Мир, в котором выставлен срез: в другом мире высота не переносится. */
   public static Object level;

   /** Измерение, выбранное в списке измерений (не своё); null — показывается мир игрока. Живёт до конца сеанса. */
   public static WorldKey viewedKey;
   /** 3D-карта показывает другое измерение: сущности и блок-сущности своего мира не рисуются. */
   public static boolean foreign3D;
   /** Сколько вызовов отрисовки Litematica пропущено в 3D другого измерения (для самотеста). */
   public static final java.util.concurrent.atomic.AtomicLong litematicaHidden = new java.util.concurrent.atomic.AtomicLong();

   private MapViewState() {
   }

   /** Срез выставлен в этом мире и его можно вернуть. */
   public static boolean sliceFor(ClientLevel current) {
      return sliceY != Integer.MIN_VALUE && level == current;
   }

   /** Высота среза для миникарты: при «Авто» — от игрока, как на большой карте (слои +1, пещеры +3). */
   static int effectiveSlice(ClientLevel current, double playerY) {
      int auto = (int)Math.floor(playerY) + (layers ? 1 : 3);
      return sliceAuto || !sliceFor(current) ? auto : sliceY;
   }
}
