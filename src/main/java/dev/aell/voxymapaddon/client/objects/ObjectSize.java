package dev.aell.voxymapaddon.client.objects;

/**
 * How big an object is, which sets how it is drawn and over which zoom range its label shows. Zoom is in blocks per
 * screen pixel where the object is: past {@code farBpp} it is too small to matter, below {@code nearBpp} the place
 * itself fills the screen and its label would only cover the houses, so the label fades out at both ends.
 */
public enum ObjectSize {
   VILLAGE(3, 1.0F, 0.35, 8.0, 0xFFE9DDB4),
   TOWN(4, 1.25F, 0.9, 32.0, 0xFFF3C766),
   CITY(5, 1.6F, 2.0, 128.0, 0xFFFF9F5A);

   /** Dot radius, GUI pixels. */
   public final int dot;
   public final float textScale;
   public final double nearBpp;
   public final double farBpp;
   public final int color;

   ObjectSize(int dot, float textScale, double nearBpp, double farBpp, int color) {
      this.dot = dot;
      this.textScale = textScale;
      this.nearBpp = nearBpp;
      this.farBpp = farBpp;
      this.color = color;
   }

   /** Fades over this factor of zoom at each end of the range. */
   private static final double FADE = 1.6;

   /** 0..1: how visible the label is at {@code bpp} blocks per pixel. */
   public float visibility(double bpp) {
      if (!(bpp > 0.0)) {
         return 0.0F;
      }
      double in = Math.log(bpp / this.nearBpp) / Math.log(FADE);
      double out = Math.log(this.farBpp / bpp) / Math.log(FADE);
      return (float)Math.max(0.0, Math.min(1.0, Math.min(in, out)));
   }

   /** Rank for nesting: an object can sit inside a larger one. */
   public int rank() {
      return this.ordinal();
   }

   public String translationKey() {
      return "screen.voxymapaddon.object.size." + this.name().toLowerCase(java.util.Locale.ROOT);
   }

   public static ObjectSize parse(String name) {
      for (ObjectSize size : values()) {
         if (size.name().equals(name)) {
            return size;
         }
      }
      return VILLAGE;
   }
}
