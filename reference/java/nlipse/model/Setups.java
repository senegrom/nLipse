package nlipse.model;

import java.io.PrintStream;
import java.nio.file.*;
import java.util.*;
import nlipse.render.Viewport;

/**
 * What the Java version of nLipse saves and reads as a setup.
 *
 * With "write TABLE" it saves forty random setups and puts the files into one table: after a line "setup WHAT-IS-IN-IT" come the lines of the file, each after a "|". With "read FILE..." it says for each file what it finds in it, or why
 * it refuses it. The numbers are the hexadecimal bits of doubles.
 */
public final class Setups {
    static String bits(final double value) {
        return String.format("%016x", Double.doubleToRawLongBits(value));
    }

    static String told(final PlotConfig c) {
        final StringJoiner words = new StringJoiner(" ");
        words.add(c.curveType().name()).add(bits(c.familyParameter()));
        for (final Focus f : c.foci()) words.add(bits(f.x())).add(bits(f.y())).add(bits(f.weight()));
        words.add("levels").add(bits(c.distanceMin())).add(bits(c.distanceMax())).add("" + c.curveCount());
        words.add("view").add(bits(c.viewport().xMin())).add(bits(c.viewport().xMax())).add(bits(c.viewport().yMin())).add(bits(c.viewport().yMax()));
        return words.add("shown").add("" + c.showBackground()).add("" + c.showExtrema()).add("" + c.logSpacing()).add("" + c.showLegend()).toString();
    }

    static PlotSnapshot random(final Random r, final int n) {
        final CurveType type = CurveType.values()[n % CurveType.values().length];
        final List<Focus> foci = new ArrayList<>();
        for (int k = 1 + r.nextInt(5); k > 0; k--) {
            foci.add(new Focus(n % 4 == 3 ? Double.longBitsToDouble(r.nextLong() & 0xbfffffffffffffffL) : r.nextInt(9) - 4, r.nextGaussian(), n % 5 == 4 ? r.nextDouble() * 1e-300 : r.nextInt(3) - 1));
        }
        final double parameter = type == CurveType.POWER_MEAN ? new double[] {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -2.5, 0}[n / 13] : type.usesParameter() ? r.nextDouble() + 1e-9 : type.defaultParameter();
        final double low = r.nextGaussian() * Math.pow(10, r.nextInt(40) - 20);
        return new PlotSnapshot(type, parameter, foci, low, low + r.nextDouble() * Math.abs(low), 1 + r.nextInt(200),
                new Viewport(-r.nextDouble() * 1e5, r.nextDouble(), -3, 3 + r.nextInt(9)), r.nextBoolean(), r.nextBoolean(), true, r.nextBoolean(), r.nextBoolean(), -1);
    }

    public static void main(final String[] args) throws Exception {
        if (args[0].equals("read")) {
            for (int i = 1; i < args.length; i++) {
                String found;
                try {
                    found = told(PlotConfigIO.load(Path.of(args[i])));
                } catch (final Exception refused) {
                    found = "refused: " + refused.getMessage();
                }
                System.out.println(found);
            }
            return;
        }
        final Path file = Files.createTempFile(Path.of(args[1]).toAbsolutePath().getParent(), "setup", null);
        try (PrintStream out = new PrintStream(args[1], "UTF-8")) {
            final Random r = new Random(5);
            for (int n = 0; n < 40; n++) {
                PlotConfigIO.save(file, random(r, n));
                out.println("setup " + told(PlotConfigIO.load(file)));
                // The second line is the time of day.
                final List<String> lines = Files.readAllLines(file);
                lines.remove(1);
                for (final String line : lines) out.println("|" + line);
            }
        }
        Files.delete(file);
    }
}
