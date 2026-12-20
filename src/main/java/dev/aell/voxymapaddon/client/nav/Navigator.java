package dev.aell.voxymapaddon.client.nav;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.VoxyPresence;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Маршруты по карте. Нужен Voxy: без него все методы ничего не делают, {@link #available()} = false.
 * <pre>
 * API (все вызовы из главного потока клиента):
 *   Navigator.available()           есть ли Voxy, то есть можно ли вообще строить маршруты
 *   Navigator.start(Target)         начать маршрут (старый сбрасывается); false, если Voxy нет или мира нет
 *   Navigator.stop()                сбросить маршрут и написать об этом в чат
 *   Navigator.active()              задана ли цель (маршрут может ещё строиться)
 *   Navigator.current()             Route или null, пока строится; точки у Route.points()
 *   Navigator.polyline()            точки линии для карты и миникарты (пусто, если маршрута нет)
 *   Navigator.alternative()         запасной наземный маршрут, когда выбран полёт (иначе null)
 *   Navigator.status()/progress()   IDLE/PLANNING/ACTIVE и положение игрока на линии
 *   Navigator.tick(Minecraft)       звать каждый тик клиента (END_CLIENT_TICK)
 *   RouteHud.extract(g, mc)         карточка маршрута вверху экрана, звать из HUD
 *   RouteHud.color(point)           цвет отрезка линии для карт
 *   RouteCommands.register()        команды /voxymap route ...
 * </pre>
 * Поиск идёт в отдельном потоке: любой новый план или stop() сдвигает поколение, и старый расчёт
 * сам обрывается и не попадает в результат. Перепланирование — если игрок ушёл с линии
 * или поменялись лодка/полёт, не чаще раза в 8 секунд.
 */
public final class Navigator {
   static final double ARRIVE_BLOCKS = 6.0;
   static final double OFF_ROUTE_BLOCKS = 16.0;
   static final double OFF_FLIGHT_BLOCKS = 96.0;
   static final int OFF_ROUTE_TICKS = 40;
   static final long REPLAN_COOLDOWN_NANOS = 8_000_000_000L;
   static final int CAPABILITY_CHECK_TICKS = 40;
   /** Quiet refresh from where the player is now: only after this far AND this long since the last plan. */
   static final double REFRESH_MOVE_BLOCKS = 32.0;
   static final long REFRESH_COOLDOWN_NANOS = 10_000_000_000L;
   /** Still this close to the line: the rest of the route is already the best one, nothing to plan. */
   static final double REFRESH_OFF_BLOCKS = 3.0;
   /** A refresh only plans the way back to the line this far ahead, then keeps the old route from there. */
   static final double REJOIN_AHEAD_BLOCKS = 160.0;
   private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, "VoxyMap route");
      thread.setDaemon(true);
      thread.setPriority(Thread.MIN_PRIORITY);
      return thread;
   });
   /** Номер текущего расчёта: сменился — прежний расчёт отменён. */
   private static final AtomicLong GENERATION = new AtomicLong();
   private static volatile Result pending;
   private static Target target;
   private static Route route;
   private static Route alternative;
   private static Capabilities planCaps = Capabilities.ON_FOOT;
   private static Status status = Status.IDLE;
   private static RouteProgress.State progress;
   private static int segmentHint;
   private static int offRouteTicks;
   private static int capabilityTicks;
   private static long lastPlanNanos;
   private static boolean announced;
   private static boolean groundMissing;
   /** On-foot mode found no land-only path and fell back to swimming. */
   private static boolean landFallback;
   /** A quiet re-plan is running: the current line stays shown and the HUD does not say "planning". */
   private static boolean refreshing;
   private static double planX;
   private static double planZ;
   /** The line from the player's place on the route to the goal (the part already walked is dropped). */
   private static List<Route.Point> ahead;
   private static Route aheadOf;

   private Navigator() {
   }

   public static boolean available() {
      return VoxyPresence.voxy();
   }

   public static boolean start(Target destination) {
      return start(Minecraft.getInstance(), destination);
   }

   public static boolean start(Minecraft minecraft, Target destination) {
      if (!available()) {
         if (minecraft.player != null) {
            minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.no_voxy"));
         }
         return false;
      }
      if (minecraft.level == null || minecraft.player == null || destination == null) {
         return false;
      }
      stopQuietly();
      target = destination;
      announced = false;
      plan(minecraft);
      return true;
   }

   public static void stop() {
      stop(Minecraft.getInstance());
   }

   public static void stop(Minecraft minecraft) {
      boolean wasActive = target != null;
      stopQuietly();
      if (wasActive && minecraft.player != null) {
         minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.stopped"));
      }
   }

   private static void stopQuietly() {
      GENERATION.incrementAndGet();
      pending = null;
      target = null;
      route = null;
      alternative = null;
      progress = null;
      status = Status.IDLE;
      segmentHint = 0;
      offRouteTicks = 0;
      groundMissing = false;
      landFallback = false;
      refreshing = false;
      ahead = null;
      aheadOf = null;
   }

   public static boolean active() {
      return target != null;
   }

   public static Target target() {
      return target;
   }

   public static Route current() {
      return route;
   }

   /** Та же линия под старым именем, как у верхнего API. */
   public static Route route() {
      return route;
   }

   public static Route alternative() {
      return alternative;
   }

   /** Точки основного маршрута для рисования на картах; пустой список, если маршрута нет. */
   public static List<Route.Point> polyline() {
      Route now = route;
      if (now == null) {
         return List.of();
      }
      List<Route.Point> trimmed = ahead;
      return trimmed != null && aheadOf == now ? trimmed : now.points();
   }

   /** The route from the player's nearest point on it onwards: walked parts disappear from the maps. */
   private static List<Route.Point> trim(Route line, RouteProgress.State state) {
      List<Route.Point> points = line.points();
      int segment = state.segment();
      if (points.size() < 2 || segment < 0 || segment >= points.size() - 1) {
         return points;
      }
      Route.Point a = points.get(segment);
      double[] at = RouteProgress.pointAhead(line, segment, state.along(), 0.0);
      java.util.ArrayList<Route.Point> out = new java.util.ArrayList<>(points.size() - segment);
      out.add(new Route.Point(at[0], at[1], at[2], a.mode(), a.unknown()));
      out.addAll(points.subList(segment + 1, points.size()));
      return out;
   }

   public static List<Route.Point> alternativePolyline() {
      Route now = alternative;
      return now == null ? List.of() : now.points();
   }

   public static Status status() {
      return status;
   }

   public static RouteProgress.State progress() {
      return progress;
   }

   /** Возможности игрока на момент последнего плана. */
   public static Capabilities capabilities() {
      return planCaps;
   }

   /** How routes get planned: on foot keeping dry, swimming allowed (default), or by rail (later). */
   public enum Style {
      WALK,
      SWIM,
      RAIL
   }

   public static Style style() {
      return dev.aell.voxymapaddon.client.map.VoxyMapSettings.routeStyle();
   }

   /** Pick a route mode; an active route is planned again with it. */
   public static void setStyle(Style style) {
      if (style == style()) {
         return;
      }
      dev.aell.voxymapaddon.client.map.VoxyMapSettings.setRouteStyle(style);
      if (target != null) {
         plan(Minecraft.getInstance());
      }
   }

   /** On foot was asked for, but only a swimming route reaches the goal. */
   public static boolean landFallback() {
      return landFallback;
   }

   /** Пути по изученной местности не нашлось, маршрут — прямая линия. */
   public static boolean groundMissing() {
      return groundMissing;
   }

   public static void tick(Minecraft minecraft) {
      if (target == null) {
         return;
      }
      LocalPlayer player = minecraft.player;
      if (minecraft.level == null || player == null) {
         stopQuietly();
         return;
      }
      if (!target.worldId().equals(MinimapRenderer.currentWorldId(minecraft))) {
         stopQuietly();
         player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.other_dimension"));
         return;
      }
      Result result = pending;
      if (result != null && result.generation() == GENERATION.get()) {
         pending = null;
         apply(minecraft, result);
      }
      if (Math.hypot(target.x() - player.getX(), target.z() - player.getZ()) <= ARRIVE_BLOCKS) {
         String name = target.name();
         stopQuietly();
         player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.arrived", name));
         return;
      }
      if (route == null) {
         return;
      }
      progress = RouteProgress.locate(route, player.getX(), player.getZ(), segmentHint);
      segmentHint = progress.segment();
      ahead = trim(route, progress);
      aheadOf = route;
      boolean planning = status == Status.PLANNING || refreshing;
      double limit = route.flight() ? OFF_FLIGHT_BLOCKS : OFF_ROUTE_BLOCKS;
      offRouteTicks = !route.direct() && progress.offRoute() > limit ? offRouteTicks + 1 : 0;
      boolean cooled = System.nanoTime() - lastPlanNanos > REPLAN_COOLDOWN_NANOS;
      if (!planning && cooled && offRouteTicks > OFF_ROUTE_TICKS) {
         offRouteTicks = 0;
         plan(minecraft);
      } else if (!planning
         && !route.direct()
         && progress.offRoute() > REFRESH_OFF_BLOCKS
         && System.nanoTime() - lastPlanNanos > REFRESH_COOLDOWN_NANOS
         && Math.hypot(player.getX() - planX, player.getZ() - planZ) >= REFRESH_MOVE_BLOCKS) {
         // moved a good way along: plan again from here in the background, keeping the old line until the new one is ready
         plan(minecraft, true);
      } else if (++capabilityTicks >= CAPABILITY_CHECK_TICKS) {
         capabilityTicks = 0;
         Capabilities now = capabilities(player);
         if (!planning && cooled && (now.boat() != planCaps.boat() || now.canFly() != planCaps.canFly())) {
            plan(minecraft);
         }
      }
   }

   private static void apply(Minecraft minecraft, Result result) {
      status = Status.ACTIVE;
      refreshing = false;
      planCaps = result.caps();
      if (result.error() != null) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Route planning failed, showing the direct line", result.error());
      }
      groundMissing = !result.groundFound();
      landFallback = result.landFallback();
      if (ElytraPlanner.prefer(result.flight(), result.ground(), result.caps())) {
         route = result.flight();
         alternative = result.ground() != null && !result.ground().direct() ? result.ground() : null;
      } else {
         route = result.ground();
         alternative = null;
      }
      segmentHint = 0;
      offRouteTicks = 0;
      if (!announced && route != null && minecraft.player != null) {
         announced = true;
         minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.started",
            target.name(), RouteText.distance(route.length()), RouteText.duration(route.seconds()),
            RouteText.mode(route.points().getFirst().mode())));
         if (groundMissing && !route.flight()) {
            minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.direct"));
         }
      }
   }

   /** Запускает расчёт в рабочем потоке; всё, что читает мир, берём здесь, в главном потоке. */
   private static void plan(Minecraft minecraft) {
      plan(minecraft, false);
   }

   private static void plan(Minecraft minecraft, boolean quiet) {
      LocalPlayer player = minecraft.player;
      Level level = minecraft.level;
      if (player == null || level == null || target == null) {
         return;
      }
      long generation = GENERATION.incrementAndGet();
      pending = null;
      if (quiet && route != null) {
         refreshing = true;
      } else {
         status = Status.PLANNING;
         refreshing = false;
      }
      lastPlanNanos = System.nanoTime();
      long mainStart = lastPlanNanos;
      planX = player.getX();
      planZ = player.getZ();
      Capabilities caps = capabilities(player);
      double startX = player.getX();
      double startY = player.getY();
      double startZ = player.getZ();
      Target goal = target;
      boolean avoidWater = style() == Style.WALK;
      // quiet refresh near the line: plan only back to the route a little ahead and keep the rest of it
      Route base = quiet && route != null && !route.flight() && !route.direct() && progress != null ? route : null;
      int rejoin = base == null ? -1 : rejoinIndex(base, progress, startX, startZ);
      if (rejoin < 0) {
         base = null;
      }
      double aimX = base == null ? goal.x() : base.points().get(rejoin).x();
      double aimY = base == null ? goal.y() : base.points().get(rejoin).y();
      double aimZ = base == null ? goal.z() : base.points().get(rejoin).z();
      Route spliceBase = base;
      int spliceAt = rejoin;
      NavArea area = NavArea.around(startX, startZ, aimX, aimZ);
      NavTerrain terrain = NavTerrain.prepare(level, area, (int)Math.floor(startY));
      int maxY = level.getMinY() + level.getHeight();
      boolean ceiling = level.dimensionType().hasCeiling();
      BooleanSupplier cancelled = () -> GENERATION.get() != generation;
      dev.aell.voxymapaddon.client.debug.FrameProbe.log("route plan setup (" + (area == null ? "no area" : area.width() + "x" + area.depth() + " cells, level " + area.level()) + ")", mainStart);
      WORKER.execute(() -> {
         if (cancelled.getAsBoolean()) {
            return;
         }
         Route ground = null;
         Route flight = null;
         Throwable error = null;
         boolean fellBack = false;
         try {
            long scanStart = System.nanoTime();
            NavGrid grid = terrain != null ? terrain.scan(cancelled) : null;
            dev.aell.voxymapaddon.client.debug.FrameProbe.log("route terrain scan", scanStart);
            long searchStart = System.nanoTime();
            if (cancelled.getAsBoolean()) {
               return;
            }
            if (grid != null && NavTerrain.anyKnown(grid)) {
               ground = RoutePlanner.plan(grid, caps, avoidWater, startX, startY, startZ, aimX, aimY, aimZ, cancelled);
               if (ground == null && avoidWater && !cancelled.getAsBoolean()) {
                  // no way round the water on foot: swim after all
                  ground = RoutePlanner.plan(grid, caps, false, startX, startY, startZ, aimX, aimY, aimZ, cancelled);
                  fellBack = ground != null;
               }
            }
            dev.aell.voxymapaddon.client.debug.FrameProbe.log("route search", searchStart);
            if (cancelled.getAsBoolean()) {
               return;
            }
            if (spliceBase != null) {
               // the old route already reaches the goal from the rejoin point; a failed detour keeps the old route
               Route spliced = ground == null ? spliceBase : splice(ground, spliceBase, spliceAt);
               pending = new Result(generation, spliced, null, caps, true, null, fellBack || landFallback);
               return;
            }
            if (caps.elytra() && !ceiling) {
               // без сетки высоты берём только позицию игрока и цели
               NavGrid heights = grid != null ? grid : NavGrid.empty(0, 0, 1, 1, 1);
               flight = ElytraPlanner.plan(heights, startX, startY, startZ, goal.x(), goal.y(), goal.z(), maxY);
            }
         } catch (Throwable e) {
            error = e;
         }
         boolean found = ground != null;
         if (ground == null) {
            double goalY = Double.isNaN(goal.y()) ? startY : goal.y();
            ground = Route.direct(startX, startY, startZ, goal.x(), goalY, goal.z());
         }
         pending = new Result(generation, ground, flight, caps, found, error, fellBack);
      });
   }

   /** First route point at least {@link #REJOIN_AHEAD_BLOCKS} ahead of the player along the line; -1 if the goal is nearer. */
   private static int rejoinIndex(Route line, RouteProgress.State state, double x, double z) {
      java.util.List<Route.Point> points = line.points();
      double along = 0.0;
      double px = x;
      double pz = z;
      for (int i = state.segment() + 1; i < points.size() - 1; i++) {
         Route.Point p = points.get(i);
         along += Math.hypot(p.x() - px, p.z() - pz);
         px = p.x();
         pz = p.z();
         if (along >= REJOIN_AHEAD_BLOCKS) {
            return i;
         }
      }
      return -1;
   }

   /** The new way back to the line, then the old route from the rejoin point to the goal. */
   private static Route splice(Route detour, Route old, int at) {
      java.util.List<Route.Point> points = new java.util.ArrayList<>(detour.points());
      points.set(points.size() - 1, old.points().get(at));
      java.util.List<Route.Point> rest = old.points().subList(at, old.points().size());
      points.addAll(rest.subList(1, rest.size()));
      double scale = RouteProgress.calibration(old);
      double seconds = detour.seconds();
      double length = detour.length();
      for (int i = at; i < old.points().size() - 1; i++) {
         double part = RouteProgress.length(old.points().get(i), old.points().get(i + 1));
         length += part;
         seconds += part * old.points().get(i).mode().secondsPerBlock() * scale;
      }
      return new Route(points, seconds, length, false, 0, 0);
   }

   /** Лодка, элитры и ракеты из инвентаря игрока (и лодка, в которой он сидит). */
   public static Capabilities capabilities(LocalPlayer player) {
      boolean boat = player.getVehicle() instanceof AbstractBoat;
      boolean elytraWorn = player.getItemBySlot(EquipmentSlot.CHEST).has(DataComponents.GLIDER);
      boolean elytra = elytraWorn;
      int rockets = 0;
      Inventory inventory = player.getInventory();
      for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
         ItemStack stack = inventory.getItem(slot);
         if (stack.isEmpty()) {
            continue;
         }
         if (stack.is(ItemTags.BOATS) || stack.is(ItemTags.CHEST_BOATS)) {
            boat = true;
         } else if (stack.has(DataComponents.GLIDER)) {
            elytra = true;
         } else if (stack.is(Items.FIREWORK_ROCKET)) {
            rockets += stack.getCount();
         }
      }
      ItemStack offhand = player.getItemBySlot(EquipmentSlot.OFFHAND);
      if (offhand.is(Items.FIREWORK_ROCKET) && inventory.getContainerSize() <= 36) {
         rockets += offhand.getCount(); // вторая рука не входит в контейнер на старых размерах
      }
      return new Capabilities(boat, elytra, elytraWorn, rockets);
   }

   private record Result(long generation, Route ground, Route flight, Capabilities caps, boolean groundFound, Throwable error, boolean landFallback) {
   }

   public enum Status {
      IDLE,
      PLANNING,
      ACTIVE
   }

   /** Куда идём: имя для HUD, координаты ({@code y} = NaN, если высота не важна) и мир, где задана цель. */
   public record Target(String name, double x, double y, double z, String worldId) {
   }
}
