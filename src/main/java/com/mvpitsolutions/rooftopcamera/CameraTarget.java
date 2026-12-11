package com.mvpitsolutions.rooftopcamera;

final class CameraTarget
{
    // RuneLite camera angles use JAU14. Actor orientations use a different scale.
    static final int FULL_TURN = 1 << 14;
    static final int QUARTER_TURN = FULL_TURN / 4;
    static final int YAW_TOLERANCE = 32;
    static final int PITCH_TOLERANCE = 12;
    static final int ZOOM_TOLERANCE = 13;

    final int yaw;
    final int pitch;
    final int zoom;

    CameraTarget(int yaw, int pitch, int zoom)
    {
        this.yaw = normalizeYaw(yaw);
        this.pitch = pitch;
        this.zoom = zoom;
    }

    static int normalizeYaw(int yaw) { return yaw & (FULL_TURN - 1); }

    static int yawDelta(int from, int to)
    {
        int half = FULL_TURN / 2;
        return normalizeYaw(to - from + half) - half;
    }

    static int degrees(int angle) { return (int) Math.round(angle * 360.0 / FULL_TURN); }

    boolean matches(int yaw, int pitch, int zoom)
    {
        return Math.abs(yawDelta(yaw, this.yaw)) <= YAW_TOLERANCE
            && Math.abs(this.pitch - pitch) <= PITCH_TOLERANCE
            && Math.abs(this.zoom - zoom) <= ZOOM_TOLERANCE;
    }

    String key() { return yaw + ":" + pitch + ":" + zoom; }
}
