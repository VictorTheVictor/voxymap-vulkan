package dev.aell.voxymapaddon.client.shapes;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Превращает контур фигуры в список блочных координат меток.
 * <p>
 * Алгоритм: контур масштабируется и поворачивается в блоки, считается его длина;
 * якорные вершины (углы) ставятся всегда, остаток меток распределяется по дугам между
 * якорями пропорционально их длине (метод наибольших остатков) и раскладывается
 * равномерно внутри каждой дуги. Так углы квадрата и остриё сердца никогда не теряются,
 * а окружность остаётся равномерной.
 */
public final class ShapeSampler {

    private ShapeSampler() {
    }

    /** Точка в блоках (x — восток, z — юг). */
    public record Point(int x, int z) {
    }

    /** Результат: точки и фактический шаг между ними в блоках. */
    public record Result(List<Point> points, double spacing, double perimeter) {
    }

    public static Result sample(ShapeParams p) {
        ShapeType.Outline outline = p.type().outline();
        List<double[]> world = transform(outline.points(), p);
        double perimeter = length(world, outline.closed());
        int anchors = outline.anchors().size();

        int count;
        if (p.densityMode() == ShapeParams.DensityMode.SPACING) {
            double sp = Math.max(0.5, p.spacing());
            count = (int) Math.round(perimeter / sp);
            if (!outline.closed()) {
                count++;
            }
        } else {
            count = p.count();
        }
        count = Math.max(Math.max(anchors, 2), Math.min(count, MAX_POINTS));

        List<double[]> chosen = distribute(world, outline, count);
        List<Point> pts = dedupe(chosen);
        double spacing = pts.size() <= 1 ? 0
                : perimeter / (outline.closed() ? pts.size() : Math.max(1, pts.size() - 1));
        return new Result(pts, spacing, perimeter);
    }

    public static final int MAX_POINTS = 1500;

    /** Единичный квадрат → блоки: поворот, масштаб к половине ширины/высоты, сдвиг к центру. */
    private static List<double[]> transform(List<double[]> unit, ShapeParams p) {
        double rad = Math.toRadians(p.rotationDeg());
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double hw = p.width() / 2.0, hh = p.height() / 2.0;
        List<double[]> out = new ArrayList<>(unit.size());
        for (double[] u : unit) {
            double x = u[0] * hw, y = u[1] * hh;
            double rx = x * cos - y * sin;
            double ry = x * sin + y * cos;
            out.add(new double[]{p.centerX() + 0.5 + rx, p.centerZ() + 0.5 + ry});
        }
        return out;
    }

    private static double length(List<double[]> pts, boolean closed) {
        double sum = 0;
        int n = pts.size();
        int segs = closed ? n : n - 1;
        for (int i = 0; i < segs; i++) {
            sum += dist(pts.get(i), pts.get((i + 1) % n));
        }
        return sum;
    }

    private static double dist(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    /**
     * Раскладывает count точек: якоря обязательно, остальное — по дугам между
     * соседними якорями пропорционально длине дуги.
     */
    private static List<double[]> distribute(List<double[]> pts, ShapeType.Outline outline, int count) {
        int n = pts.size();
        List<Integer> anchors = new ArrayList<>(outline.anchors());
        anchors.sort(null);
        boolean closed = outline.closed();
        // дуги: от якоря i до следующего якоря (замкнуто — последняя дуга возвращается к первому)
        int arcCount = closed ? anchors.size() : anchors.size() - 1;
        double[] arcLen = new double[arcCount];
        double total = 0;
        for (int a = 0; a < arcCount; a++) {
            int from = anchors.get(a);
            int to = anchors.get((a + 1) % anchors.size());
            arcLen[a] = arcLength(pts, from, to, closed);
            total += arcLen[a];
        }
        int free = count - anchors.size();
        int[] alloc = new int[arcCount];
        if (free > 0 && total > 0) {
            double[] exact = new double[arcCount];
            int given = 0;
            for (int a = 0; a < arcCount; a++) {
                exact[a] = free * arcLen[a] / total;
                alloc[a] = (int) Math.floor(exact[a]);
                given += alloc[a];
            }
            // наибольшие остатки
            while (given < free) {
                int best = -1;
                double bestRem = -1;
                for (int a = 0; a < arcCount; a++) {
                    double rem = exact[a] - alloc[a];
                    if (rem > bestRem) {
                        bestRem = rem;
                        best = a;
                    }
                }
                alloc[best]++;
                exact[best] -= 1; // чтобы остаток пересчитался и очередь двигалась дальше
                given++;
            }
        }
        List<double[]> out = new ArrayList<>(count);
        for (int a = 0; a < arcCount; a++) {
            int from = anchors.get(a);
            int to = anchors.get((a + 1) % anchors.size());
            out.add(pts.get(from));
            int k = alloc[a];
            for (int j = 1; j <= k; j++) {
                double s = arcLen[a] * j / (k + 1);
                out.add(pointAt(pts, from, to, closed, s));
            }
        }
        if (!closed) {
            out.add(pts.get(anchors.get(anchors.size() - 1)));
        }
        return out;
    }

    private static int next(int i, int n) {
        return (i + 1) % n;
    }

    private static double arcLength(List<double[]> pts, int from, int to, boolean closed) {
        int n = pts.size();
        double sum = 0;
        int i = from;
        int guard = 0;
        // do-while: у фигуры с единственным якорем (окружность) дуга обходит весь контур
        do {
            int j = next(i, n);
            sum += dist(pts.get(i), pts.get(j));
            i = j;
        } while (i != to && guard++ <= n);
        return sum;
    }

    /** Точка на дуге from→to на расстоянии s от её начала. */
    private static double[] pointAt(List<double[]> pts, int from, int to, boolean closed, double s) {
        int n = pts.size();
        int i = from;
        int guard = 0;
        while (guard++ <= n) {
            int j = next(i, n);
            double[] a = pts.get(i), b = pts.get(j);
            double d = dist(a, b);
            if (s <= d || j == to) {
                double t = d == 0 ? 0 : Math.min(1, s / d);
                return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
            }
            s -= d;
            i = j;
        }
        return pts.get(to);
    }

    private static List<Point> dedupe(List<double[]> pts) {
        Set<Point> seen = new LinkedHashSet<>();
        for (double[] p : pts) {
            seen.add(new Point((int) Math.floor(p[0]), (int) Math.floor(p[1])));
        }
        return new ArrayList<>(seen);
    }
}
