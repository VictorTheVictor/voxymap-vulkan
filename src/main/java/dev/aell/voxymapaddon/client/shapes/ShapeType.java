package dev.aell.voxymapaddon.client.shapes;

import java.util.ArrayList;
import java.util.List;

/**
 * Каталог фигур. Каждая фигура задаётся замкнутой (или разомкнутой) ломаной
 * в единичном квадрате [-1;1]² (x — восток, y — юг, то есть «вниз» на карте)
 * и набором «якорей» — индексов вершин, которые обязаны попасть в выборку
 * при любой плотности (углы многоугольников, вырез и остриё сердца).
 */
public enum ShapeType {
    HEART_CLASSIC("heart_classic", "♥", 1.0),
    HEART_WIDE("heart_wide", "♥", 0.75),
    HEART_ROUND("heart_round", "♥", 1.0),
    HEART_SHARP("heart_sharp", "♥", 1.0),
    CIRCLE("circle", "●", 1.0),
    ELLIPSE("ellipse", "●", 0.6),
    SQUARE("square", "■", 1.0),
    RECTANGLE("rectangle", "■", 0.5),
    TRIANGLE("triangle", "▲", 1.0),
    DIAMOND("diamond", "◆", 1.0),
    PENTAGON("pentagon", "⬠", 1.0),
    HEXAGON("hexagon", "⬡", 1.0),
    OCTAGON("octagon", "●", 1.0),
    STAR5("star5", "★", 1.0),
    STAR6("star6", "★", 1.0),
    STAR4("star4", "✦", 1.0),
    CROSS("cross", "✚", 1.0),
    ARROW("arrow", "➤", 1.0),
    SPIRAL("spiral", "๑", 1.0);

    private final String id;
    private final String symbol;
    /** Отношение высоты к ширине по умолчанию (сколько задать «высоту», когда пользователь выбрал фигуру). */
    private final double defaultAspect;

    ShapeType(String id, String symbol, double defaultAspect) {
        this.id = id;
        this.symbol = symbol;
        this.defaultAspect = defaultAspect;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "voxymap.shape." + id;
    }

    /** Символ метки по умолчанию для этой фигуры (буква на маркере метки). */
    public String symbol() {
        return symbol;
    }

    public double defaultAspect() {
        return defaultAspect;
    }

    public boolean isHeart() {
        return this == HEART_CLASSIC || this == HEART_WIDE || this == HEART_ROUND || this == HEART_SHARP;
    }

    public static ShapeType byId(String id) {
        for (ShapeType t : values()) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return HEART_CLASSIC;
    }

