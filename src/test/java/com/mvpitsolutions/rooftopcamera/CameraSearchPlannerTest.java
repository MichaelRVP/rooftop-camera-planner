package com.mvpitsolutions.rooftopcamera;

import java.awt.Rectangle;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CameraSearchPlannerTest
{
    private final CameraSearchPlanner planner = new CameraSearchPlanner();
    private final CameraBounds bounds = new CameraBounds();

    @Test
    public void measuresFourDirectionsBeforeChangingTiltOrZoom()
    {
        for (int startingYaw : new int[]{0, 833, 4096, 16192})
        {
            CameraTarget camera = new CameraTarget(startingYaw, 1288, 512);
            SearchHistory history = new SearchHistory();
            Set<Integer> measured = new HashSet<>();
            for (int lap = 0; lap < 4; lap++)
            {
                camera = planner.nextTarget(history, history.bestOperational(), camera, bounds);
                assertTrue(measured.add(camera.yaw));
                assertEquals(0, CameraTarget.yawDelta(startingYaw, camera.yaw) % CameraTarget.QUARTER_TURN);
                assertEquals(1288, camera.pitch);
                assertEquals(512, camera.zoom);
                sample(history, camera, 100, 0);
            }
            CameraTarget refinement = planner.nextTarget(history, history.bestOperational(), camera, bounds);
            assertEquals(startingYaw, refinement.yaw);
            assertEquals(1384, refinement.pitch);
        }
    }

    @Test
    public void hiddenDirectionsAndConstrainedTiltDoNotTrapTheSearch()
    {
        SearchHistory history = new SearchHistory();
        CameraTarget baseline = new CameraTarget(16000, 1288, 512);
        CameraBounds restricted = new CameraBounds(1288, 1288, 512, 512);
        sample(history, baseline, 100, 0);
        for (int k = 0; k < 3; k++)
        {
            CameraTarget rejected = planner.nextTarget(history, history.bestOperational(), baseline, restricted);
            assertEquals(0, CameraTarget.yawDelta(baseline.yaw, rejected.yaw) % CameraTarget.QUARTER_TURN);
            history.getOrCreate(rejected.yaw, rejected.pitch, rejected.zoom).rejectAsUnreachable();
        }

        CameraTarget current = baseline;
        for (int k = 0; k < 5; k++)
        {
            current = planner.nextTarget(history, history.bestOperational(), current, restricted);
            assertEquals(1288, current.pitch);
            assertEquals(512, current.zoom);
            sample(history, current, 100, 0);
        }
        assertNull(planner.nextTarget(history, history.bestOperational(), current, restricted));
        assertTrue(planner.isComplete(history, 6));
    }

    @Test
    public void refinementStartsFromTheBestUsableRoute()
    {
        SearchHistory history = new SearchHistory();
        for (int k = 0; k < 4; k++)
        {
            sample(history, new CameraTarget(k * 4096, 1288, 512), k == 2 ? 40 : 100, k == 2 ? 0 : 99);
        }
        CameraTarget pitch = planner.nextTarget(history, history.bestOperational(),
            new CameraTarget(12288, 1288, 512), bounds);
        assertEquals(new CameraTarget(8192, 1384, 512).key(), pitch.key());
        sample(history, pitch, 110, 0);
        CameraTarget zoom = planner.nextTarget(history, history.bestOperational(), pitch, bounds);
        assertEquals(new CameraTarget(8192, 1288, 462).key(), zoom.key());
        sample(history, zoom, 110, 0);
        assertNull(planner.nextTarget(history, history.bestOperational(), zoom, bounds));
        assertFalse(planner.isComplete(history, 8));
        assertTrue(planner.nextTarget(history, history.bestOperational(), zoom, bounds, 8) != null);
    }

    @Test
    public void reportsMeasuredCameraWithoutCollapsingAQuarterTurn()
    {
        SearchHistory history = new SearchHistory();
        sample(history, new CameraTarget(16380, 1288, 512), 100, 0);
        assertEquals("16380:1288:512", history.measurementTarget(3, 1290, 515).key());
        assertEquals("4092:1288:512", history.measurementTarget(4092, 1288, 512).key());
    }

    @Test
    public void unrelatedCursorMotionNeverChoosesTheWinner()
    {
        SearchHistory history = new SearchHistory();
        CameraCandidateStats first = sample(history, new CameraTarget(1, 1288, 512), 100, 0);
        CameraCandidateStats second = sample(history, new CameraTarget(4096, 1288, 512), 100, 0);
        first.mouseTotal = 1000000;
        second.mouseTotal = 1;
        assertFalse(second.isBetterThan(first));
        assertFalse(first.isBetterThan(second));
    }

    private static CameraCandidateStats sample(SearchHistory history, CameraTarget camera, int separation,
        double overlap)
    {
        CameraCandidateStats candidate = history.getOrCreate(camera.yaw, camera.pitch, camera.zoom);
        candidate.samples++;
        candidate.overlapTotal += overlap;
        candidate.representativeLayout = new ScreenMarkerLayout(400, 400,
            List.of(new Rectangle(0, 0, 12, 12), new Rectangle(separation, 0, 12, 12)));
        return candidate;
    }
}
