package com.mvpitsolutions.rooftopcamera;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class CameraSearchPlanner
{
    static final int INITIAL_VALID_LAPS = 6;
    private static final int PITCH_STEP = 96;
    private static final int ZOOM_STEP = 50;
    private static final int LOCAL_YAW_STEP = CameraTarget.QUARTER_TURN / 8;
    private final CompoundViewPredictor compoundPredictor = new CompoundViewPredictor();

    CameraTarget nextTarget(SearchHistory history, CameraCandidateStats operationalBest,
        CameraTarget current, CameraBounds bounds, int targetSamples)
    {
        if (isComplete(history, targetSamples)) return null;

        CameraCandidateStats anchor = history.firstEligible();
        if (anchor == null) return current;

        // Compare the four sides of the course at one pitch and zoom before
        // attributing a shorter route to a different camera control.
        List<CameraTarget> headings = new ArrayList<>();
        for (int quarter = 1; quarter <= 3; quarter++)
        {
            headings.add(new CameraTarget(anchor.yaw + quarter * CameraTarget.QUARTER_TURN,
                bounds.clampPitch(anchor.pitch), bounds.clampZoom(anchor.zoom)));
        }
        headings.sort(Comparator.comparingInt(target -> Math.abs(CameraTarget.yawDelta(current.yaw, target.yaw))));
        for (CameraTarget target : headings)
        {
            if (needsLap(history, target)) return target;
        }

        CameraCandidateStats best = operationalBest == null ? history.best() : operationalBest;
        CameraTarget center = new CameraTarget(best.yaw, bounds.clampPitch(best.pitch), bounds.clampZoom(best.zoom));
        for (CameraTarget target : nearbyViews(center, bounds))
        {
            if (needsLap(history, target)) return target;
        }

        // A prediction is a candidate only. Wide turns are measured because
        // an occlusion or perspective change is not a linear screen shift.
        CompoundViewPredictor.Prediction prediction = compoundPredictor.bestPrediction(history, bounds);
        if (prediction != null && needsLap(history, prediction.target)) return prediction.target;
        return center;
    }

    CameraTarget nextTarget(SearchHistory history, CameraCandidateStats operationalBest,
        CameraTarget current, CameraBounds bounds)
    {
        return nextTarget(history, operationalBest, current, bounds, INITIAL_VALID_LAPS);
    }

    boolean isComplete(SearchHistory history, int targetSamples)
    {
        return history.totalSamples() >= targetSamples;
    }

    private static boolean needsLap(SearchHistory history, CameraTarget target)
    {
        for (CameraCandidateStats candidate : history.all())
        {
            CameraTarget attempted = new CameraTarget(candidate.yaw, candidate.pitch, candidate.zoom);
            if (attempted.matches(target.yaw, target.pitch, target.zoom)
                && (candidate.isEligible() || candidate.isRejected())) return false;
        }
        return true;
    }

    private static List<CameraTarget> nearbyViews(CameraTarget center, CameraBounds bounds)
    {
        return List.of(
            new CameraTarget(center.yaw, bounds.clampPitch(center.pitch + PITCH_STEP), center.zoom),
            new CameraTarget(center.yaw, center.pitch, bounds.clampZoom(center.zoom - ZOOM_STEP)),
            new CameraTarget(center.yaw - LOCAL_YAW_STEP, center.pitch, center.zoom),
            new CameraTarget(center.yaw + LOCAL_YAW_STEP, center.pitch, center.zoom),
            new CameraTarget(center.yaw, bounds.clampPitch(center.pitch - PITCH_STEP), center.zoom),
            new CameraTarget(center.yaw, center.pitch, bounds.clampZoom(center.zoom + ZOOM_STEP)));
    }
}
