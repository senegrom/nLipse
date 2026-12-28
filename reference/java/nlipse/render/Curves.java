package nlipse.render;

import java.io.PrintStream;
import java.util.*;
import nlipse.math.*;
import nlipse.model.*;

/**
 * Tables of the pictures that the Java version of nLipse makes, for the port: random scenes of all 13 families, with the range of values that is shown, the levels, the shades and the curves. Numbers of a field are the hexadecimal bits
 * of doubles, places in the picture are in pixels.
 *
 *   scene FAMILY PARAMETER LEFT RIGHT BOTTOM TOP WIDTH HEIGHT COUNT LOGARITHMIC
 *   focus X Y WEIGHT                                                     one line for each focus
 *   extent LEAST MOST LEAST-X LEAST-Y MOST-X MOST-Y FROM TO              - instead of the numbers where no value is finite
 *   levels LEVEL...
 *   shades SHADE...                                                      two hexadecimal digits for each place, row by row from the top
 *   piece LEVEL X1 Y1 X2 Y2                                              one line for each piece of a curve that is longer than nothing
 *
 * args: FILE SCENES WIDTH HEIGHT. The same arguments make the same file.
 */
public final class Curves {
    static String bits(final double value) {
        return String.format("%016x", Double.doubleToRawLongBits(value));
    }

    static void write(final PrintStream out, final int seed, final int width, final int height) {
        final Random r = new Random(seed * 0x9E3779B97F4A7C15L);
        final CurveType type = CurveType.values()[seed % CurveType.values().length];
        final boolean whole = r.nextInt(3) == 0;
        final List<Focus> foci = new ArrayList<>();
        for (int n = 1 + r.nextInt(6); n > 0; n--) {
            foci.add(whole ? new Focus(r.nextInt(7) - 3, r.nextInt(7) - 3, r.nextInt(5) - 2)
                    : new Focus(8 * r.nextDouble() - 4, 8 * r.nextDouble() - 4, r.nextInt(3) == 0 ? 1 : 5 * r.nextDouble() - 2.5));
        }
        final double parameter = !type.usesParameter() ? type.defaultParameter() : r.nextInt(3) == 0 ? type.defaultParameter()
                : type == CurveType.POWER_MEAN ? 12 * r.nextDouble() - 6 : 0.05 + 3 * r.nextDouble();
        // As it opens, near a focus, or from far away.
        final double half = switch (r.nextInt(4)) { case 0 -> 0.02 + 0.3 * r.nextDouble(); case 1 -> 30 + 300 * r.nextDouble(); default -> 3 + 5 * r.nextDouble(); };
        final double x = whole ? 0 : foci.getFirst().x() + half * (r.nextDouble() - 0.5), y = whole ? 0 : foci.getFirst().y() + half * (r.nextDouble() - 0.5);
        final double halfWidth = whole ? (width - 1) * 0.25 : half, halfHeight = whole ? (height - 1) * 0.25 : half * (height - 1) / (width - 1);
        final Viewport view = new Viewport(x - halfWidth, x + halfWidth, y - halfHeight, y + halfHeight);
        final boolean logarithmic = r.nextInt(3) == 0;
        final int count = 2 + r.nextInt(9);
        final DistanceField field = DistanceFields.create(type, foci, parameter, ExactBudget.limited(Long.MAX_VALUE));
        final FieldGrid grid = FieldGrid.sample(field, view, width, height, 1, CancellationToken.NONE);
        Optional<FieldExtrema> extent = logarithmic ? grid.getLogarithmicExtrema() : Optional.empty();
        if (extent.isEmpty()) extent = type.hasPole(foci) ? grid.getExtremaBesidePoles() : grid.getExtrema();

        out.println("scene " + type.name() + ' ' + bits(parameter) + ' ' + bits(view.xMin()) + ' ' + bits(view.xMax()) + ' ' + bits(view.yMin()) + ' ' + bits(view.yMax())
                + ' ' + width + ' ' + height + ' ' + count + ' ' + (logarithmic ? 1 : 0));
        for (final Focus f : foci) out.println("focus " + bits(f.x()) + ' ' + bits(f.y()) + ' ' + bits(f.weight()));
        if (extent.isEmpty()) {
            out.println("extent -");
            return;
        }
        final FieldExtrema e = extent.get();
        out.println("extent " + bits(e.minimum()) + ' ' + bits(e.maximum()) + ' ' + bits(e.minimumPoint().x()) + ' ' + bits(e.minimumPoint().y()) + ' ' + bits(e.maximumPoint().x()) + ' ' + bits(e.maximumPoint().y())
                + ' ' + bits(e.displayMinimum()) + ' ' + bits(e.displayMaximum()));
        // Sometimes the levels lie the same way on both sides of 0, as after a fit to round numbers.
        final double end = Math.max(-e.displayMinimum(), e.displayMaximum());
        final double[] levels = r.nextInt(4) == 0 && e.displayMinimum() < 0 && end > 0 ? PlotRenderer.levels(-end, end, count | 1, false)
                : PlotRenderer.levels(e.displayMinimum(), e.displayMaximum(), count, logarithmic);
        final StringBuilder line = new StringBuilder("levels");
        for (final double level : levels) line.append(' ').append(bits(level));
        out.println(line);
        line.setLength(0);
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                line.append(String.format("%02x", (int) Math.round(ScalarRanges.fraction(grid.getValue(column, row), e.displayMinimum(), e.displayMaximum()) * 255)));
            }
        }
        out.println("shades " + line);
        MarchingSquares.traceLevels(grid, field, view, levels, CancellationToken.NONE, (level, x1, y1, x2, y2) -> {
            if (Math.abs(x1 - x2) + Math.abs(y1 - y2) > 1e-9) out.printf(Locale.ROOT, "piece %d %.5f %.5f %.5f %.5f%n", level, x1, y1, x2, y2);
        });
    }

    public static void main(final String[] args) throws Exception {
        try (PrintStream out = new PrintStream(args[0], "UTF-8")) {
            for (int seed = 0; seed < Integer.parseInt(args[1]); seed++) write(out, seed, Integer.parseInt(args[2]), Integer.parseInt(args[3]));
        }
    }
}
