package com.mvpitsolutions.rooftopcamera;

final class CameraGuidanceState
{
    final int yawDelta;
    final int pitchDelta;
    final int zoomDelta;
    final boolean calibration;
    final int completedLaps;
    final int targetLaps;
    final int currentYaw;
    final int targetYaw;
    final boolean measuring;

    CameraGuidanceState(int yawDelta, int pitchDelta, int zoomDelta,
        boolean calibration, int completedLaps)
    {
        this(yawDelta, pitchDelta, zoomDelta, calibration, completedLaps,
            CameraSearchPlanner.INITIAL_VALID_LAPS);
    }

    CameraGuidanceState(int yawDelta, int pitchDelta, int zoomDelta,
        boolean calibration, int completedLaps, int targetLaps)
    {
        this(yawDelta, pitchDelta, zoomDelta, calibration, completedLaps, targetLaps, 0, yawDelta, false);
    }

    CameraGuidanceState(int yawDelta, int pitchDelta, int zoomDelta,
        boolean calibration, int completedLaps, int targetLaps, int currentYaw, int targetYaw, boolean measuring)
    {
        this.yawDelta = yawDelta;
        this.pitchDelta = pitchDelta;
        this.zoomDelta = zoomDelta;
        this.calibration = calibration;
        this.completedLaps = completedLaps;
        this.targetLaps = Math.max(1, targetLaps);
        this.currentYaw = CameraTarget.normalizeYaw(currentYaw);
        this.targetYaw = CameraTarget.normalizeYaw(targetYaw);
        this.measuring = measuring;
    }

    boolean isYawAligned() { return Math.abs(yawDelta) <= CameraTarget.YAW_TOLERANCE; }
    boolean isPitchAligned() { return Math.abs(pitchDelta) <= CameraTarget.PITCH_TOLERANCE; }
    boolean isZoomAligned() { return Math.abs(zoomDelta) <= CameraTarget.ZOOM_TOLERANCE; }
    boolean isAligned() { return isYawAligned() && isPitchAligned() && isZoomAligned(); }

    String turnLabel()
    {
        return isYawAligned() ? "YAW SET" : yawDelta > 0 ? "TURN LEFT" : "TURN RIGHT";
    }

    String nextAdjustment()
    {
        if (measuring) return "HOLD CAMERA";
        if (!isYawAligned())
        {
            return turnLabel() + " " + Math.max(1, CameraTarget.degrees(Math.abs(yawDelta))) + "°";
        }
        if (!isPitchAligned()) return tiltLabel();
        if (!isZoomAligned()) return zoomLabel();
        return calibration ? "START LAP" : "CAMERA ALIGNED";
    }

    String tiltLabel()
    {
        return isPitchAligned() ? "PITCH SET" : pitchDelta > 0 ? "TILT MORE OVERHEAD" : "TILT TOWARD HORIZON";
    }

    String zoomLabel()
    {
        return isZoomAligned() ? "ZOOM SET" : zoomDelta > 0 ? "ZOOM IN" : "ZOOM OUT";
    }
}
