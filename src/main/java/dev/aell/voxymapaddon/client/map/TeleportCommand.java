package dev.aell.voxymapaddon.client.map;

import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.server.permissions.Permissions;

/** Телепорт из карты: в одиночной игре «tp @s», на сервере — команда из настройки с подстановкой {x} {y} {z}. */
public final class TeleportCommand {
   public static final String DEFAULT_SERVER_TEMPLATE = "tppos {x} {y} {z}";
   public static final int MAX_LENGTH = 128;
   private static final Pattern CONTROL_CHARACTERS = Pattern.compile("\\p{Cntrl}");

   private TeleportCommand() {
   }

   /** Убирает управляющие символы и ведущие «/», режет до MAX_LENGTH. */
   public static String normalize(String template) {
      if (template == null) {
         return "";
      }

      String value = CONTROL_CHARACTERS.matcher(template).replaceAll(" ").strip();
      while (value.startsWith("/")) {
         value = value.substring(1).stripLeading();
      }

      return value.length() > MAX_LENGTH ? value.substring(0, MAX_LENGTH).strip() : value;
   }

   /** Подставляет координаты в шаблон; null, если шаблон пустой. */
   public static String format(String template, int x, int y, int z) {
      String value = normalize(template);
      return value.isEmpty()
         ? null
         : value.replace("{x}", Integer.toString(x))
            .replace("<x>", Integer.toString(x))
            .replace("{y}", Integer.toString(y))
            .replace("<y>", Integer.toString(y))
            .replace("{z}", Integer.toString(z))
            .replace("<z>", Integer.toString(z));
   }

   /** Можно ли показывать кнопку телепорта: свой мир — нужны права оператора, сервер — непустая команда. */
   public static boolean available(Minecraft minecraft) {
      if (minecraft == null || minecraft.player == null || minecraft.getConnection() == null) {
         return false;
      }

      return minecraft.hasSingleplayerServer()
         ? minecraft.player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
         : !normalize(VoxyMapSettings.serverTeleportCommand()).isEmpty();
   }

   /** Строка команды без отправки; null, если телепорт недоступен. */
   public static String command(Minecraft minecraft, int x, int y, int z, String dimensionOrNull) {
      if (!available(minecraft)) {
         return null;
      }

      String command = minecraft.hasSingleplayerServer() ? "tp @s " + x + " " + y + " " + z : format(VoxyMapSettings.serverTeleportCommand(), x, y, z);
      if (command == null) {
         return null;
      }

      // чужое измерение своего мира: оборачиваем обычный «tp» в execute in
      if (dimensionOrNull != null && !dimensionOrNull.isEmpty() && command.startsWith("tp ")) {
         command = "execute in " + dimensionOrNull + " run " + command;
      }

      return command;
   }

   /** Отправляет телепорт; dimensionOrNull — измерение, если смотрим на другое, чем своё. */
   public static boolean send(Minecraft minecraft, int x, int y, int z, String dimensionOrNull) {
      String command = command(minecraft, x, y, z, dimensionOrNull);
      if (command == null) {
         return false;
      }

      minecraft.getConnection().sendCommand(command);
      return true;
   }

   public static boolean send(Minecraft minecraft, int x, int y, int z) {
      return send(minecraft, x, y, z, null);
   }
}
