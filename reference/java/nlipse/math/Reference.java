package nlipse.math;

import java.io.PrintStream;
import java.util.*;
import nlipse.model.*;

/**
 * Tables of what the Java version of nLipse computes, for the port. Random fields of all 13 families, each number as the hexadecimal bits of its double, so that nothing is lost and the sign of a zero shows:
 *
 *   field FAMILY PARAMETER KIND
 *   focus X Y WEIGHT                     one line for each focus
 *   at X Y SINGLE PICTURE EXACTED EXACT  one line for each point
 *
 * SINGLE is the value asked for alone, PICTURE the one in a picture without any exact evaluation, EXACTED in a picture that may use as many as it likes, and EXACT the correctly rounded value of ExactFieldMath, or - where that is not
 * asked: at places that are no finite numbers, without an active focus, for the hyperbola of a single one, and for a potential or a Cassini product at the place of a focus.
 *
 * args: FILE FIELDS-FOR-EACH-KIND POINTS. The random numbers are java.util.Random's, so the same arguments make the same file.
 */
public final class Reference {
    String kind;
    Random r;

    double power(final int lo, final int hi) {
        return Math.scalb(1 + r.nextDouble(), lo + r.nextInt(hi - lo + 1)) * (r.nextBoolean() ? 1 : -1);
    }

    double coordinate(final int how) {
        return switch (how) {
            case 0 -> 10 * r.nextDouble() - 5;
            case 1 -> r.nextInt(11) - 5;
            case 2 -> 0.25 * (r.nextInt(41) - 20);
            case 3 -> power(-60, 60);
            case 4 -> power(-1074, 1022);
            case 5 -> r.nextInt(3) == 0 ? 0 : power(-1074, -1000);
            case 6 -> r.nextInt(4) == 0 ? 10 * r.nextDouble() - 5 : power(1015, 1022) * 1.99;
            case 7 -> r.nextBoolean() ? -0.0 : 0.0;
            default -> 1e8 + r.nextInt(100) * 0.125;
        };
    }

    double weight(final int how) {
        return switch (how) {
            case 0 -> 1;
            case 1 -> r.nextInt(5) - 2;
            case 2 -> 6 * r.nextDouble() - 3;
            case 3 -> power(-60, 60);
            case 4 -> power(-1074, 1023);
            case 5 -> power(1019, 1023);
            case 6 -> power(-1074, -1020);
            case 7 -> 0;
            case 8 -> r.nextBoolean() ? 1 : -0x1.3333333333333p-1;
            default -> 200 * r.nextDouble() - 100;
        };
    }

