package com.mvpitsolutions.rooftopcamera;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import net.runelite.client.ui.overlay.components.LayoutableRenderableEntity;

final class CameraRadarComponent implements LayoutableRenderableEntity
{
    private static final Color SURFACE = new Color(20, 31, 41, 245);
    private static final Color SURFACE_EDGE = new Color(69, 96, 113, 210);
    private static final Color MUTED = new Color(151, 170, 182);
    private static final Color GRID = new Color(83, 111, 126, 125);
    private static final Color AQUA = new Color(68, 224, 196);
    private static final Color GOLD = new Color(255, 194, 68);
    private static final Color TRACK = new Color(46, 64, 76);

    private final Rectangle bounds = new Rectangle();
    private Point preferredLocation = new Point();
    private Dimension preferredSize = new Dimension(344, 260);
    private CameraGuidanceState state;
    private String courseName = "Rooftop course";
    private int nextObstacle = -1;
    private int routeProgress;
    private int routeTotal;
    private boolean stableLap = true;
    private double bestOverlap = Double.NaN;
    private double bestGap = Double.NaN;
    private int evidenceLaps;
    private int testedViews;
    private double lastTravel = Double.NaN;
    private String calibrationNote;

    void setState(CameraGuidanceState state)
    {
        this.state = state;
    }

    void setCalibrationNote(String calibrationNote)
    {
        this.calibrationNote = calibrationNote;
    }

    void setRouteState(String courseName, int nextObstacle, int routeProgress,
        int routeTotal, boolean stableLap)
    {
        this.courseName = courseName;
        this.nextObstacle = nextObstacle;
        this.routeProgress = routeProgress;
        this.routeTotal = routeTotal;
        this.stableLap = stableLap;
    }

    void setHistoryState(TravelProfile profile, double lastTravel)
    {
        setHistoryState(profile, lastTravel, profile == null ? 0 : 1);
    }

