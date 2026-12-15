package com.mvpitsolutions.rooftopcamera;

import java.awt.Color;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(RooftopCameraConfig.GROUP)
public interface RooftopCameraConfig extends Config
{
    String GROUP = "rooftopCameraPlanner";

    @ConfigItem(keyName = "autoLearn", name = "Learn better layouts", description = "Learn obstacle screen markers from complete laps and retain the camera with the shortest usable cursor route")
    default boolean autoLearn() { return true; }

    @ConfigItem(keyName = "showAll", name = "Show all obstacles", description = "Highlight every visible rooftop obstacle instead of only the next one")
    default boolean showAllObstacles() { return true; }

    @ConfigItem(keyName = "showDiagnostics", name = "Show optimizer diagnostics", description = "Show detailed camera-search evidence and raw route measurements")
    default boolean showDiagnostics() { return false; }

    @ConfigItem(keyName = "refineCamera", name = "Refine camera (+2 laps)", description = "Turn on to test two additional camera views while preserving all existing calibration history")
    default boolean refineCamera() { return false; }

    @ConfigItem(keyName = "skipCameraView", name = "Skip suggested view",
        description = "Dismiss an unmeasured camera view between laps if the next obstacle is hard to reach")
    default boolean skipCameraView() { return false; }

    @ConfigItem(keyName = "resetCourseCalibration", name = "Reset current course calibration",
        description = "Start fresh for this course and viewport mode. Other courses keep their calibration.")
    default boolean resetCourseCalibration() { return false; }

    @ConfigItem(keyName = "hideGuidancePanel", name = "Hide guidance panel",
        description = "Hide the camera radar and diagnostics at all times. Obstacle markers and calibration remain active.")
    default boolean hideGuidancePanel() { return false; }

    @ConfigItem(keyName = "hideAlignedPanel", name = "Hide panel when camera is aligned",
        description = "Show camera guidance while calibrating or adjusting to a saved view")
    default boolean hideAlignedPanel() { return true; }

    @ConfigItem(keyName = "showFutureMarkers", name = "Preview later mouse positions",
        description = "Show amber forecasts from calibration. The next obstacle uses its current live clickbox.")
    default boolean showFutureMarkers() { return false; }

    @Alpha
    @ConfigItem(keyName = "obstacleColor", name = "Obstacle color", description = "Color used for normal obstacle clickboxes")
    default Color obstacleColor() { return new Color(65, 214, 196, 90); }

    @Alpha
    @ConfigItem(keyName = "nextColor", name = "Next obstacle color", description = "Color used for the expected next obstacle")
    default Color nextColor() { return new Color(255, 197, 61, 170); }
}