    double parameter(final CurveType t) {
        if (t == CurveType.POWER_MEAN) {
            final double[] some = {-8, -2, -1, -0.25, 0, 0.25, 1, 2, 8, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e-9, -1e-9, 40, -40, Double.MIN_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
            return r.nextInt(3) == 0 ? 8 * r.nextDouble() - 4 : some[r.nextInt(some.length)];
        }
        if (!t.usesParameter()) return t.defaultParameter();
        return switch (r.nextInt(6)) {
            case 0 -> Math.abs(power(-1074, 1023));
            case 1 -> Math.abs(power(-20, 20));
            case 2 -> Math.abs(power(500, 1023));
            default -> 0.05 + 3 * r.nextDouble();
        };
    }

    void write(final PrintStream b, final int seed, final int points) {
        r = new Random(seed * 0x9E3779B97F4A7C15L ^ kind.hashCode());
        final CurveType t = CurveType.values()[Math.floorMod(seed, CurveType.values().length)];
        final int n = switch (r.nextInt(10)) { case 0 -> 1; case 1, 2, 3 -> 2; case 4 -> 3; case 5 -> 17 + r.nextInt(15); case 6 -> 25 + r.nextInt(40); default -> 3 + r.nextInt(5); };
        int c = r.nextInt(3), w = r.nextInt(4);
        final double p;
        switch (kind) {
            case "wild" -> { c = r.nextInt(9); w = r.nextInt(10); p = parameter(t); }
            case "ends" -> { c = 5 + r.nextInt(2); w = r.nextInt(3) == 0 ? 5 + r.nextInt(2) : r.nextInt(4); p = parameter(t); }
            case "zeros" -> { c = r.nextInt(3); w = r.nextInt(4) == 0 ? 7 : 1; p = r.nextBoolean() ? t.defaultParameter() : parameter(t); }
            default -> p = r.nextBoolean() ? t.defaultParameter() : t == CurveType.POWER_MEAN ? parameter(t) : t.usesParameter() ? 0.05 + 3 * r.nextDouble() : 1;
        }
        final List<Focus> foci = new ArrayList<>();
        final int count = kind.equals("ends") ? Math.min(n, 5) : n;
        for (int i = 0; i < count; i++) {
            if (i > 0 && r.nextInt(5) == 0) {
                final Focus o = foci.get(r.nextInt(i));
                foci.add(new Focus(r.nextBoolean() ? o.x() : -o.x(), o.y(), switch (r.nextInt(3)) { case 0 -> -o.weight(); case 1 -> o.weight(); default -> weight(w); }));
            } else foci.add(new Focus(coordinate(c), coordinate(c), weight(w)));
        }
        b.println("field " + t.name() + " " + hex(p) + " " + kind);
        for (final Focus f : foci) b.println("focus " + hex(f.x()) + " " + hex(f.y()) + " " + hex(f.weight()));
        final DistanceField single = DistanceFields.create(t, foci, p), picture = DistanceFields.create(t, foci, p, ExactBudget.limited(0)), exacted = DistanceFields.create(t, foci, p, ExactBudget.limited(Long.MAX_VALUE));
        final FocusSet set = FocusSet.from(foci);
        for (int k = 0; k < points; k++) {
            double x = coordinate(c), y = coordinate(c);
            final int where = r.nextInt(12);
            if (where == 0) { final Focus o = foci.get(r.nextInt(count)); x = o.x(); y = o.y(); }
            else if (where == 1) x = 0;
            else if (where == 2) { x = power(5, 80); y = power(5, 80); }
            else if (where == 3 && r.nextInt(4) == 0) x = new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}[r.nextInt(3)];
            else if (where == 4) { x = 10 + 90 * r.nextDouble(); y = 10 + 90 * r.nextDouble(); }
            b.println("at " + hex(x) + " " + hex(y) + " " + hex(single.value(x, y)) + " " + hex(picture.value(x, y)) + " " + hex(exacted.value(x, y)) + " " + exact(t, foci, set, x, y, t.normalizeParameter(p)));
        }
    }

    static String hex(final double v) { return Long.toHexString(Double.doubleToRawLongBits(v)); }

    static String exact(final CurveType t, final List<Focus> foci, final FocusSet set, final double x, final double y, final double p) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || foci.stream().noneMatch(f -> f.weight() != 0)) return "-";
        if ((t == CurveType.POTENTIAL || t == CurveType.CASSIN) && foci.stream().anyMatch(f -> f.weight() != 0 && f.x() == x && f.y() == y)) return "-";
        if (t == CurveType.HYPERB && foci.size() < 2) return "-";
        try {
            return hex(switch (t) {
                case LIPSE -> ExactFieldMath.signedDistanceSum(set, x, y);
                case CASSIN -> ExactFieldMath.cassini(set, x, y);
                case HYPERB -> ExactFieldMath.hyperbola(set, x, y);
                case NEAREST -> ExactFieldMath.envelope(set, x, y, true);
                case FARTHEST -> ExactFieldMath.envelope(set, x, y, false);
                case QUADRATIC -> ExactFieldMath.quadraticMagnitudeRoot(set, x, y, 1);
                case RANGE -> ExactFieldMath.range(set, x, y);
                case POTENTIAL -> ExactFieldMath.potential(set, x, y);
                case POWER_MEAN -> p == Double.POSITIVE_INFINITY ? ExactFieldMath.envelope(set, x, y, false) : p == Double.NEGATIVE_INFINITY ? ExactFieldMath.envelope(set, x, y, true) : ExactFieldMath.powerMean(set, x, y, p);
                case MEDIAN -> ExactFieldMath.median(set, x, y);
                case SMOOTH_NEAREST -> ExactFieldMath.smoothEnvelope(set, x, y, p, true);
                case SMOOTH_FARTHEST -> ExactFieldMath.smoothEnvelope(set, x, y, p, false);
                case GAUSSIAN -> ExactFieldMath.gaussian(set, x, y, p);
            });
        } catch (final RuntimeException e) {
            return "-" + e.getClass().getSimpleName();
        }
    }

    public static void main(final String[] a) throws Exception {
        final int fields = Integer.parseInt(a[1]), points = Integer.parseInt(a[2]);
        try (PrintStream b = new PrintStream(a[0], "US-ASCII")) {
            for (final String kind : new String[] {"ordinary", "zeros", "wild", "ends"}) {
                final Reference one = new Reference();
                one.kind = kind;
                for (int seed = 0; seed < fields; seed++) one.write(b, seed, points);
            }
        }
    }
}
