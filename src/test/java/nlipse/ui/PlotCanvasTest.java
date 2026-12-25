package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import nlipse.render.RenderQuality;
import nlipse.render.RenderResult;

class PlotCanvasTest {
    /** The badge used to vanish with every preview although the full picture was still to come. */
    @Test
    void theRenderingBadgeStaysUntilTheFullPicture() {
        final BufferedImage source = new BufferedImage(200, 120, BufferedImage.TYPE_INT_ARGB);
        final PlotCanvas canvas = new PlotCanvas();
        canvas.setSize(200, 120);
        canvas.setRendering(true);
        final int[] badge = new int[RenderQuality.values().length];
        for (final RenderQuality quality : RenderQuality.values()) {
            canvas.setRenderResult(new RenderResult(source, 1, quality, Optional.empty(), 0));
            final BufferedImage painted = new BufferedImage(200, 120, BufferedImage.TYPE_INT_RGB);
            final Graphics2D graphics = painted.createGraphics();
            canvas.paint(graphics);
            graphics.dispose();
            for (int x = 0; x < 120; x++) {
                if ((painted.getRGB(x, 10) & 0xFF) < 128) {
                    badge[quality.ordinal()]++;
                }
            }
        }
        assertTrue(badge[RenderQuality.PREVIEW.ordinal()] > 20, "no badge after a preview");
        assertEquals(0, badge[RenderQuality.FULL.ordinal()], "a badge on the full picture");
    }

    /** With a picture on screen the reason of a failed render was not shown at all. */
    @Test
    void aFailureIsShownOverTheLastPicture() {
        final PlotCanvas canvas = new PlotCanvas();
        canvas.setSize(200, 120);
        canvas.setRenderResult(blank(200, 120));
        final BufferedImage picture = paint(canvas);
        canvas.setMessage("Rendering failed: no memory");
        final BufferedImage failed = paint(canvas);
        assertTrue(IntStream.range(0, 200 * 40).filter(pixel -> failed.getRGB(pixel % 200, pixel / 200)
                != picture.getRGB(pixel % 200, pixel / 200)).count() > 1000, "no message over the picture");

        canvas.setRenderResult(blank(200, 120));
        assertArrayEquals(pixels(picture), pixels(paint(canvas)), "the message outlives the next picture");
    }

    private static RenderResult blank(final int width, final int height) {
        return new RenderResult(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), 1,
                RenderQuality.FULL, Optional.empty(), 0);
    }

    @Test
    void panPreviewTranslatesTheLastImageAndMarksExposedPixelsUncomputed() {
        final BufferedImage source = new BufferedImage(5, 3, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D sourceGraphics = source.createGraphics();
        try {
            sourceGraphics.setColor(Color.WHITE);
            sourceGraphics.fillRect(0, 0, source.getWidth(), source.getHeight());
            source.setRGB(1, 1, Color.RED.getRGB());
        } finally {
            sourceGraphics.dispose();
        }
        final PlotCanvas canvas = new PlotCanvas();
        canvas.setSize(5, 3);
        canvas.setRenderResult(new RenderResult(source, 1, RenderQuality.FULL,
                Optional.empty(), 1));

        assertTrue(canvas.beginPanPreview());
        canvas.updatePanPreview(2, 0);
        final BufferedImage preview = paint(canvas);
        final BufferedImage exported = canvas.snapshotImage();

        assertEquals(Color.RED.getRGB(), preview.getRGB(3, 1));
        assertEquals(PlotCanvas.UNCOMPUTED_BACKGROUND.getRGB(), preview.getRGB(0, 1));
        assertEquals(Color.RED.getRGB(), exported.getRGB(3, 1));
        assertEquals(PlotCanvas.UNCOMPUTED_BACKGROUND.getRGB(), exported.getRGB(0, 1));

        canvas.commitPanPreview();
        final BufferedImage committed = canvas.snapshotImage();
        assertEquals(Color.RED.getRGB(), committed.getRGB(3, 1));
        assertEquals(PlotCanvas.UNCOMPUTED_BACKGROUND.getRGB(),
                committed.getRGB(0, 1));

        // The wheel clicked without a move leaves the picture as it is
        assertTrue(canvas.beginPanPreview());
        canvas.commitPanPreview();
        assertArrayEquals(pixels(committed), pixels(canvas.snapshotImage()));
    }

    /** The last picture was stretched to the new shape until the next one was drawn. */
    @Test
    void aResizedCanvasKeepsTheLastPictureInItsMiddle() {
        final BufferedImage source = new BufferedImage(5, 3, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 5; x++) {
            for (int y = 0; y < 3; y++) {
                source.setRGB(x, y, x == 1 && y == 1 ? Color.RED.getRGB() : Color.WHITE.getRGB());
            }
        }
        final PlotCanvas canvas = new PlotCanvas();
        canvas.setSize(5, 3);
        canvas.setRenderResult(new RenderResult(source, 1, RenderQuality.FULL, Optional.empty(), 1));

        canvas.setSize(11, 5);
        final BufferedImage wider = paint(canvas);
        for (int x = 0; x < 11; x++) {
            for (int y = 0; y < 5; y++) {
                final Color expected = x < 3 || x > 7 || y < 1 || y > 3 ? PlotCanvas.UNCOMPUTED_BACKGROUND
                        : x == 4 && y == 2 ? Color.RED : Color.WHITE;
                assertEquals(expected.getRGB(), wider.getRGB(x, y), x + ", " + y);
            }
        }
        canvas.setSize(3, 3);
        assertEquals(Color.RED.getRGB(), paint(canvas).getRGB(0, 1));
    }

    @Test
    void emptyCanvasUsesTheUncomputedTint() {
        final PlotCanvas canvas = new PlotCanvas();
        canvas.setSize(20, 20);
        canvas.setMessage("");

        final BufferedImage painted = paint(canvas);

        assertEquals(PlotCanvas.UNCOMPUTED_BACKGROUND.getRGB(), painted.getRGB(0, 0));
        assertTrue(PlotCanvas.UNCOMPUTED_BACKGROUND.getBlue()
                > PlotCanvas.UNCOMPUTED_BACKGROUND.getRed());
    }

    @Test
    void snapshotUsesTheCurrentCanvasSizeRatherThanTheOldRenderSize() {
        final BufferedImage source = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, Color.RED.getRGB());
        source.setRGB(1, 0, Color.BLUE.getRGB());
        source.setRGB(0, 1, Color.GREEN.getRGB());
        source.setRGB(1, 1, Color.WHITE.getRGB());
        final PlotCanvas canvas = new PlotCanvas();
        canvas.setSize(4, 6);
        canvas.setRenderResult(new RenderResult(source, 1, RenderQuality.FULL,
                Optional.empty(), 1));

        final BufferedImage exported = canvas.snapshotImage();

        assertEquals(4, exported.getWidth());
        assertEquals(6, exported.getHeight());
    }

    static int[] pixels(final BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    static BufferedImage paint(final PlotCanvas canvas) {
        final BufferedImage image = new BufferedImage(canvas.getWidth(), canvas.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            canvas.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
