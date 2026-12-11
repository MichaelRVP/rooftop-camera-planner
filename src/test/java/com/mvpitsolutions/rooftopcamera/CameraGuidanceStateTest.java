package com.mvpitsolutions.rooftopcamera;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CameraGuidanceStateTest
{
    @Test
    public void reportsAllRequiredCameraMovements()
    {
        CameraGuidanceState state = new CameraGuidanceState(200, -40, 100, true, 2);
        assertEquals("TURN LEFT", state.turnLabel());
        assertEquals("TILT TOWARD HORIZON", state.tiltLabel());
        assertEquals("ZOOM IN", state.zoomLabel());
        assertFalse(state.isAligned());
    }

    @Test
    public void givesOneInstructionThenHoldsDuringMeasurement()
    {
        assertEquals("TURN LEFT 90°",
            new CameraGuidanceState(4096, -60, 100, true, 1).nextAdjustment());
        assertEquals("TILT TOWARD HORIZON",
            new CameraGuidanceState(0, -60, 100, true, 1).nextAdjustment());
        assertEquals("ZOOM IN", new CameraGuidanceState(0, 0, 100, true, 1).nextAdjustment());
        assertEquals("HOLD CAMERA",
            new CameraGuidanceState(4096, -60, 100, true, 1, 6, 0, 4096, true).nextAdjustment());
    }

    @Test
    public void locksInsideTheSameToleranceUsedByCalibration()
    {
        CameraGuidanceState state = new CameraGuidanceState(8, -4, 8, true, 4);
        assertTrue(state.isAligned());
        assertEquals("YAW SET", state.turnLabel());
        assertEquals("PITCH SET", state.tiltLabel());
        assertEquals("ZOOM SET", state.zoomLabel());
    }

    @Test
    public void negativeZoomDeltaMeansZoomOut()
    {
        assertEquals("ZOOM OUT", new CameraGuidanceState(0, 0, -100, true, 2).zoomLabel());
    }
}
