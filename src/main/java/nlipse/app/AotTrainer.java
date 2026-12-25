package nlipse.app;

import java.util.List;
import java.util.stream.IntStream;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import nlipse.model.PlotModel;
import nlipse.model.PlotSnapshot;
import nlipse.render.CancellationToken;
import nlipse.render.FieldExtrema;
import nlipse.render.PlotRenderer;
import nlipse.render.RenderQuality;
import nlipse.render.RenderRequest;
import nlipse.render.RenderResult;
import nlipse.render.Viewport;

/** Headless representative workload used to train a JDK 25 AOT cache. */
public final class AotTrainer {
    private AotTrainer() {
    }

    public static void main(final String[] arguments) {
        System.setProperty("java.awt.headless", "true");
        preloadUiClasses();
        final PlotRenderer renderer = new PlotRenderer();
        final List<PlotConfig> workloads = List.of(
                ellipse(), cassini(), hyperbola(),
                magnitudeFamily(CurveType.NEAREST, 0.05, 4.5),
                magnitudeFamily(CurveType.FARTHEST, 1, 7.5),
                magnitudeFamily(CurveType.QUADRATIC, 1, 10),
                magnitudeFamily(CurveType.RANGE, 0.05, 5.5),
                parameterFamily(CurveType.POWER_MEAN, 0.5, 0.05, 5.5),
                magnitudeFamily(CurveType.MEDIAN, 0.05, 5.5),
                parameterFamily(CurveType.SMOOTH_NEAREST, 0.35, 0.05, 5.5),
                parameterFamily(CurveType.SMOOTH_FARTHEST, 0.75, 0.05, 7.5),
                parameterFamily(CurveType.GAUSSIAN, 0.9, -1.5, 1.5),
                potential());
        long checksum = 0;
        for (int iteration = 0; iteration < 2; iteration++) {
            for (final PlotConfig workload : workloads) {
                checksum = Long.rotateLeft(checksum, 9) ^ renderSequence(renderer, workload);
            }
        }
        System.out.println("nLipse AOT training complete: " + Long.toUnsignedString(checksum));
    }

    private static void preloadUiClasses() {
        final ClassLoader loader = AotTrainer.class.getClassLoader();
        for (final String className : List.of(
                "nlipse.app.Main",
                "nlipse.ui.PlotCanvas",
                "nlipse.ui.PlotController",
                "nlipse.ui.PlotWindow",
                "nlipse.ui.SetupDialog")) {
            try {
                Class.forName(className, false, loader);
            } catch (final ClassNotFoundException exception) {
                throw new IllegalStateException("Missing application class: " + className, exception);
            }
        }
    }

    private static long renderSequence(final PlotRenderer renderer, final PlotConfig workload) {
        final PlotModel model = new PlotModel(workload);
        long checksum = render(renderer, model.snapshot());
        model.setViewport(workload.viewport().panPixels(24, -12, 720, 540));
        checksum ^= Long.rotateLeft(render(renderer, model.snapshot()), 11);
        model.resetViewport();
        model.setShowBackground(!workload.showBackground());
        checksum ^= Long.rotateLeft(render(renderer, model.snapshot()), 23);
        return checksum;
    }

    private static long render(final PlotRenderer renderer, final PlotSnapshot snapshot) {
        final RenderResult result = renderer.render(
                new RenderRequest(snapshot, 720, 540, RenderQuality.FULL),
                CancellationToken.NONE);
        final int centre = result.image().getRGB(result.image().getWidth() / 2,
                result.image().getHeight() / 2);
        final FieldExtrema extrema = result.extrema().orElseThrow(
                () -> new IllegalStateException("AOT training field has no finite samples"));
        return Double.doubleToLongBits(extrema.minimum())
                ^ Long.rotateLeft(Double.doubleToLongBits(extrema.maximum()), 17)
                ^ Integer.toUnsignedLong(centre);
    }

    private static PlotConfig ellipse() {
        return new PlotConfig(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(2, 0, 1), new Focus(0, 1, 1),
                        new Focus(-1, -1.5, 1)),
                2, 12, 24, new Viewport(-4, 4, -3, 3),
                true, true, true, false, true);
    }

    private static PlotConfig cassini() {
        return new PlotConfig(CurveType.CASSIN, CurveType.CASSIN.defaultParameter(),
                List.of(new Focus(-1.2, 0, 1), new Focus(1.2, 0, 1)),
                0.05, 12, 24, new Viewport(-3, 3, -2.5, 2.5),
                true, true, true, true, true);
    }

    private static PlotConfig hyperbola() {
        final List<Focus> foci = IntStream.range(0, 40)
                .mapToObj(index -> {
                    final double angle = index * Math.TAU / 40;
                    return new Focus(2.2 * Math.cos(angle), 2.2 * Math.sin(angle),
                            0.5 + index % 5 * 0.25);
                })
                .toList();
        return new PlotConfig(CurveType.HYPERB, CurveType.HYPERB.defaultParameter(), foci,
                0.05, 5, 20, new Viewport(-4, 4, -3, 3),
                false, true, true, false, true);
    }

    private static PlotConfig magnitudeFamily(final CurveType type,
            final double minimum, final double maximum) {
        return parameterFamily(type, type.defaultParameter(), minimum, maximum);
    }

    private static PlotConfig parameterFamily(final CurveType type, final double parameter,
            final double minimum, final double maximum) {
        return new PlotConfig(type, parameter,
                List.of(
                        new Focus(-1.7, -0.2, 1),
                        new Focus(1.5, 0.1, 0.65),
                        new Focus(0.2, 1.8, -1.25),
                        new Focus(0, -1.5, 0)),
                minimum, maximum, 22, new Viewport(-4, 4, -3, 3),
                true, true, true, false, true);
    }

    private static PlotConfig potential() {
        return new PlotConfig(CurveType.POTENTIAL, CurveType.POTENTIAL.defaultParameter(),
                List.of(
                        new Focus(-1.2, 0, 1),
                        new Focus(1.2, 0, -1),
                        new Focus(0, 1.6, 0.65)),
                -2.5, 2.5, 25, new Viewport(-4, 4, -3, 3),
                true, true, true, false, true);
    }
}
