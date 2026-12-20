package dev.aell.voxymapaddon.client.nav;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.VoxyPresence;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * /voxymap route &lt;x&gt; &lt;z&gt;, /voxymap route waypoint &lt;имя&gt;, /voxymap route stop.
 * Литерал voxymap общий с другими командами мода: Brigadier склеивает одноимённые ветки при регистрации.
 */
public final class RouteCommands {
   private RouteCommands() {
   }

   /** Без Voxy команд нет: маршруты недоступны. */
   public static void register() {
      if (!VoxyPresence.voxy()) {
         return;
      }
      ClientCommandRegistrationCallback.EVENT.register((ClientCommandRegistrationCallback)(dispatcher, registryAccess) -> dispatcher.register(command()));
   }

   private static LiteralArgumentBuilder<FabricClientCommandSource> command() {
      return ClientCommands.literal("voxymap").then(
         ClientCommands.literal("route")
            .then(ClientCommands.literal("stop").executes(RouteCommands::stop))
            .then(ClientCommands.literal("add").then(
               ClientCommands.argument("x", IntegerArgumentType.integer()).then(
                  ClientCommands.argument("z", IntegerArgumentType.integer()).executes(RouteCommands::addCoordinates))))
            .then(ClientCommands.literal("waypoint").then(
               ClientCommands.argument("name", StringArgumentType.greedyString())
                  .suggests(RouteCommands::suggestNames)
                  .executes(RouteCommands::toWaypoint)))
            .then(ClientCommands.argument("x", IntegerArgumentType.integer()).then(
               ClientCommands.argument("z", IntegerArgumentType.integer()).executes(RouteCommands::toCoordinates))));
   }

   private static int stop(CommandContext<FabricClientCommandSource> context) {
      Navigator.stop(Minecraft.getInstance());
      return 1;
   }

   private static int toCoordinates(CommandContext<FabricClientCommandSource> context) {
      Minecraft minecraft = Minecraft.getInstance();
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      if (worldId == null) {
         context.getSource().sendError(Component.translatable("message.voxymapaddon.route.no_world"));
         return 0;
      }
      int x = IntegerArgumentType.getInteger(context, "x");
      int z = IntegerArgumentType.getInteger(context, "z");
      return Navigator.start(minecraft, new Navigator.Target(x + " / " + z, x + 0.5, Double.NaN, z + 0.5, worldId)) ? 1 : 0;
   }

   /** /voxymap route add x z: one more stop at the end of the trip. */
   private static int addCoordinates(CommandContext<FabricClientCommandSource> context) {
      Minecraft minecraft = Minecraft.getInstance();
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      if (worldId == null) {
         context.getSource().sendError(Component.translatable("message.voxymapaddon.route.no_world"));
         return 0;
      }
      int x = IntegerArgumentType.getInteger(context, "x");
      int z = IntegerArgumentType.getInteger(context, "z");
      return Navigator.addStop(minecraft, new Navigator.Target(x + " / " + z, x + 0.5, Double.NaN, z + 0.5, worldId)) ? 1 : 0;
   }

   private static int toWaypoint(CommandContext<FabricClientCommandSource> context) {
      Minecraft minecraft = Minecraft.getInstance();
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      String name = StringArgumentType.getString(context, "name").trim();
      if (worldId == null) {
         context.getSource().sendError(Component.translatable("message.voxymapaddon.route.no_world"));
         return 0;
      }
      for (WaypointManager.Waypoint waypoint : WaypointManager.forWorld(worldId)) {
         if (waypoint.name().equalsIgnoreCase(name)) {
            return Navigator.start(minecraft, toWaypoint(waypoint, worldId)) ? 1 : 0;
         }
      }
      context.getSource().sendError(Component.translatable("message.voxymapaddon.route.no_waypoint", name));
      return 0;
   }

   /** Подсказки имён меток текущего мира; имя с пробелом подставляется целиком. */
   private static CompletableFuture<Suggestions> suggestNames(CommandContext<FabricClientCommandSource> context, SuggestionsBuilder builder) {
      String worldId = MinimapRenderer.currentWorldId(Minecraft.getInstance());
      if (worldId != null) {
         String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
         for (WaypointManager.Waypoint waypoint : WaypointManager.forWorld(worldId)) {
            if (waypoint.name().toLowerCase(Locale.ROOT).startsWith(typed)) {
               builder.suggest(waypoint.name());
            }
         }
      }
      return builder.buildFuture();
   }

   /** Цель маршрута из метки (для кнопки «Маршрут» у метки). */
   public static Navigator.Target toWaypoint(WaypointManager.Waypoint waypoint, String worldId) {
      return new Navigator.Target(waypoint.name(), waypoint.x(), waypoint.y(), waypoint.z(), worldId);
   }
}
