package dev.aell.voxymapaddon.client.nav;

import java.util.List;

/**
 * Готовый маршрут. {@code direct} — прямая линия, потому что пути по изученной местности нет.
 * {@code rocketsNeeded}/{@code cruiseY} заполнены только у полёта на элитрах.
 */
public record Route(List<Point> points, double seconds, double length, boolean direct, int rocketsNeeded, int cruiseY) {
   public Route {
      points = List.copyOf(points);
   }

   public boolean flight() {
      return !this.points.isEmpty() && this.points.getFirst().mode() == TravelMode.ELYTRA;
   }

   /** Прямая линия от игрока до цели без планирования. */
   public static Route direct(double startX, double startY, double startZ, double goalX, double goalY, double goalZ) {
      double length = Math.hypot(goalX - startX, goalZ - startZ);
      List<Point> line = List.of(
         new Point(startX, startY, startZ, TravelMode.WALK, true),
         new Point(goalX, goalY, goalZ, TravelMode.WALK, true));
      return new Route(line, length * TravelMode.WALK.secondsPerBlock(), length, true, 0, 0);
   }

   /** Точка маршрута; {@code mode} и {@code unknown} относятся к отрезку, который начинается в ней. */
   public record Point(double x, double y, double z, TravelMode mode, boolean unknown) {
   }
}
