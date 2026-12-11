package com.mvpitsolutions.rooftopcamera;

import java.awt.Rectangle;
import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CameraAlignmentTest
{
    @Test
    public void forcedCameraRecoveryUsesTheActualReachableCameraAsTheNextTarget()
    {
        CameraTarget recovered = RooftopCameraPlugin.canonicalCameraTarget(16391, 1173, 509);

        assertEquals(0, recovered.yaw);
        assertEquals(1176, recovered.pitch);
        assertEquals(512, recovered.zoom);
        assertTrue(RooftopCameraPlugin.cameraAligned(16391, 1173, 509, recovered));
    }

    @Test
    public void hiddenCourseViewIsRejectedOnlyBeforeTheLapBegins()
    {
        assertTrue(RooftopCameraPlugin.shouldRejectVisuallyUselessView(false, true, 6, 0));
        assertFalse(RooftopCameraPlugin.shouldRejectVisuallyUselessView(true, true, 6, 0));
        assertFalse(RooftopCameraPlugin.shouldRejectVisuallyUselessView(false, true, 6, 1));
        assertFalse(RooftopCameraPlugin.shouldRejectVisuallyUselessView(false, false, 6, 0));
    }

    @Test
    public void firstCalibrationTargetFollowsTheLiveCameraUntilTheLapStarts()
    {
        assertTrue(RooftopCameraPlugin.shouldFollowLiveCameraForBaseline(0, false));
        assertFalse(RooftopCameraPlugin.shouldFollowLiveCameraForBaseline(0, true));
        assertFalse(RooftopCameraPlugin.shouldFollowLiveCameraForBaseline(1, false));
    }

    private static final TravelProfile PROFILE = new TravelProfile(
        16380, 1000, 500, 1, 1, 1, 1, 1, 2);

    @Test
    public void acceptsSmallWrappedYawDifference()
    {
        assertTrue(RooftopCameraPlugin.cameraAligned(2, 1004, 508, PROFILE));
    }

    @Test
    public void oppositeAndQuarterHeadingsAreSeparateEvenWithTheSameLowBits()
    {
        CameraTarget target = new CameraTarget(800, 1112, 512);
        for (int turn : new int[]{2048, 4096, 8192, 12288})
        {
            assertFalse(RooftopCameraPlugin.cameraAligned(800 + turn, 1112, 512, target));
        }
        assertEquals(90, CameraTarget.degrees(CameraTarget.yawDelta(16000, 3712)));
        assertEquals(-90, CameraTarget.degrees(CameraTarget.yawDelta(3712, 16000)));
    }

    @Test
    public void rejectsAnyMaterialCameraMismatch()
    {
        assertFalse(RooftopCameraPlugin.cameraAligned(40, 1000, 500, PROFILE));
        assertFalse(RooftopCameraPlugin.cameraAligned(16380, 1013, 500, PROFILE));
        assertFalse(RooftopCameraPlugin.cameraAligned(16380, 1000, 514, PROFILE));
    }

    @Test
    public void requestedCalibrationTargetUsesTheSameStrictTolerance()
    {
        CameraTarget target = new CameraTarget(16380, 1000, 500);
        assertTrue(RooftopCameraPlugin.cameraAligned(2, 1004, 508, target));
        assertFalse(RooftopCameraPlugin.cameraAligned(40, 1000, 500, target));
    }

    @Test
    public void firstUntargetedCalibrationLapIsAccepted()
    {
        assertTrue(RooftopCameraPlugin.calibrationCameraAccepted(null, 1000, 500, 400));
        assertTrue(RooftopCameraPlugin.calibrationCameraAccepted(
            new CameraTarget(1000, 500, 400), 1004, 504, 408));
        assertFalse(RooftopCameraPlugin.calibrationCameraAccepted(
            new CameraTarget(1000, 500, 400), 1040, 500, 400));
    }

    @Test
    public void markersAppearOnlyAfterCampaignAndAtWinningCamera()
    {
        ScreenMarkerLayout layout = new ScreenMarkerLayout(800, 600,
            Arrays.asList(new Rectangle(1, 2, 3, 4)));
        assertFalse(RooftopCameraPlugin.markersAvailable(false, layout, PROFILE, 16380, 1000, 500));
        assertFalse(RooftopCameraPlugin.markersAvailable(true, layout, PROFILE, 40, 1000, 500));
        assertTrue(RooftopCameraPlugin.markersAvailable(true, layout, PROFILE, 16380, 1000, 500));
    }

    @Test
    public void historicalV2MarkerGeometryNeverRendersAsActiveGuidance()
    {
        ScreenMarkerLayout legacy = ScreenMarkerLayout.parse("v2|800,600|1:2:30:40");

        assertFalse(RooftopCameraPlugin.markersAvailable(true, legacy, PROFILE, 16380, 1000, 500));
    }

    @Test
    public void completedSearchKeepsWinnerAsAlignmentTarget()
    {
        CameraTarget target = RooftopCameraPlugin.effectiveAlignmentTarget(null, PROFILE);
        assertEquals(new CameraTarget(PROFILE.yaw, PROFILE.pitch, PROFILE.zoom).key(), target.key());
    }
}
