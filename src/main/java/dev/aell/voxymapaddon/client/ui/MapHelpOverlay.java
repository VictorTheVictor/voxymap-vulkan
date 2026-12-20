package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Карточка со всеми клавишами карты: клавиши-«кепки» слева, действие справа. Открывается значком клавиатуры и клавишей H. */
public final class MapHelpOverlay {
   /** Строка справки: клавиши ("@имя" — перевод ключа overlay.voxymapaddon.help.k.имя) и id действия. */
   private record Row(String id, String... keys) {
   }

   private static final int ROW_H = 17;
   private static final int CAP_H = 14;

   private MapHelpOverlay() {
   }

   private static List<Row> rows() {
      List<Row> rows = new ArrayList<>();
      rows.add(new Row("drag", "@lmb"));
      rows.add(new Row("menu", "@rmb"));
      rows.add(new Row("rotate", "@mmb"));
      rows.add(new Row("wheel", "@wheel"));
      rows.add(new Row("move", "W", "A", "S", "D"));
      rows.add(new Row("fast", "Shift"));
      rows.add(new Row("zoom", "+", "−"));
      rows.add(new Row("center", "C"));
      rows.add(new Row("goto", "G"));
      rows.add(new Row("view", "V"));
      rows.add(new Row("cave", "K"));
      rows.add(new Row("layers", "L"));
      rows.add(new Row("objects", "O"));
      rows.add(new Row("slice", "[", "]", "PgUp", "PgDn"));
      rows.add(new Row("follow", "F"));
      rows.add(new Row("edit", "Enter"));
      rows.add(new Row("delete", "Delete"));
      rows.add(new Row("undo", "Ctrl", "Z"));
      rows.add(new Row("hide", "F1"));
      rows.add(new Row("help", "H"));
      List<KeyMapping> mappings = VoxyMapClient.keyMappings();
      String open = !mappings.isEmpty() && !mappings.get(0).isUnbound() ? mappings.get(0).getTranslatedKeyMessage().getString() : "M";
      rows.add(new Row("close", open, "Esc"));
      return rows;
   }

   private static String keyText(String key) {
      return key.startsWith("@") ? Component.translatable("overlay.voxymapaddon.help.k." + key.substring(1)).getString() : key;
   }

   /** Рисует затемнение и карточку по центру экрана. */
   public static void draw(GuiGraphicsExtractor g, int width, int height, float alpha) {
      UiStyle st = UiStyles.current();
      Font font = Minecraft.getInstance().font;
      g.fill(0, 0, width, height, Ui.withAlpha(0xFF000000, 0.45F * alpha));
      List<Row> rows = rows();
      boolean twoColumns = width >= 420;
      int perColumn = twoColumns ? (rows.size() + 1) / 2 : rows.size();
      int columns = twoColumns ? 2 : 1;
      // ширина колонки: самые длинные клавиши плюс самое длинное описание
      int keysW = 0;
      int textW = 0;
      for (Row r : rows) {
         int kw = 0;
         for (String k : r.keys()) {
            kw += font.width(keyText(k)) + 8 + 2;
         }

         keysW = Math.max(keysW, kw);
         textW = Math.max(textW, font.width(Component.translatable("overlay.voxymapaddon.help." + r.id()).getString()));
      }

      int colW = keysW + 8 + textW;
      int cardW = Math.min(width - 24, colW * columns + 12 * (columns - 1) + 28);
      int cardH = 34 + perColumn * ROW_H + 22;
      int cx = (width - cardW) / 2;
      int cy = Math.max(8, (height - cardH) / 2);
      if (st.vanilla()) {
         st.popup(g, cx, cy, cardW, cardH, alpha);
      } else {
         st.card(g, cx, cy, cardW, cardH, alpha);
      }

      String title = Component.translatable("overlay.voxymapaddon.help.title").getString();
      st.text(g, font, title, cx + 14, cy + 12, st.color(UiStyle.Role.TEXT), alpha);
      st.divider(g, cx + 14, cy + 26, cardW - 28, alpha);
      int innerW = cardW - 28;
      int each = (innerW - 12 * (columns - 1)) / columns;
      for (int i = 0; i < rows.size(); i++) {
         int col = i / perColumn;
         int row = i % perColumn;
         int rx = cx + 14 + col * (each + 12);
         int ry = cy + 34 + row * ROW_H;
         Row r = rows.get(i);
         int kx = rx;
         for (String k : r.keys()) {
            kx += st.keyCap(g, font, keyText(k), kx, ry, alpha) + 2;
         }

         int tx = rx + keysW + 8;
         String text = Component.translatable("overlay.voxymapaddon.help." + r.id()).getString();
         st.text(g, font, fit(font, text, rx + each - tx), tx, ry + (CAP_H - 8) / 2, st.color(UiStyle.Role.MUTED), alpha);
      }

      String hint = Component.translatable("overlay.voxymapaddon.help.hint").getString();
      st.text(g, font, hint, cx + 14, cy + cardH - 16, st.color(UiStyle.Role.FAINT), alpha);
   }

   private static String fit(Font font, String s, int max) {
      if (font.width(s) <= max || max <= 0) {
         return s;
      }

      int end = s.length();
      while (end > 0 && font.width(s.substring(0, end) + "…") > max) {
         end--;
      }

      return s.substring(0, Math.max(0, end)) + "…";
   }
}
