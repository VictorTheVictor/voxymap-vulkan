package dev.aell.voxymapaddon.client.shapes;

/**
 * Параметры построения фигуры: центр в блоках, размеры (полная ширина/высота в блоках),
 * поворот в градусах по часовой и плотность — либо число меток, либо шаг между ними.
 */
public record ShapeParams(ShapeType type, int centerX, int centerZ, double width, double height,
                          double rotationDeg, DensityMode densityMode, int count, double spacing) {

    public enum DensityMode {
        COUNT, SPACING
    }

    public ShapeParams withType(ShapeType t) {
        return new ShapeParams(t, centerX, centerZ, width, height, rotationDeg, densityMode, count, spacing);
    }

    public ShapeParams withCenter(int x, int z) {
        return new ShapeParams(type, x, z, width, height, rotationDeg, densityMode, count, spacing);
    }

    public ShapeParams withSize(double w, double h) {
        return new ShapeParams(type, centerX, centerZ, w, h, rotationDeg, densityMode, count, spacing);
    }

    public ShapeParams withRotation(double deg) {
        return new ShapeParams(type, centerX, centerZ, width, height, deg, densityMode, count, spacing);
    }

    public ShapeParams withDensity(DensityMode mode, int count, double spacing) {
        return new ShapeParams(type, centerX, centerZ, width, height, rotationDeg, mode, count, spacing);
    }
}
