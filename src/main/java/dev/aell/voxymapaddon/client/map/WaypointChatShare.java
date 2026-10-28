package dev.aell.voxymapaddon.client.map;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.Chat;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.Game;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.ClickEvent.RunCommand;
import net.minecraft.network.chat.HoverEvent.ShowText;

public final class WaypointChatShare {
   /** Так в команде записана неизвестная высота (старые версии писали «~», читаем оба). */
   static final String UNKNOWN_HEIGHT = "unknown";
   private static final long ECHO_WINDOW_MILLIS = 15000L;
   private static final int MAX_PENDING = 9;
   private static final Queue<WaypointText.SharedWaypoint> PENDING = new ConcurrentLinkedQueue<>();
   private static volatile String lastSent;
   private static volatile long lastSentAt;

   private WaypointChatShare() {
   }

   public static void register() {
      ClientReceiveMessageEvents.CHAT.register((Chat)(message, signed, sender, params, timestamp) -> onMessage(message));
      ClientReceiveMessageEvents.GAME.register((Game)(message, overlay) -> {
         ServerRules.onSystemMessage(message);
         if (!overlay) {
            onMessage(message);
         }
      });
      ClientCommandRegistrationCallback.EVENT.register((ClientCommandRegistrationCallback)(dispatcher, registryAccess) -> dispatcher.register(command()));
   }

   public static boolean send(Minecraft minecraft, WaypointManager.Waypoint waypoint) {
      return send(minecraft, waypoint, currentDimension(minecraft));
   }

   public static boolean send(Minecraft minecraft, WaypointManager.Waypoint waypoint, WaypointText.Dimension dimension) {
      ClientPacketListener connection = minecraft.getConnection();
      if (connection != null && waypoint != null) {
         String text = WaypointText.toXaero(
            waypoint.name(), waypoint.x(), waypoint.y(), waypoint.z(), waypoint.color(), dimension == null ? WaypointText.Dimension.OVERWORLD : dimension
         );
         lastSent = text;
         lastSentAt = System.currentTimeMillis();
         connection.sendChat(text);
         return true;
      } else {
         return false;
      }
   }

   public static void tick(Minecraft minecraft) {
      if (!PENDING.isEmpty()) {
         WaypointText.SharedWaypoint shared;
         while ((shared = PENDING.poll()) != null) {
            if (minecraft.player != null) {
               minecraft.gui.hud.getChat().addClientSystemMessage(prompt(minecraft, shared));
            }
         }
      }
   }

   public static WaypointText.Dimension currentDimension(Minecraft minecraft) {
      return minecraft.level == null ? null : WaypointText.Dimension.fromLevelKey(minecraft.level.dimension().identifier().toString());
   }

   private static void onMessage(Component message) {
      String text = message.getString();
      List<WaypointText.SharedWaypoint> found = WaypointText.parseXaero(text);
      if (!found.isEmpty()) {
         String sent = lastSent;
         if (sent != null && text.contains(sent) && System.currentTimeMillis() - lastSentAt < 15000L) {
            lastSent = null;
         } else {
            for (WaypointText.SharedWaypoint shared : found) {
               if (PENDING.size() < 9) {
                  PENDING.add(shared);
               }
            }
         }
      }
   }

