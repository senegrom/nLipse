package nlipse.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import nlipse.render.RenderQuality;
import nlipse.render.RenderResult;

/** Resizable image surface. Expensive plot construction happens elsewhere. */
final class PlotCanvas extends JComponent {
    private static final long serialVersionUID = 1L;
    /** Soft blue-lavender shown only where no completed plot pixels exist yet. */
    static final Color UNCOMPUTED_BACKGROUND = new Color(242, 243, 252);

    private transient BufferedImage image;
    private transient BufferedImage panImage;
    private int panOffsetX;
    private int panOffsetY;
    private boolean panPreview;
    private boolean rendering;
    private String message = "Preparing plot…";

    PlotCanvas() {
        setOpaque(true);
        setFocusable(true);
        setPreferredSize(new Dimension(760, 760));
        setMinimumSize(new Dimension(240, 240));
    }

    void setRenderResult(final RenderResult result) {
        image = result.image();
        clearPanPreview();
        // After a preview the full picture is still to come
        rendering = result.quality() == RenderQuality.PREVIEW;
        message = "";
        repaint();
    }

    /** Plot pixels exactly as currently displayed, excluding transient status badges. */
    BufferedImage snapshotImage() {
        final BufferedImage displayed = panPreview && panImage != null ? panImage : image;
        if (displayed == null || getWidth() < 1 || getHeight() < 1) {
            return null;
        }
        final BufferedImage snapshot = new BufferedImage(getWidth(), getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = snapshot.createGraphics();
        try {
            drawDisplayedPlot(graphics, displayed);
        } finally {
            graphics.dispose();
        }
        return snapshot;
    }

    /** Starts an immediate translated-image preview for an interactive pan. */
    boolean beginPanPreview() {
        if (image == null) {
            return false;
        }
        panImage = image;
        panOffsetX = 0;
        panOffsetY = 0;
        panPreview = true;
        rendering = false;
        repaint();
        return true;
    }

    void updatePanPreview(final int offsetX, final int offsetY) {
        if (!panPreview) {
            return;
        }
        panOffsetX = offsetX;
        panOffsetY = offsetY;
        repaint();
    }

    /** Freezes the translated preview so it remains visible while the exact render runs. */
    void commitPanPreview() {
        if (!panPreview || panImage == null || getWidth() < 1 || getHeight() < 1) {
            clearPanPreview();
            return;
        }
        if (panOffsetX == 0 && panOffsetY == 0) {
            image = panImage;
            clearPanPreview();
            repaint();
            return;
        }
        image = snapshotImage();
        clearPanPreview();
        repaint();
    }

    boolean isPanPreviewActive() {
        return panPreview;
    }

    private void clearPanPreview() {
        panImage = null;
        panOffsetX = 0;
        panOffsetY = 0;
        panPreview = false;
    }

    void setRendering(final boolean value) {
        rendering = value;
        repaint();
    }

    void setMessage(final String newMessage) {
        message = newMessage == null ? "" : newMessage;
        rendering = false;
        repaint();
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        super.paintComponent(graphics);
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            final BufferedImage displayed = panPreview && panImage != null ? panImage : image;
            drawDisplayedPlot(g, displayed);
            if (image == null && !message.isEmpty()) {
                drawCentredMessage(g, message);
            }
            if (rendering) {
                drawBadge(g, "Rendering…");
            } else if (image != null && !message.isEmpty()) {
                drawBadge(g, message);
            }
        } finally {
            g.dispose();
        }
    }

    private void drawDisplayedPlot(final Graphics2D graphics,
            final BufferedImage displayed) {
        graphics.setColor(UNCOMPUTED_BACKGROUND);
        graphics.fillRect(0, 0, getWidth(), getHeight());
        if (displayed == null) {
            return;
        }
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        // The view keeps its centre when the canvas is resized: until the next picture is
        // drawn, the last one belongs in the middle, and stretching it would distort it
        final int left = (getWidth() - displayed.getWidth()) / 2 + (panPreview ? panOffsetX : 0);
        final int top = (getHeight() - displayed.getHeight()) / 2 + (panPreview ? panOffsetY : 0);
        graphics.drawImage(displayed, left, top, null);
    }

    private void drawCentredMessage(final Graphics2D g, final String text) {
        g.setColor(new Color(75, 75, 75));
        final FontMetrics metrics = g.getFontMetrics();
        final int x = Math.max(8, (getWidth() - metrics.stringWidth(text)) / 2);
        final int y = Math.max(metrics.getAscent() + 8,
                (getHeight() + metrics.getAscent() - metrics.getDescent()) / 2);
        g.drawString(text, x, y);
    }

    private void drawBadge(final Graphics2D g, final String text) {
        final FontMetrics metrics = g.getFontMetrics();
        final int width = metrics.stringWidth(text) + 16;
        final int height = metrics.getHeight() + 8;
        g.setColor(new Color(255, 255, 255, 220));
        g.fillRoundRect(10, 10, width, height, 10, 10);
        g.setColor(new Color(55, 55, 55));
        g.drawRoundRect(10, 10, width, height, 10, 10);
        g.drawString(text, 18, 14 + metrics.getAscent());
    }
}