    /** Контур фигуры в единичном квадрате. */
    public Outline outline() {
        return switch (this) {
            case HEART_CLASSIC -> classicHeart(3);
            case HEART_WIDE -> classicHeart(1);
            case HEART_ROUND -> builtHeart(0.5, -0.42, 140, 20);
            case HEART_SHARP -> builtHeart(0.46, -0.5, 155, -30);
            case CIRCLE, ELLIPSE -> circle();
            case SQUARE, RECTANGLE -> polygon(new double[][]{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}});
            case TRIANGLE -> polygon(new double[][]{{0, -1}, {1, 0.85}, {-1, 0.85}});
            case DIAMOND -> polygon(new double[][]{{0, -1}, {1, 0}, {0, 1}, {-1, 0}});
            case PENTAGON -> regular(5);
            case HEXAGON -> regular(6);
            case OCTAGON -> regular(8);
            case STAR5 -> star(5, 0.42);
            case STAR6 -> star(6, 0.55);
            case STAR4 -> cuspStar(0.7);
            case CROSS -> polygon(new double[][]{
                    {-0.33, -1}, {0.33, -1}, {0.33, -0.33}, {1, -0.33}, {1, 0.33}, {0.33, 0.33},
                    {0.33, 1}, {-0.33, 1}, {-0.33, 0.33}, {-1, 0.33}, {-1, -0.33}, {-0.33, -0.33}});
            case ARROW -> polygon(new double[][]{
                    {0, -1}, {1, 0.05}, {0.4, 0.05}, {0.4, 1}, {-0.4, 1}, {-0.4, 0.05}, {-1, 0.05}});
            case SPIRAL -> spiral();
        };
    }

    // ------------------------------------------------------------------ формы

    private static final int CURVE_RES = 720;

    /**
     * Классическое «математическое» сердце: x = 16 sin^p t, y = 13 cos t − 5 cos 2t − 2 cos 3t − cos 4t.
     * p = 3 — канон; p = 1 — доли круглее и шире, вырез мельче (широкое сердце). Остриё смотрит на юг.
     */
    private static Outline classicHeart(int xPow) {
        List<double[]> pts = new ArrayList<>(CURVE_RES);
        for (int i = 0; i < CURVE_RES; i++) {
            double t = 2 * Math.PI * i / CURVE_RES;
            double s = Math.sin(t);
            double x = 16 * s * Math.pow(Math.abs(s), xPow - 1);
            double y = 13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t);
            pts.add(new double[]{x, -y}); // минус — остриё вниз (юг)
        }
        normalize(pts);
        int tipIndex = 0;
        for (int i = 1; i < pts.size(); i++) {
            if (pts.get(i)[1] > pts.get(tipIndex)[1]) {
                tipIndex = i;
            }
        }
        return new Outline(pts, true, List.of(0, tipIndex));
    }

    /**
     * Сердце из двух дуг и двух прямых к острию. r — радиус долей, cy — их центр по y,
     * startDeg — угол выреза между долями (больше — глубже вырез), endDeg — угол (в градусах, 0 = восток, по часовой на экране), где дуга правой доли
     * переходит в прямую: положительный — доли круглее (пухлое сердце), отрицательный —
     * стороны длиннее и острее.
     */
    private static Outline builtHeart(double r, double cy, double startDeg, double endDeg) {
        List<double[]> pts = new ArrayList<>();
        List<Integer> anchors = new ArrayList<>();
        double cx = 1 - r; // доли вписаны в единичный квадрат по ширине
        double endRad = Math.toRadians(endDeg);
        double startRad = Math.toRadians(startDeg);
        int steps = 120;
        // правая доля: от выреза через верх к правому боку
        anchors.add(0);
        for (int i = 0; i <= steps; i++) {
            double a = startRad + (endRad - startRad) * i / steps;
            // экранные координаты: y растёт вниз, поэтому синус со знаком минус
            pts.add(new double[]{cx + r * Math.cos(a), cy - r * Math.sin(a)});
        }
        anchors.add(pts.size() - 1);
        pts.add(new double[]{0, 1}); // остриё
        anchors.add(pts.size() - 1);
        // левая доля зеркально, в обратном порядке
        int leftStart = pts.size();
        for (int i = steps; i >= 0; i--) {
            double a = startRad + (endRad - startRad) * i / steps;
            pts.add(new double[]{-(cx + r * Math.cos(a)), cy - r * Math.sin(a)});
        }
        anchors.add(leftStart);
        normalize(pts);
        return new Outline(pts, true, anchors);
    }

    private static Outline circle() {
        List<double[]> pts = new ArrayList<>(CURVE_RES);
        for (int i = 0; i < CURVE_RES; i++) {
            double a = 2 * Math.PI * i / CURVE_RES;
            pts.add(new double[]{Math.sin(a), -Math.cos(a)}); // старт на севере, по часовой
        }
        return new Outline(pts, true, List.of(0));
    }

    private static Outline polygon(double[][] verts) {
        List<double[]> pts = new ArrayList<>();
        List<Integer> anchors = new ArrayList<>();
        for (double[] v : verts) {
            anchors.add(pts.size());
            pts.add(new double[]{v[0], v[1]});
        }
        return new Outline(pts, true, anchors);
    }

    private static Outline regular(int n) {
        double[][] verts = new double[n][];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            verts[i] = new double[]{Math.sin(a), -Math.cos(a)};
        }
        List<double[]> pts = new ArrayList<>();
        for (double[] v : verts) {
            pts.add(v);
        }
        normalize(pts);
        return polygon(pts.toArray(new double[0][]));
    }

    private static Outline star(int n, double inner) {
        double[][] verts = new double[2 * n][];
        for (int i = 0; i < 2 * n; i++) {
            double a = Math.PI * i / n;
            double r = (i % 2 == 0) ? 1 : inner;
            verts[i] = new double[]{r * Math.sin(a), -r * Math.cos(a)};
        }
        List<double[]> pts = new ArrayList<>();
        for (double[] v : verts) {
            pts.add(v);
        }
        normalize(pts);
        return polygon(pts.toArray(new double[0][]));
    }

    /**
     * Четырёхлучевая звезда с вогнутыми сторонами (⯌): суперэллипс |x|^p + |y|^p = 1 при p < 1;
     * p = 2/3 — астроида, p = 0.7 — чуть полнее, чтобы читалась редкими метками. Острия — якоря.
     */
    private static Outline cuspStar(double p) {
        List<double[]> pts = new ArrayList<>(CURVE_RES);
        double e = 2.0 / p;
        for (int i = 0; i < CURVE_RES; i++) {
            double t = 2 * Math.PI * i / CURVE_RES;
            double s = Math.sin(t), c = Math.cos(t);
            double x = Math.signum(s) * Math.pow(Math.abs(s), e);
            double y = -Math.signum(c) * Math.pow(Math.abs(c), e); // старт на севере, по часовой
            pts.add(new double[]{x, y});
        }
        return new Outline(pts, true, List.of(0, CURVE_RES / 4, CURVE_RES / 2, 3 * CURVE_RES / 4));
    }

    /** Спираль в два витка от центра наружу — единственная разомкнутая фигура. */
    private static Outline spiral() {
        List<double[]> pts = new ArrayList<>(CURVE_RES);
        double turns = 2.0;
        for (int i = 0; i <= CURVE_RES; i++) {
            double t = (double) i / CURVE_RES;
            double a = 2 * Math.PI * turns * t;
            double r = t;
            pts.add(new double[]{r * Math.sin(a), -r * Math.cos(a)});
        }
        return new Outline(pts, false, List.of(0, pts.size() - 1));
    }

    /** Растягивает контур так, чтобы он вплотную заполнял квадрат [-1;1]² по обеим осям. */
    private static void normalize(List<double[]> pts) {
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] p : pts) {
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        double sx = maxX - minX, sy = maxY - minY;
        for (double[] p : pts) {
            p[0] = sx == 0 ? 0 : (p[0] - minX) / sx * 2 - 1;
            p[1] = sy == 0 ? 0 : (p[1] - minY) / sy * 2 - 1;
        }
    }

    /** Контур: точки в единичном квадрате, замкнутость, индексы обязательных вершин. */
    public record Outline(List<double[]> points, boolean closed, List<Integer> anchors) {
    }
}
