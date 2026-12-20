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
   /** Further than this (5 chunks) from the line: a way back to it is planned and put in front of the route. */
   static final double DETOUR_BLOCKS = 80.0;
   static final double OFF_FLIGHT_BLOCKS = 96.0;
   static final int OFF_ROUTE_TICKS = 40;
   static final long DETOUR_COOLDOWN_NANOS = 8_000_000_000L;
   /** The way back aims at the line this far ahead of the nearest point on it (so it does not double back). */
   static final double REJOIN_AHEAD_BLOCKS = 160.0;
   private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, "VoxyMap route");
      thread.setDaemon(true);
      thread.setPriority(Thread.MIN_PRIORITY);
      return thread;
   });
   /** Bumped by stop() and a change of route mode: every running plan is dropped. */
   private static final AtomicLong GENERATION = new AtomicLong();
   private static final java.util.concurrent.ConcurrentLinkedQueue<Result> RESULTS = new java.util.concurrent.ConcurrentLinkedQueue<>();

   /**
    * The trip: one leg per stop, in visiting order. A leg is planned once, when it is added (or when its start
    * changes after a reorder); walked points drop off the front of the first leg, a way back after straying is put in
    * front of it, and new stops add legs at the back.
    */
   private static final java.util.ArrayList<Leg> LEGS = new java.util.ArrayList<>();
   private static Route route;
   private static Route alternative;
   private static Capabilities planCaps = Capabilities.ON_FOOT;
   private static RouteProgress.State progress;
   private static int segmentHint;
   private static int offRouteTicks;
   private static long lastDetourNanos;
   private static boolean announced;
   /** A way back to the line is being planned (for the first leg as it is now). */
   private static Leg detouring;
   /** The line from the player's place on the route to the last stop (the part already walked is dropped). */
   private static List<Route.Point> ahead;
   private static Route aheadOf;

   /** One stop of the trip and the way to it from the stop before (from the player, for the first). */
   private static final class Leg {
      final Target to;
      /** Where the leg starts: the stop before it, or null when it starts at the player. */
      final Target from;
      /** Null while it is being planned. */
      List<Route.Point> points;
      double seconds;
      double length;
      boolean direct;
      boolean flight;
      int rocketsNeeded;
      int cruiseY;
      boolean groundMissing;
      boolean landFallback;

      Leg(Target from, Target to) {
         this.from = from;
         this.to = to;
      }

      boolean planned() {
         return this.points != null;
      }

      void take(Route r) {
         this.points = new java.util.ArrayList<>(r.points());
         this.seconds = r.seconds();
         this.length = r.length();
         this.direct = r.direct();
         this.flight = r.flight();
         this.rocketsNeeded = r.rocketsNeeded();
         this.cruiseY = r.cruiseY();
      }

      Route asRoute() {
         return new Route(this.points, this.seconds, this.length, this.direct, this.rocketsNeeded, this.cruiseY);
      }
   }

   private Navigator() {
   }

   public static boolean available() {
      return VoxyPresence.voxy();
   }

   public static boolean start(Target destination) {
      return start(Minecraft.getInstance(), destination);
   }

   /** A new trip to one stop (an old trip is dropped). */
   public static boolean start(Minecraft minecraft, Target destination) {
      if (!ready(minecraft, destination)) {
         return false;
      }
      stopQuietly();
      announced = false;
      Leg leg = new Leg(null, destination);
      LEGS.add(leg);
      planLeg(minecraft, leg);
      rebuild();
      return true;
   }

   /** Adds a stop at the end of the trip, planned from the last stop; starts a trip when there is none. */
   public static boolean addStop(Minecraft minecraft, Target destination) {
      if (LEGS.isEmpty()) {
         return start(minecraft, destination);
      }
      if (!ready(minecraft, destination)) {
         return false;
      }
      Leg leg = new Leg(LEGS.getLast().to, destination);
      LEGS.add(leg);
      planLeg(minecraft, leg);
      rebuild();
      return true;
   }

   private static boolean ready(Minecraft minecraft, Target destination) {
      if (!available()) {
         if (minecraft.player != null) {
            minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.no_voxy"));
         }
         return false;
      }
      return minecraft.level != null && minecraft.player != null && destination != null;
   }

   /** The stops still ahead, in visiting order. */
   public static List<Target> stops() {
      java.util.ArrayList<Target> out = new java.util.ArrayList<>(LEGS.size());
      for (Leg leg : LEGS) {
         out.add(leg.to);
      }
      return out;
   }

   /** Whether the way to stop {@code index} is still being worked out. */
   public static boolean stopPlanning(int index) {
      return index < 0 || index >= LEGS.size() || !LEGS.get(index).planned();
   }

   /** Seconds from the player to stop {@code index}, NaN while some leg up to it is being planned. */
   public static double secondsTo(int index) {
      if (index < 0 || index >= LEGS.size()) {
         return Double.NaN;
      }
      double total = 0.0;
      for (int i = 0; i <= index; i++) {
         Leg leg = LEGS.get(i);
         if (!leg.planned()) {
            return Double.NaN;
         }
         if (i == 0 && progress != null && route != null && legOf(progress.segment()) == 0) {
            total += secondsLeftOnFirst();
         } else {
            total += leg.seconds;
         }
      }
      return total;
   }

   /** Seconds left on the first leg from where the player is on it. */
   private static double secondsLeftOnFirst() {
      Leg first = LEGS.getFirst();
      double scale = RouteProgress.calibration(first.asRoute());
      double left = 0.0;
      int segment = Math.min(progress.segment(), first.points.size() - 2);
      for (int i = Math.max(0, segment); i < first.points.size() - 1; i++) {
         double part = RouteProgress.length(first.points.get(i), first.points.get(i + 1));
         if (i == segment) {
            part = Math.max(0.0, part - progress.along());
         }
         left += part * first.points.get(i).mode().secondsPerBlock();
      }
      return left * scale;
   }

   /** Which leg segment {@code segment} of the joined route belongs to. */
   private static int legOf(int segment) {
      int start = 0;
      for (int i = 0; i < LEGS.size(); i++) {
         Leg leg = LEGS.get(i);
         if (!leg.planned()) {
            return i;
         }
         int segments = leg.points.size() - 1 + (i == 0 ? 0 : 1);
         if (segment < start + segments) {
            return i;
         }
         start += segments;
      }
      return LEGS.size() - 1;
   }

   /** Moves a stop to another place in the order; legs whose ends changed are planned again. */
   public static void moveStop(Minecraft minecraft, int from, int to) {
      if (from < 0 || from >= LEGS.size() || to < 0 || to >= LEGS.size() || from == to) {
         return;
      }
      List<Target> order = stops();
      order.add(to, order.remove(from));
      relink(minecraft, order);
   }

   /** Drops a stop; the trip ends when it was the only one. */
   public static void removeStop(Minecraft minecraft, int index) {
      if (index < 0 || index >= LEGS.size()) {
         return;
      }
      if (LEGS.size() == 1) {
         stop(minecraft);
         return;
      }
      List<Target> order = stops();
      order.remove(index);
      relink(minecraft, order);
   }

   /** Legs for this order of stops: a leg with the same two ends is kept, the others are planned. */
   private static void relink(Minecraft minecraft, List<Target> order) {
      java.util.ArrayList<Leg> old = new java.util.ArrayList<>(LEGS);
      LEGS.clear();
      for (int i = 0; i < order.size(); i++) {
         Target from = i == 0 ? null : order.get(i - 1);
         Target to = order.get(i);
         Leg kept = null;
         for (Leg leg : old) {
            if (leg.to == to && leg.from == from) {
               kept = leg;
               break;
            }
         }
         if (kept == null) {
            kept = new Leg(from, to);
            planLeg(minecraft, kept);
         }
         LEGS.add(kept);
      }
      if (detouring != null && (LEGS.isEmpty() || LEGS.getFirst() != detouring)) {
         detouring = null;
      }
      segmentHint = 0;
      rebuild();
   }

   public static void stop() {
      stop(Minecraft.getInstance());
   }

   public static void stop(Minecraft minecraft) {
      boolean wasActive = !LEGS.isEmpty();
      stopQuietly();
      if (wasActive && minecraft.player != null) {
         minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.stopped"));
      }
   }

   private static void stopQuietly() {
      GENERATION.incrementAndGet();
      RESULTS.clear();
      LEGS.clear();
      route = null;
      alternative = null;
      progress = null;
      segmentHint = 0;
      offRouteTicks = 0;
      detouring = null;
      ahead = null;
      aheadOf = null;
   }

   public static boolean active() {
      return !LEGS.isEmpty();
   }

   /** The next stop. */
   public static Target target() {
      return LEGS.isEmpty() ? null : LEGS.getFirst().to;
   }

   /** The last stop of the trip. */
   public static Target destination() {
      return LEGS.isEmpty() ? null : LEGS.getLast().to;
   }

   /** The joined route through every planned stop, or null while the first leg is being planned. */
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

   /** PLANNING while any leg of the trip is still being worked out. */
   public static Status status() {
      if (LEGS.isEmpty()) {
         return Status.IDLE;
      }
      for (Leg leg : LEGS) {
         if (!leg.planned()) {
            return Status.PLANNING;
         }
      }
      return Status.ACTIVE;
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

   /** Pick a route mode; the whole trip is planned again with it. */
   public static void setStyle(Style style) {
      if (style == style()) {
         return;
      }
      dev.aell.voxymapaddon.client.map.VoxyMapSettings.setRouteStyle(style);
      if (!LEGS.isEmpty()) {
         Minecraft minecraft = Minecraft.getInstance();
         List<Target> order = stops();
         GENERATION.incrementAndGet();
         RESULTS.clear();
         LEGS.clear();
         detouring = null;
         for (int i = 0; i < order.size(); i++) {
            Leg leg = new Leg(i == 0 ? null : order.get(i - 1), order.get(i));
            LEGS.add(leg);
            planLeg(minecraft, leg);
         }
         rebuild();
      }
   }

   /** On foot was asked for, but only a swimming route reaches some stop. */
   public static boolean landFallback() {
      for (Leg leg : LEGS) {
         if (leg.landFallback) {
            return true;
         }
      }
      return false;
   }

   /** Пути по изученной местности не нашлось, маршрут — прямая линия. */
   public static boolean groundMissing() {
      for (Leg leg : LEGS) {
         if (leg.groundMissing) {
            return true;
         }
      }
      return false;
   }

   public static void tick(Minecraft minecraft) {
      if (LEGS.isEmpty()) {
         return;
      }
      LocalPlayer player = minecraft.player;
      if (minecraft.level == null || player == null) {
         stopQuietly();
         return;
      }
      if (!LEGS.getFirst().to.worldId().equals(MinimapRenderer.currentWorldId(minecraft))) {
         stopQuietly();
         player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.other_dimension"));
         return;
      }
      boolean changed = false;
      Result result;
      while ((result = RESULTS.poll()) != null) {
         changed |= apply(minecraft, result);
      }
      Leg first = LEGS.getFirst();
      if (Math.hypot(first.to.x() - player.getX(), first.to.z() - player.getZ()) <= ARRIVE_BLOCKS) {
         String name = first.to.name();
         if (LEGS.size() == 1) {
            stopQuietly();
            player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.arrived", name));
            return;
         }
         // a stop on the way: on to the next one, whose leg starts here
         LEGS.removeFirst();
         if (detouring == first) {
            detouring = null;
         }
         player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.reached_stop", name, LEGS.getFirst().to.name()));
         segmentHint = 0;
         changed = true;
      }
      if (changed) {
         rebuild();
      }
      if (route == null) {
         return;
      }
      progress = RouteProgress.locate(route, player.getX(), player.getZ(), segmentHint);
      segmentHint = progress.segment();
      if (dropWalked(progress)) {
         // the walked points are gone: the line and the player's place on it change with them
         rebuild();
         progress = RouteProgress.locate(route, player.getX(), player.getZ(), 0);
         segmentHint = progress.segment();
      }
      ahead = trim(route, progress);
      aheadOf = route;
      first = LEGS.getFirst();
      if (!first.planned() || first.direct || detouring != null) {
         offRouteTicks = 0;
         return;
      }
      double limit = first.flight ? Math.max(OFF_FLIGHT_BLOCKS, DETOUR_BLOCKS) : DETOUR_BLOCKS;
      offRouteTicks = progress.offRoute() > limit ? offRouteTicks + 1 : 0;
      if (offRouteTicks > OFF_ROUTE_TICKS && System.nanoTime() - lastDetourNanos > DETOUR_COOLDOWN_NANOS) {
         offRouteTicks = 0;
         planDetour(minecraft, first);
      }
   }

   /** Drops the first leg's points the player has gone past; true if any went. */
   private static boolean dropWalked(RouteProgress.State state) {
      Leg first = LEGS.getFirst();
      if (!first.planned() || legOf(state.segment()) != 0) {
         return false;
      }
      int segment = state.segment();
      if (segment < 1 || segment >= first.points.size() - 1) {
         return false;
      }
      double scale = RouteProgress.calibration(first.asRoute());
      first.points = new java.util.ArrayList<>(first.points.subList(segment, first.points.size()));
      measure(first, scale);
      return true;
   }

   /** Length and time of a leg from its points, at the pace the planner gave it ({@code scale}). */
   private static void measure(Leg leg, double scale) {
      double length = 0.0;
      double seconds = 0.0;
      for (int i = 0; i < leg.points.size() - 1; i++) {
         double part = RouteProgress.length(leg.points.get(i), leg.points.get(i + 1));
         length += part;
         seconds += part * leg.points.get(i).mode().secondsPerBlock();
      }
      leg.length = length;
      leg.seconds = seconds * scale;
   }

   /** Joins the planned legs (up to the first one still being planned) into the route the maps draw. */
   private static void rebuild() {
      ahead = null;
      aheadOf = null;
      if (LEGS.isEmpty() || !LEGS.getFirst().planned()) {
         route = null;
         progress = null;
         return;
      }
      java.util.ArrayList<Route.Point> points = new java.util.ArrayList<>();
      double seconds = 0.0;
      double length = 0.0;
      for (int i = 0; i < LEGS.size(); i++) {
         Leg leg = LEGS.get(i);
         if (!leg.planned()) {
            break;
         }
         points.addAll(i == 0 ? leg.points : leg.points.subList(Math.min(1, leg.points.size()), leg.points.size()));
         seconds += leg.seconds;
         length += leg.length;
      }
      Leg first = LEGS.getFirst();
      route = new Route(points, seconds, length, first.direct && LEGS.size() == 1, first.flight ? first.rocketsNeeded : 0, first.cruiseY);
   }

   /** A finished plan: a leg's route, or a way back to the line for the first leg. True if the trip changed. */
   private static boolean apply(Minecraft minecraft, Result result) {
      if (result.generation() != GENERATION.get() || !LEGS.contains(result.leg())) {
         return false;
      }
      Leg leg = result.leg();
      if (result.error() != null) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Route planning failed, showing the direct line", result.error());
      }
      planCaps = result.caps();
      if (result.rejoin() != null) {
         detouring = null;
         return spliceDetour(leg, result.ground(), result.rejoin());
      }
      Route chosen;
      if (ElytraPlanner.prefer(result.flight(), result.ground(), result.caps())) {
         chosen = result.flight();
         if (leg == LEGS.getFirst()) {
            alternative = result.ground() != null && !result.ground().direct() ? result.ground() : null;
         }
      } else {
         chosen = result.ground();
         if (leg == LEGS.getFirst()) {
            alternative = null;
         }
      }
      leg.take(chosen);
      leg.groundMissing = !result.groundFound();
      leg.landFallback = result.landFallback();
      if (leg == LEGS.getFirst() && !announced && minecraft.player != null) {
         announced = true;
         Route r = leg.asRoute();
         minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.started",
            leg.to.name(), RouteText.distance(r.length()), RouteText.duration(r.seconds()),
            RouteText.mode(r.points().getFirst().mode())));
         if (leg.groundMissing && !r.flight()) {
            minecraft.player.sendSystemMessage(Component.translatable("message.voxymapaddon.route.direct"));
         }
      }
      return true;
   }

   /** The way back to the line, then the first leg from the point it rejoins; nothing if that point is gone. */
   private static boolean spliceDetour(Leg leg, Route detour, Route.Point rejoin) {
      if (detour == null || !leg.planned()) {
         return false;
      }
      int at = -1;
      for (int i = 0; i < leg.points.size(); i++) {
         if (leg.points.get(i) == rejoin) {
            at = i;
            break;
         }
      }
      if (at < 0) {
         return false;
      }
      double scale = RouteProgress.calibration(leg.asRoute());
      java.util.ArrayList<Route.Point> points = new java.util.ArrayList<>(detour.points());
      points.set(points.size() - 1, rejoin);
      points.addAll(leg.points.subList(at + 1, leg.points.size()));
      double detourScale = RouteProgress.calibration(detour);
      leg.points = points;
      measure(leg, scale);
      // the detour's own part at its own pace
      double detourModeSeconds = detour.seconds() / Math.max(1.0E-9, detourScale);
      leg.seconds += detourModeSeconds * (detourScale - scale);
      segmentHint = 0;
      return true;
   }

   /** Plans a leg in the background from its start (the player for the first leg) to its stop. */
   private static void planLeg(Minecraft minecraft, Leg leg) {
      LocalPlayer player = minecraft.player;
      if (player == null) {
         return;
      }
      double sx = leg.from == null ? player.getX() : leg.from.x();
      double sy = leg.from == null ? player.getY() : (Double.isNaN(leg.from.y()) ? player.getY() : leg.from.y());
      double sz = leg.from == null ? player.getZ() : leg.from.z();
      submit(minecraft, leg, sx, sy, sz, leg.to.x(), leg.to.y(), leg.to.z(), null, leg.from == null);
   }

   /** Plans the way from the player back to the first leg, aiming a little ahead of the nearest point on it. */
   private static void planDetour(Minecraft minecraft, Leg leg) {
      LocalPlayer player = minecraft.player;
      if (player == null || progress == null) {
         return;
      }
      lastDetourNanos = System.nanoTime();
      int index = rejoinIndex(leg.points, Math.min(progress.segment(), leg.points.size() - 2), player.getX(), player.getZ());
      Route.Point rejoin = leg.points.get(index);
      detouring = leg;
      submit(minecraft, leg, player.getX(), player.getY(), player.getZ(), rejoin.x(), rejoin.y(), rejoin.z(), rejoin, false);
   }

   /** Point index to rejoin at: the first at least {@link #REJOIN_AHEAD_BLOCKS} on from the nearest segment, else the stop. */
   private static int rejoinIndex(List<Route.Point> points, int segment, double x, double z) {
      double along = 0.0;
      double px = x;
      double pz = z;
      for (int i = Math.max(0, segment) + 1; i < points.size() - 1; i++) {
         Route.Point p = points.get(i);
         along += Math.hypot(p.x() - px, p.z() - pz);
         px = p.x();
         pz = p.z();
         if (along >= REJOIN_AHEAD_BLOCKS) {
            return i;
         }
      }
      return points.size() - 1;
   }

   /** Runs one search in the worker; all world reads happen here, on the main thread. */
   private static void submit(Minecraft minecraft, Leg leg, double startX, double startY, double startZ,
                              double aimX, double aimY, double aimZ, Route.Point rejoin, boolean mayFly) {
      LocalPlayer player = minecraft.player;
      Level level = minecraft.level;
      if (player == null || level == null) {
         return;
      }
      long generation = GENERATION.get();
      long mainStart = System.nanoTime();
      Capabilities caps = capabilities(player);
      boolean avoidWater = style() == Style.WALK;
      NavArea area = NavArea.around(startX, startZ, aimX, aimZ);
      NavTerrain terrain = NavTerrain.prepare(level, area, (int)Math.floor(startY));
      // on foot: if the first search finds no dry way, look again wider and finer before settling for swimming
      NavTerrain wideTerrain = avoidWater ? NavTerrain.prepare(level, NavArea.wide(startX, startZ, aimX, aimZ), (int)Math.floor(startY)) : null;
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
               if (ground == null && wideTerrain != null && !cancelled.getAsBoolean()) {
                  long wideStart = System.nanoTime();
                  NavGrid wide = wideTerrain.scan(cancelled);
                  if (wide != null && !cancelled.getAsBoolean()) {
                     ground = RoutePlanner.plan(wide, caps, true, startX, startY, startZ, aimX, aimY, aimZ, cancelled);
                     if (ground == null) {
                        // the first grid's arrays were reused for the wide one: swim on this grid instead
                        grid = wide;
                     }
                  }
                  dev.aell.voxymapaddon.client.debug.FrameProbe.log("route wide dry search", wideStart);
               }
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
            if (rejoin != null) {
               // a failed way back keeps the route as it is
               RESULTS.add(new Result(generation, leg, ground, null, caps, ground != null, null, fellBack, rejoin));
               return;
            }
            if (mayFly && caps.elytra() && !ceiling) {
               // без сетки высоты берём только позицию игрока и цели
               NavGrid heights = grid != null ? grid : NavGrid.empty(0, 0, 1, 1, 1);
               flight = ElytraPlanner.plan(heights, startX, startY, startZ, aimX, aimY, aimZ, maxY);
            }
         } catch (Throwable e) {
            error = e;
         }
         boolean found = ground != null;
         if (ground == null && rejoin == null) {
            double goalY = Double.isNaN(aimY) ? startY : aimY;
            ground = Route.direct(startX, startY, startZ, aimX, goalY, aimZ);
         }
         RESULTS.add(new Result(generation, leg, ground, flight, caps, found, error, fellBack, rejoin));
      });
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

   /** A finished search: a leg's route, or ({@code rejoin} set) the way back to it, ending at that point of it. */
   private record Result(long generation, Leg leg, Route ground, Route flight, Capabilities caps, boolean groundFound, Throwable error,
                         boolean landFallback, Route.Point rejoin) {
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
