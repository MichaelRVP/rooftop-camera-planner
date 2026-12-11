package com.mvpitsolutions.rooftopcamera;

import java.awt.Rectangle;
import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class SearchHistoryTest
{
    @Test
    public void persistsCandidateEvidenceAndMarkerLayout()
    {
        SearchHistory history = new SearchHistory();
        CameraCandidateStats candidate = history.getOrCreate(32, 1200, 512);
        candidate.samples = 3;
        candidate.overlapTotal = 9;
        candidate.overlapAreaTotal = 270;
        candidate.gapTotal = 300;
        candidate.centerTotal = 600;
        candidate.mouseTotal = 900;
        candidate.rejections = 1;
        candidate.representativeLayout = new ScreenMarkerLayout(800, 600,
            Arrays.asList(new Rectangle(1, 2, 3, 4), new Rectangle(5, 6, 7, 8)));

        SearchHistory parsed = SearchHistory.parse(history.serialize());
        CameraCandidateStats restored = parsed.get(new CameraTarget(32, 1200, 512));
        assertNotNull(restored);
        assertEquals(3, restored.samples);
        assertEquals(3.0, restored.averageOverlap(), 0.001);
        assertEquals(90.0, restored.averageOverlapArea(), 0.001);
        assertEquals(1, restored.rejections);
        assertEquals(new Rectangle(1, 2, 3, 4), restored.representativeLayout.markers.get(0));
    }

    @Test
    public void reranksWhenIncumbentAverageDegrades()
    {
        SearchHistory history = new SearchHistory();
        CameraCandidateStats first = history.getOrCreate(0, 1000, 500);
        first.samples = 2; first.overlapTotal = 6; first.gapTotal = 80; first.centerTotal = 500; first.mouseTotal = 700;
        CameraCandidateStats second = history.getOrCreate(16, 1000, 500);
        second.samples = 2; second.overlapTotal = 4; second.gapTotal = 100; second.centerTotal = 400; second.mouseTotal = 600;
        assertEquals(first, history.best());
        first.samples = 4; first.overlapTotal = 6; first.gapTotal = 260;
        assertEquals(second, history.best());
    }

    @Test
    public void overlapAreaBreaksTiesWithoutMeasuredRouteGeometry()
    {
        SearchHistory history = new SearchHistory();
        CameraCandidateStats narrow = history.getOrCreate(0, 1000, 500);
        narrow.samples = 2; narrow.overlapTotal = 4; narrow.overlapAreaTotal = 100;
        narrow.gapTotal = 0; narrow.centerTotal = 100; narrow.mouseTotal = 100;
        CameraCandidateStats broad = history.getOrCreate(16, 1000, 500);
        broad.samples = 2; broad.overlapTotal = 4; broad.overlapAreaTotal = 200;
        broad.gapTotal = 0; broad.centerTotal = 1000; broad.mouseTotal = 1000;
        assertEquals(broad, history.best());
    }

    @Test
    public void shorterMeasuredRouteWinsDespiteOneMisleadingOverlap()
    {
        SearchHistory history = new SearchHistory();
        CameraCandidateStats compact = history.getOrCreate(0, 1000, 500);
        compact.samples = 1;
        compact.representativeLayout = new ScreenMarkerLayout(500, 500, Arrays.asList(
            new Rectangle(0, 0, 10, 10), new Rectangle(50, 0, 10, 10),
            new Rectangle(50, 50, 10, 10), new Rectangle(0, 50, 10, 10)));
        CameraCandidateStats misleadingOverlap = history.getOrCreate(16, 1000, 500);
        misleadingOverlap.samples = 1;
        misleadingOverlap.overlapTotal = 1;
        misleadingOverlap.representativeLayout = new ScreenMarkerLayout(500, 500, Arrays.asList(
            new Rectangle(0, 0, 100, 10), new Rectangle(90, 0, 10, 10),
            new Rectangle(400, 400, 10, 10), new Rectangle(0, 400, 10, 10)));

        assertEquals(compact, history.best());
    }

    @Test
    public void operationalWinnerRejectsAnEffectivelyInvisibleStep()
    {
        SearchHistory history = new SearchHistory();
        CameraCandidateStats unsafe = history.getOrCreate(0, 1000, 500);
        unsafe.samples = 1;
        unsafe.gapTotal = 1;
        unsafe.representativeLayout = new ScreenMarkerLayout(500, 500, Arrays.asList(
            new Rectangle(0, 0, 20, 20), new Rectangle(50, 0, 40, 4)));
        CameraCandidateStats safe = history.getOrCreate(16, 1000, 500);
        safe.samples = 1;
        safe.gapTotal = 100;
        safe.representativeLayout = new ScreenMarkerLayout(500, 500, Arrays.asList(
            new Rectangle(0, 0, 20, 20), new Rectangle(50, 0, 20, 12)));

        assertEquals(safe, history.bestOperational());
    }

    @Test
    public void historicalLayoutsCannotWinOperationalSelectionUntilRelived()
    {
        SearchHistory history = SearchHistory.parse("32,1200,512,2,4,0,100,200,300,"
            + "djJ8ODAwLDYwMHwxOjI6MjA6MjA,0");

        assertNull(history.bestOperational());
    }
}