    void setHistoryState(TravelProfile profile, double lastTravel, int testedViews)
    {
        bestOverlap = profile == null ? Double.NaN : profile.overlappingTransitions;
        bestGap = profile == null ? Double.NaN : profile.markerGap;
        evidenceLaps = profile == null ? 0 : profile.samples;
        this.testedViews = testedViews;
        this.lastTravel = lastTravel;
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        if (state == null) return null;

        int x = preferredLocation.x;
        int y = preferredLocation.y;
        int width = Math.max(320, preferredSize.width);
        int height = 260;
        bounds.setBounds(x, y, width, height);

        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(SURFACE);
        g.fillRoundRect(x, y, width, height, 8, 8);
        g.setColor(SURFACE_EDGE);
        g.drawRoundRect(x, y, width - 1, height - 1, 8, 8);

        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
        g.setColor(Color.WHITE);
        g.drawString(courseName.toUpperCase(), x + 14, y + 23);
        String nextLabel = nextObstacle < 0 ? "ACQUIRING" : "NEXT  " + nextObstacle;
        int nextWidth = g.getFontMetrics().stringWidth(nextLabel);
        g.setColor(GOLD);
        g.drawString(nextLabel, x + width - nextWidth - 14, y + 23);

        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        g.setColor(state.isAligned() ? AQUA : Color.WHITE);
        String cameraStatus = state.nextAdjustment();
        if (!stableLap) cameraStatus = "CAMERA CHANGED - NEXT LAP COUNTS";
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        g.setColor(MUTED);
        String lapLabel = "LAP  " + routeProgress + " / " + routeTotal;
        int lapWidth = g.getFontMetrics().stringWidth(lapLabel);
        g.drawString(lapLabel, x + width - lapWidth - 14, y + 44);

        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        g.setColor(state.isAligned() ? AQUA : Color.WHITE);
        int statusWidth = Math.max(0, width - lapWidth - 42);
        g.drawString(ellipsize(g, cameraStatus, statusWidth), x + 14, y + 44);

        if (calibrationNote != null)
        {
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 10));
            g.setColor(GOLD);
            g.drawString(ellipsize(g, calibrationNote, width - 28), x + 14, y + 60);
        }
        drawHeading(g, x + 70, y + 105, 39);
        drawReadout(g, x + 130, y + 81);
        drawRouteProgress(g, x + 14, y + 161, width - 28);
        drawCalibrationProgress(g, x + 14, y + 191, width - 28);
        drawHistory(g, x + 14, y + 218, width - 28);
        g.dispose();
        return new Dimension(width, height);
    }

    private static String ellipsize(Graphics2D graphics, String text, int maxWidth)
    {
        if (graphics.getFontMetrics().stringWidth(text) <= maxWidth) return text;
        String suffix = "...";
        int end = text.length();
        while (end > 0 && graphics.getFontMetrics().stringWidth(text.substring(0, end) + suffix) > maxWidth)
        {
            end--;
        }
        return end == 0 ? suffix : text.substring(0, end).trim() + suffix;
    }

    private void drawHeading(Graphics2D g, int x, int y, int radius)
    {
        g.setStroke(new BasicStroke(1f));
        g.setColor(GRID);
        g.drawOval(x - radius, y - radius, radius * 2, radius * 2);
        for (int angle = 0; angle < CameraTarget.FULL_TURN; angle += CameraTarget.QUARTER_TURN)
        {
            Point inner = headingPoint(x, y, radius - 5, angle);
            Point outer = headingPoint(x, y, radius, angle);
            g.drawLine(inner.x, inner.y, outer.x, outer.y);
        }

        Point target = headingPoint(x, y, radius - 7, state.targetYaw);
        g.setColor(state.isYawAligned() ? AQUA : GOLD);
        g.fillOval(target.x - 4, target.y - 4, 8, 8);

        Point actual = headingPoint(x, y, radius - 13, state.currentYaw);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f));
        g.drawLine(x, y, actual.x, actual.y);
        g.fillOval(x - 3, y - 3, 6, 6);
    }

    static Point headingPoint(int x, int y, int radius, int yaw)
    {
        // RuneLite's yaw increases counterclockwise for the direction of view.
        double radians = CameraTarget.normalizeYaw(yaw) * (2 * Math.PI / CameraTarget.FULL_TURN);
        return new Point(x - (int) Math.round(radius * Math.sin(radians)),
            y - (int) Math.round(radius * Math.cos(radians)));
    }

    private void drawReadout(Graphics2D g, int x, int y)
    {
        int from = CameraTarget.degrees(state.currentYaw) % 360;
        int to = CameraTarget.degrees(state.targetYaw) % 360;
        drawStatus(g, x, y, "HEADING " + from + "°  →  " + to + "°", state.isYawAligned());
        drawStatus(g, x, y + 22, state.measuring ? "HOLD PITCH" : state.tiltLabel(), state.isPitchAligned());
        drawStatus(g, x, y + 44, state.measuring ? "HOLD ZOOM" : state.zoomLabel(), state.isZoomAligned());
    }

    private void drawStatus(Graphics2D g, int x, int y, String label, boolean complete)
    {
        g.setColor(complete ? AQUA : GOLD);
        g.fillOval(x, y - 7, 7, 7);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        g.drawString(label, x + 13, y);
    }

    private void drawRouteProgress(Graphics2D g, int x, int y, int width)
    {
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        g.setColor(MUTED);
        g.drawString("ROUTE", x, y);
        int barY = y + 6;
        g.setColor(TRACK);
        g.fillRoundRect(x, barY, width, 6, 6, 6);
        int filled = routeTotal <= 0 ? 0 : (int) Math.round(width
            * Math.min(routeProgress, routeTotal) / (double) routeTotal);
        if (filled > 0)
        {
            g.setColor(AQUA);
            g.fillRoundRect(x, barY, filled, 6, 6, 6);
        }
    }

    private void drawCalibrationProgress(Graphics2D g, int x, int y, int width)
    {
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        g.setColor(MUTED);
        String label = state.calibration
            ? "CALIBRATION  " + Math.min(state.completedLaps, state.targetLaps)
                + " / " + state.targetLaps
            : "CALIBRATION COMPLETE";
        g.drawString(label, x, y);
        int gap = 3;
        int segmentWidth = (width - (state.targetLaps - 1) * gap) / state.targetLaps;
        for (int i = 0; i < state.targetLaps; i++)
        {
            g.setColor(!state.calibration || i < state.completedLaps ? AQUA : TRACK);
            g.fillRoundRect(x + i * (segmentWidth + gap), y + 6, segmentWidth, 7, 4, 4);
        }
    }

    private void drawHistory(Graphics2D g, int x, int y, int width)
    {
        g.setColor(SURFACE_EDGE);
        g.drawLine(x, y, x + width, y);
        String[] labels = {"OVERLAP", "MARKER GAP", "TESTED VIEWS", "LAST LAP"};
        String[] values = {
            Double.isNaN(bestOverlap) ? "--" : String.format("%.1f / %d", bestOverlap, routeTotal),
            Double.isNaN(bestGap) ? "--" : String.format("%.0f px", bestGap),
            testedViews == 0 ? "--" : testedViews + " views",
            Double.isNaN(lastTravel) ? "--" : String.format("%.0f px", lastTravel)
        };
        int columnWidth = width / labels.length;
        for (int i = 0; i < labels.length; i++)
        {
            int center = x + i * columnWidth + columnWidth / 2;
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8));
            g.setColor(MUTED);
            drawCentered(g, labels[i], center, y + 13);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            g.setColor(i == 0 ? AQUA : Color.WHITE);
            drawCentered(g, values[i], center, y + 29);
        }
    }

    private static void drawCentered(Graphics2D g, String text, int centerX, int baseline)
    {
        g.drawString(text, centerX - g.getFontMetrics().stringWidth(text) / 2, baseline);
    }

    @Override
    public Rectangle getBounds() { return bounds; }

    @Override
    public void setPreferredLocation(Point preferredLocation)
    {
        this.preferredLocation = preferredLocation;
    }

    @Override
    public void setPreferredSize(Dimension preferredSize)
    {
        this.preferredSize = preferredSize;
    }
}
