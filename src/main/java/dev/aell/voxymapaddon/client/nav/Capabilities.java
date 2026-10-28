package dev.aell.voxymapaddon.client.nav;

/** Что есть у игрока для дороги: лодка, элитры (в сумке или надеты) и число фейерверков. */
public record Capabilities(boolean boat, boolean elytra, boolean elytraWorn, int rockets) {
   public static final Capabilities ON_FOOT = new Capabilities(false, false, false, 0);

   /** Лететь можно, только если есть элитры и хотя бы одна ракета. */
   public boolean canFly() {
      return this.elytra && this.rockets > 0;
   }
}
