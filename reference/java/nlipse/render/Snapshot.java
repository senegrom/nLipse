package nlipse.render;

import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import nlipse.model.*;

/** Draws scene number N of a table made by Curves with the original renderer. args: TABLE N WIDTH HEIGHT FILE.png */
public final class Snapshot {
    static double number(final String hex) { return Double.longBitsToDouble(Long.parseUnsignedLong(hex, 16)); }

    public static void main(final String[] args) throws Exception {
        final int wanted = Integer.parseInt(args[1]), width = Integer.parseInt(args[2]), height = Integer.parseInt(args[3]);
        int scene = 0;
        String[] head = null;
        final List<Focus> foci = new ArrayList<>();
        for (final String line : Files.readAllLines(Path.of(args[0]))) {
            final String[] p = line.split(" ");
            if (p[0].equals("scene") && ++scene == wanted) head = p;
            if (scene == wanted && p[0].equals("focus")) foci.add(new Focus(number(p[1]), number(p[2]), number(p[3])));
        }
        final double left = number(head[3]), right = number(head[4]), bottom = number(head[5]), top = number(head[6]);
        final double half = (top - bottom) / 2.0 * (width - 1.0) / (height - 1.0), middle = (left + right) / 2.0;
        final Viewport view = new Viewport(middle - half, middle + half, bottom, top);
        final CurveType type = CurveType.valueOf(head[1]);
        final boolean log = head[10].equals("1");
        final PlotRenderer renderer = new PlotRenderer();
        PlotSnapshot s = new PlotSnapshot(type, number(head[2]), foci, 0, 1, Integer.parseInt(head[9]), view, true, true, true, log, false, -1);
        final FieldExtrema e = renderer.render(new RenderRequest(s, width, height, RenderQuality.FULL), CancellationToken.NONE).extrema().orElseThrow();
        s = new PlotSnapshot(type, number(head[2]), foci, e.displayMinimum(), e.displayMaximum(), Integer.parseInt(head[9]), view, true, true, true, log, false, -1);
        long best = Long.MAX_VALUE;
        RenderResult result = null;
        for (int round = 0; round < 8; round++) result = new PlotRenderer().render(new RenderRequest(s, width, height, RenderQuality.FULL), CancellationToken.NONE);
        for (int round = 0; round < 5; round++) {
            result = new PlotRenderer().render(new RenderRequest(s, width, height, RenderQuality.FULL), CancellationToken.NONE);
            best = Math.min(best, result.renderNanos());
        }
        ImageIO.write(result.image(), "png", Path.of(args[4]).toFile());
        System.out.println("whole picture " + best / 10_000 + " / 100 ms");
    }
}
