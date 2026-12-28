package nlipse.math;

import java.util.*;
import nlipse.model.*;

/**
 * How long the Java version of nLipse takes for the values of a picture, on one processor, for each family: the measure for the port. Three scenes: "plain" with 3 foci and "many" with 12, seen as after the start, and "far", the 3 foci
 * zoomed out so that they are a hundredth of a pixel apart, where differences cancel. args: WIDTH HEIGHT ROUNDS. Tells nanoseconds for each value (the best round), and how many values were worked out exactly.
 */
public final class Frames {
    static final List<Focus> THREE = List.of(new Focus(-3, 0, 1), new Focus(3, 0, 1), new Focus(0, 4, -1.5));

    static List<Focus> twelve() {
        final List<Focus> foci = new ArrayList<>();
        for (int i = 0; i < 12; i++) foci.add(new Focus(Math.cos(i * 0.7) * (1 + i * 0.08) * 4, Math.sin(i * 0.7) * (1 + i * 0.08) * 4, (i % 5 - 2) * 0.55 + 0.2));
        return foci;
    }

    public static void main(final String[] a) {
        final int width = Integer.parseInt(a[0]), height = Integer.parseInt(a[1]), rounds = Integer.parseInt(a[2]);
        for (final String scene : new String[] {"plain", "many", "far"}) {
            final List<Focus> foci = scene.equals("many") ? twelve() : THREE;
            final double unit = scene.equals("far") ? 600.0 : 0.02;
            for (final CurveType type : CurveType.values()) {
                final double parameter = type == CurveType.POWER_MEAN ? 3 : type.defaultParameter();
                long best = Long.MAX_VALUE, spent = 0;
                double check = 0;
                for (int round = 0; round < rounds; round++) {
                    final ExactBudget budget = ExactBudget.limited(Math.clamp(width + height, 4096, 65536));
                    final DistanceField field = DistanceFields.create(type, foci, parameter, budget);
                    final long start = System.nanoTime();
                    for (int row = 0; row < height; row++) {
                        final double y = (height / 2 - row) * unit;
                        for (int column = 0; column < width; column++) check += field.value((column - width / 2) * unit, y);
                    }
                    best = Math.min(best, System.nanoTime() - start);
                    spent = budget.spent();
                }
                System.out.printf(Locale.ROOT, "%s %s %.1f %d%s%n", scene, type.name(), (double) best / width / height, spent, Double.isNaN(check) ? " nan" : "");
            }
        }
    }
}
