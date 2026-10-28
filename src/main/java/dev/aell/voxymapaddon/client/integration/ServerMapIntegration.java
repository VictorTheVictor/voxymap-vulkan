package dev.aell.voxymapaddon.client.integration;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Всё, что ядру нужно от сервер-специфичной интеграции (веб-карта сервера, флаги/территории, чужие игроки).
 * Реализация подключается только в личной сборке: класс берётся по имени из ресурса
 * {@code /assets/voxymap_personal/server_map_integration.txt}, а без него работает {@link #NONE}.
 */
public interface ServerMapIntegration {
   ServerMapIntegration NONE = new ServerMapIntegration() {
   };

   /** Территория на карте: контур, цвет ARGB и центроид (для подписи). */
   record Territory(String name, int color, List<double[]> outline, double centroidX, double centroidZ) {
   }

   /** Игрок, которого знает внешняя карта, но нет в мире клиента. */
   record RemotePlayer(String name, double x, double y, double z, UUID uuid) {
   }

   /** Реализация реально подключена (есть что показывать в настройках). */
   default boolean present() {
      return false;
   }

   /** Клиент сейчас на сервере, для которого есть интеграция. */
   default boolean connected() {
      return false;
   }

   /** Чужие игроки с внешней карты могут быть показаны (провайдер есть). */
   default boolean remotePlayersAvailable() {
      return false;
   }

   /** Чужие игроки включены в настройках и сервер подходит. */
   default boolean remotePlayersActive() {
      return false;
   }

   /** Территории включены в настройках и сервер подходит. */
   default boolean territoriesActive() {
      return false;
   }

   /** Есть экран «миры сервера» и его можно открыть. */
   default boolean worldsAvailable() {
      return false;
   }

   /** Каждый тик клиента (запоминание текущего мира и т.п.). */
   default void tick(Minecraft minecraft) {
   }

   /** Каждый тик экрана карты: опрос внешних источников. */
   default void tickMap(Minecraft minecraft, String dimensionId, String voxyWorldId) {
   }

   /** Игроки внешней карты в измерении, которых ещё нет среди известных (по UUID и нижнему регистру имени). */
   default List<RemotePlayer> remotePlayers(String dimensionId, Set<UUID> knownUuids, Set<String> knownNamesLower) {
      return List.of();
   }

   default List<Territory> territories(String voxyWorldId, String dimensionId) {
      return List.of();
   }

   /** Экран миров сервера или null. */
   default Screen worldsScreen(Minecraft minecraft, String dimensionId, double centerX, double centerZ, double blocksPerPixel) {
      return null;
   }

   // --- настройки ---

   default boolean playersSettingOn() {
      return false;
   }

   default void togglePlayersSetting() {
   }

   default boolean flagsSettingOn() {
      return false;
   }

   default void toggleFlagsSetting() {
   }

   /** Подписи вариантов выбора карты мира сервера (готовые строки). */
   default List<String> mapChoiceLabels() {
      return List.of();
   }

   default int mapChoiceIndex(String voxyWorldId) {
      return 0;
   }

   /** Переключить выбор карты на следующий вариант. */
   default void cycleMapChoice(String voxyWorldId) {
   }

   /** Префиксы ключей конфига, которыми владеет интеграция (VoxyMapSettings хранит их как есть). */
   default List<String> settingsKeyPrefixes() {
      return List.of();
   }

   static ServerMapIntegration get() {
      return Holder.INSTANCE;
   }

   final class Holder {
      static final ServerMapIntegration INSTANCE = load();

      private Holder() {
      }

      private static ServerMapIntegration load() {
         try (InputStream in = ServerMapIntegration.class.getResourceAsStream("/META-INF/voxymapaddon/extension.txt")) {
            if (in == null) {
               return NONE;
            }

            String className = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            Class<?> type = Class.forName(className, true, ServerMapIntegration.class.getClassLoader());
            ServerMapIntegration loaded = (ServerMapIntegration)type.getDeclaredConstructor().newInstance();
            VoxyMapClient.LOGGER.info("[VoxyMap] Server map extension loaded.");
            return loaded;
         } catch (Throwable var3) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Server map integration failed to start; it stays off.", var3);
            return NONE;
         }
      }
   }
}