   private static Component prompt(Minecraft minecraft, WaypointText.SharedWaypoint shared) {
      WaypointText.Dimension here = currentDimension(minecraft);
      MutableComponent line = Component.literal("[VoxyMap] ")
         .withStyle(ChatFormatting.AQUA)
         .append(
            Component.literal(shared.name()).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(WaypointText.chatColorArgb(shared.colorIndex()) & 16777215)))
         )
         .append(Component.literal(" " + shared.x() + ", " + (shared.y() == null ? UNKNOWN_HEIGHT : shared.y()) + ", " + shared.z()).withStyle(ChatFormatting.GRAY));
      WaypointText.Converted converted = WaypointText.convert(shared.x(), shared.z(), shared.dimension(), here);
      if (converted == null) {
         return line.append(Component.literal(" "))
            .append(Component.translatable("message.voxymapaddon.waypoint.other_dimension").withStyle(ChatFormatting.DARK_GRAY));
      } else {
         if (here != shared.dimension()) {
            line.append(Component.literal(" "))
               .append(
                  Component.translatable("message.voxymapaddon.waypoint.converted", new Object[]{converted.x(), converted.z()}).withStyle(ChatFormatting.YELLOW)
               );
         }

         String command = "/voxymap waypoint add "
            + shared.dimension().id()
            + " "
            + shared.x()
            + " "
            + (shared.y() == null ? UNKNOWN_HEIGHT : shared.y())
            + " "
            + shared.z()
            + " "
            + shared.colorIndex()
            + " "
            + shared.name();
         Component button = Component.translatable("message.voxymapaddon.waypoint.add_button")
            .withStyle(
               Style.EMPTY
                  .withColor(ChatFormatting.GREEN)
                  .withUnderlined(true)
                  .withClickEvent(new RunCommand(command))
                  .withHoverEvent(new ShowText(Component.translatable("message.voxymapaddon.waypoint.add_hover")))
            );
         return line.append(Component.literal(" ")).append(button);
      }
   }

   private static LiteralArgumentBuilder<FabricClientCommandSource> command() {
      return (LiteralArgumentBuilder<FabricClientCommandSource>)ClientCommands.literal("voxymap")
         .then(
            ClientCommands.literal("waypoint")
               .then(
                  ClientCommands.literal("add")
                     .then(
                        ClientCommands.argument("dimension", StringArgumentType.word())
                           .then(
                              ClientCommands.argument("x", IntegerArgumentType.integer())
                                 .then(
                                    ClientCommands.argument("y", StringArgumentType.word())
                                       .then(
                                          ClientCommands.argument("z", IntegerArgumentType.integer())
                                             .then(
                                                ClientCommands.argument("color", IntegerArgumentType.integer(0, 15))
                                                   .then(
                                                      ClientCommands.argument("name", StringArgumentType.greedyString())
                                                         .executes(WaypointChatShare::addFromCommand)
                                                   )
                                             )
                                       )
                                 )
                           )
                     )
               )
         );
   }

   private static int addFromCommand(CommandContext<FabricClientCommandSource> context) {
      Minecraft minecraft = Minecraft.getInstance();
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      WaypointText.Dimension from = WaypointText.Dimension.fromId(StringArgumentType.getString(context, "dimension"));
      WaypointText.Dimension here = currentDimension(minecraft);
      WaypointText.Converted converted = from == null
         ? null
         : WaypointText.convert(IntegerArgumentType.getInteger(context, "x"), IntegerArgumentType.getInteger(context, "z"), from, here);
      if (worldId != null && minecraft.player != null && converted != null) {
         String rawY = StringArgumentType.getString(context, "y");

         double y;
         try {
            y = "~".equals(rawY) || UNKNOWN_HEIGHT.equals(rawY) ? minecraft.player.getY() : Integer.parseInt(rawY);
         } catch (NumberFormatException var12) {
            y = minecraft.player.getY();
         }

         String name = WaypointText.cleanName(StringArgumentType.getString(context, "name"));
         int color = WaypointText.chatColorArgb(IntegerArgumentType.getInteger(context, "color"));
         WaypointManager.Waypoint added = WaypointManager.add(worldId, name, converted.x() + 0.5, y, converted.z() + 0.5, color, false);
         if (added == null) {
            ((FabricClientCommandSource)context.getSource()).sendError(Component.translatable("message.voxymapaddon.waypoint.add_failed"));
            return 0;
         } else {
            ((FabricClientCommandSource)context.getSource()).sendFeedback(Component.translatable("message.voxymapaddon.waypoint.added", new Object[]{added.name()}));
            return 1;
         }
      } else {
         ((FabricClientCommandSource)context.getSource()).sendError(Component.translatable("message.voxymapaddon.waypoint.add_failed"));
         return 0;
      }
   }
}
