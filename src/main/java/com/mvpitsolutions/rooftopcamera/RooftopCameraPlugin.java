package com.mvpitsolutions.rooftopcamera;

import com.google.inject.Provides;
import java.awt.AWTEvent;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Tile;
import net.runelite.api.TileObject;
import net.runelite.api.VarClientInt;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.DecorativeObjectDespawned;
import net.runelite.api.events.DecorativeObjectSpawned;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.GameObjectDespawned;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GroundObjectDespawned;
import net.runelite.api.events.GroundObjectSpawned;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.WallObjectDespawned;
import net.runelite.api.events.WallObjectSpawned;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(name = "Rooftop Camera Planner", description = "Learns low-movement camera layouts for rooftop Agility", tags = {"agility", "rooftop", "camera", "optimizer"})
public class RooftopCameraPlugin extends Plugin
{
    private static final Logger log = LoggerFactory.getLogger(RooftopCameraPlugin.class);
    @Inject private Client client;
    @Inject private OverlayManager overlayManager;
    @Inject private ConfigManager configManager;
    @Inject private RooftopCameraConfig config;
    @Inject private RooftopCameraOverlay cameraOverlay;
    @Inject private RooftopSceneOverlay sceneOverlay;

    private final Map<TileObject, Integer> tracked = new ConcurrentHashMap<>();
    private final LapOptimizer lapOptimizer = new LapOptimizer();
    private final CameraSearchPlanner searchPlanner = new CameraSearchPlanner();
    private final CameraReachabilityTracker reachabilityTracker = new CameraReachabilityTracker();
    private final AutomaticCameraShiftDetector automaticCameraShiftDetector =
        new AutomaticCameraShiftDetector();
    private final CameraSettleTracker cameraSettleTracker = new CameraSettleTracker();
    private RooftopCourse course;
    private TravelProfile bestTravelProfile;
    private ScreenMarkerLayout bestMarkerLayout;
    private SearchHistory searchHistory = new SearchHistory();
    private CameraBounds cameraBounds = new CameraBounds();
    private CameraTarget activeSearchTarget;
    private double currentScore;
    private int lastClickedObstacle = -1;
    private int visibleObstacleCount;
    private int unusableViewTicks;
    private int ticksSinceScan;
    private String calibrationNote;
    private boolean resizedViewport;
    private String lastMarkerRenderState;
    private volatile CameraGuidanceState guidanceSnapshot;
    private int calibrationTargetSamples = CameraSearchPlanner.INITIAL_VALID_LAPS;
    private SceneProjectionFrame calibrationProjection;
    private final AtomicBoolean wheelInputPending = new AtomicBoolean();
    private final AtomicBoolean cameraDragPending = new AtomicBoolean();
    private final AWTEventListener cameraInputObserver = event ->
    {
        if (event instanceof MouseWheelEvent && course != null)
        {
            MouseWheelEvent wheel = (MouseWheelEvent) event;
            reachabilityTracker.zoomInput(wheel.getWheelRotation());
            wheelInputPending.set(true);
        }
        else if (event instanceof MouseEvent && event.getID() == MouseEvent.MOUSE_DRAGGED && course != null)
        {
            MouseEvent mouse = (MouseEvent) event;
            if ((mouse.getModifiersEx() & (MouseEvent.BUTTON2_DOWN_MASK | MouseEvent.BUTTON3_DOWN_MASK)) != 0)
            {
                cameraDragPending.set(true);
            }
        }
    };

    @Provides
    RooftopCameraConfig provideConfig(ConfigManager manager)
    {
        return manager.getConfig(RooftopCameraConfig.class);
    }

    @Override
    protected void startUp()
    {
        overlayManager.add(cameraOverlay);
        overlayManager.add(sceneOverlay);
        Toolkit.getDefaultToolkit().addAWTEventListener(cameraInputObserver,
            AWTEvent.MOUSE_WHEEL_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK);
    }

    @Override
    protected void shutDown()
    {
        overlayManager.remove(cameraOverlay);
        overlayManager.remove(sceneOverlay);
        Toolkit.getDefaultToolkit().removeAWTEventListener(cameraInputObserver);
        reset();
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        RooftopCourse detected = detectCourse();
        if (detected != course || (detected != null && client.isResized() != resizedViewport))
        {
            course = detected;
            resizedViewport = client.isResized();
            guidanceSnapshot = null;
            tracked.clear();
            lastClickedObstacle = -1;
            unusableViewTicks = 0;
            lapOptimizer.reset(course == null ? 0 : course.routeSize());
            bestTravelProfile = course == null ? null : TravelProfile.parse(
                configManager.getConfiguration(RooftopCameraConfig.GROUP, travelProfileKey(course)));
            bestMarkerLayout = course == null ? null : ScreenMarkerLayout.parse(
                configManager.getConfiguration(RooftopCameraConfig.GROUP, markerLayoutKey(course)));
            searchHistory = course == null ? new SearchHistory() : SearchHistory.parse(
                configManager.getConfiguration(RooftopCameraConfig.GROUP, searchHistoryKey(course)));
            activeSearchTarget = null;
            calibrationTargetSamples = CameraSearchPlanner.INITIAL_VALID_LAPS;
            calibrationNote = null;
            cameraBounds = CameraBounds.parse(configManager.getConfiguration(
                RooftopCameraConfig.GROUP, cameraBoundsKey()));
            reachabilityTracker.reset();
            automaticCameraShiftDetector.reset();
            cameraSettleTracker.reset();
            calibrationProjection = null;
            bootstrapLegacyProfile();
            applyBestCandidate();
            if (bestMarkerLayout != null && !bestMarkerLayout.releaseValidated)
            {
                calibrationNote = "SAVED MARKERS PAUSED - VERIFY ONE FULL LAP";
            }
            scanScene();
        }
        if (course == null)
        {
            if (config.resetCourseCalibration())
            {
                configManager.setConfiguration(RooftopCameraConfig.GROUP, "resetCourseCalibration", false);
            }
            currentScore = 0;
            visibleObstacleCount = 0;
            lastMarkerRenderState = null;
            return;
        }

        if (config.resetCourseCalibration())
        {
            configManager.setConfiguration(RooftopCameraConfig.GROUP, "resetCourseCalibration", false);
            clearCourseCalibration();
        }

        if (config.refineCamera() && !lapOptimizer.isActive())
        {
            if (config.autoLearn())
            {
                calibrationTargetSamples = Math.max(CameraSearchPlanner.INITIAL_VALID_LAPS, searchHistory.totalSamples() + 2);
                activeSearchTarget = null;
                calibrationNote = "REFINE MODE: TWO NEW LAPS";
            }
            else
            {
                calibrationNote = "ENABLE LEARN BETTER LAYOUTS TO REFINE";
            }
            configManager.setConfiguration(RooftopCameraConfig.GROUP, "refineCamera", false);
        }

        if (config.skipCameraView() && !lapOptimizer.isActive())
        {
            configManager.setConfiguration(RooftopCameraConfig.GROUP, "skipCameraView", false);
            CameraTarget experiment = searchHistory.totalSamples() == 0 ? null : getSearchTarget();
            if (experiment != null && !requiresLiveMarkerVerification())
            {
                rejectCameraTarget(experiment);
                calibrationNote = "SUGGESTED VIEW SKIPPED";
            }
        }

        logMarkerRenderState();

        if (tracked.isEmpty() && ++ticksSinceScan >= 3)
        {
            ticksSinceScan = 0;
            scanScene();
        }

        List<Rectangle> boxes = orderedVisibleClickboxes();
        visibleObstacleCount = boxes.size();
        currentScore = LayoutScorer.score(boxes, client.getViewportWidth(), client.getViewportHeight());
        rejectVisuallyUselessSearchView();
        if (cameraSettleTracker.observe(client.getCameraYaw(), client.getCameraPitch(),
            currentCameraZoom()))
        {
            calibrationNote = null;
        }
    }

    @Subscribe
    public void onClientTick(ClientTick event)
    {
        guidanceSnapshot = computeCameraGuidanceState();
        boolean wheelAdjusted = wheelInputPending.getAndSet(false);
        boolean dragAdjusted = cameraDragPending.getAndSet(false);
        if (wheelAdjusted || dragAdjusted)
        {
            cameraSettleTracker.begin(client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom());
            lapOptimizer.cameraAdjusted();
        }
        if (dragAdjusted)
        {
            reachabilityTracker.cameraDrag(client.getCameraYawTarget());
        }
        CameraTarget observedTarget = course == null ? null : getSearchTarget();
        if (course != null && observedTarget != null && automaticCameraShiftDetector.observe(
            client.getCameraYawTarget(), client.getCameraPitchTarget(), currentCameraZoom(),
            wheelAdjusted || dragAdjusted, lapOptimizer.isActive()))
        {
            calibrationNote = "GAME MOVED CAMERA - LAP NOT SCORED";
        }
        boolean boundsChanged = course != null && reachabilityTracker.observe(observedTarget,
            client.getCameraYawTarget(), client.getCameraPitchTarget(), currentCameraZoom(), cameraBounds);
        boolean targetUnreachable = course != null && reachabilityTracker.consumeTargetUnreachable();
        if (boundsChanged)
        {
            persistCameraBounds();
            if (!lapOptimizer.isActive())
            {
                activeSearchTarget = null;
            }
        }
        if (targetUnreachable && observedTarget != null && !lapOptimizer.isActive())
        {
            rejectCameraTarget(observedTarget);
        }
        if (course == null || !lapOptimizer.isActive())
        {
            return;
        }
        if (!lapViewportUnchanged())
        {
            return;
        }
        lapOptimizer.observeCamera(client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom());
        net.runelite.api.Point point = client.getMouseCanvasPosition();
        if (point == null || point.getX() < 0 || point.getY() < 0
            || point.getX() >= client.getCanvasWidth() || point.getY() >= client.getCanvasHeight())
        {
            lapOptimizer.pauseMouseSampling();
            return;
        }
        lapOptimizer.sampleMouse(point.getX(), point.getY(), client.getCameraYaw(),
            client.getCameraPitch(), currentCameraZoom());
    }

    @Subscribe
    public void onMenuOptionClicked(MenuOptionClicked event)
    {
        if (course != null && course.contains(event.getId()) && isObstacleAction(event.getMenuAction()))
        {
            int obstacleIndex = course.indexOf(event.getId());
            lastClickedObstacle = event.getId();
            if (obstacleIndex == 0) calibrationProjection = SceneProjectionFrame.capture(client);
            else if (lapOptimizer.isActive() && !lapViewportUnchanged()) return;
            if (obstacleIndex == 0 && bestMarkerLayout != null)
            {
                cameraSettleTracker.begin(client.getCameraYaw(), client.getCameraPitch(),
                    currentCameraZoom());
                calibrationNote = "CAMERA SETTLING - MARKERS PAUSED";
            }
            net.runelite.api.Point point = client.getMouseCanvasPosition();
            if (point != null)
            {
                CameraTarget target = alignmentTarget();
                LapOptimizer.CompletedLap lap = lapOptimizer.obstacleClicked(obstacleIndex,
                    point.getX(), point.getY(), client.getCameraYaw(),
                    client.getCameraPitch(), currentCameraZoom(),
                    clickboxFor(event.getId(), point.getX(), point.getY()), calibrationCameraAccepted(
                        target, client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom()));
                if (lap != null && config.autoLearn())
                {
                    learnFrom(lap);
                }
            }
        }
        else if (course != null)
        {
            // Ground items such as Marks of Grace are useful actions, but not route transitions.
            lapOptimizer.pauseMouseSampling();
        }
    }

    static boolean isObstacleAction(net.runelite.api.MenuAction action)
    {
        return action == net.runelite.api.MenuAction.GAME_OBJECT_FIRST_OPTION
            || action == net.runelite.api.MenuAction.GAME_OBJECT_SECOND_OPTION
            || action == net.runelite.api.MenuAction.GAME_OBJECT_THIRD_OPTION
            || action == net.runelite.api.MenuAction.GAME_OBJECT_FOURTH_OPTION
            || action == net.runelite.api.MenuAction.GAME_OBJECT_FIFTH_OPTION;
    }

    @Subscribe public void onGameObjectSpawned(GameObjectSpawned event) { onTileObject(null, event.getGameObject()); }
    @Subscribe public void onGameObjectDespawned(GameObjectDespawned event) { onTileObject(event.getGameObject(), null); }
    @Subscribe public void onWallObjectSpawned(WallObjectSpawned event) { onTileObject(null, event.getWallObject()); }
    @Subscribe public void onWallObjectDespawned(WallObjectDespawned event) { onTileObject(event.getWallObject(), null); }
    @Subscribe public void onDecorativeObjectSpawned(DecorativeObjectSpawned event) { onTileObject(null, event.getDecorativeObject()); }
    @Subscribe public void onDecorativeObjectDespawned(DecorativeObjectDespawned event) { onTileObject(event.getDecorativeObject(), null); }
    @Subscribe public void onGroundObjectSpawned(GroundObjectSpawned event) { onTileObject(null, event.getGroundObject()); }
    @Subscribe public void onGroundObjectDespawned(GroundObjectDespawned event) { onTileObject(event.getGroundObject(), null); }

    @Subscribe
    public void onGameStateChanged(GameStateChanged event)
    {
        if (event.getGameState() == GameState.LOADING || event.getGameState() == GameState.LOGIN_SCREEN)
        {
            tracked.clear();
        }
    }

    RooftopCourse getCourse() { return course; }
    TravelProfile getBestTravelProfile() { return bestTravelProfile; }
    LapOptimizer getLapOptimizer() { return lapOptimizer; }
    double getCurrentScore() { return currentScore; }
    Map<TileObject, Integer> getTracked() { return tracked; }
    int getVisibleObstacleCount() { return visibleObstacleCount; }
    int getTrackedObstacleCount() { return tracked.size(); }
    String getCalibrationNote() { return calibrationNote; }
    List<Rectangle> getScaledBestMarkers()
    {
        if (cameraSettleTracker.isPending()) return Collections.emptyList();
        if (!markersAvailable(searchPlanner.isComplete(searchHistory, calibrationTargetSamples),
            bestMarkerLayout, getCameraGuidanceState()))
        {
            return Collections.emptyList();
        }
        if (!cameraAligned(client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom(), bestTravelProfile))
        {
            return Collections.emptyList();
        }
        SceneProjectionFrame frame = SceneProjectionFrame.capture(client);
        int next = getNextObstacleNumber() - 1;
        if (!frame.valid() || next < 0 || next >= bestMarkerLayout.markers.size()) return Collections.emptyList();

        List<Rectangle> saved = config != null && config.showFutureMarkers()
            ? bestMarkerLayout.projectedTo(frame) : Collections.nCopies(bestMarkerLayout.markers.size(), null);
        List<Rectangle> markers = new ArrayList<>(saved);
        // A future position is only a preview. The active step must never point
        // to a cached position when the current obstacle has no live clickbox.
        markers.set(next, currentSafeMarker(next, frame));
        return markers;
    }

    private boolean lapViewportUnchanged()
    {
        if (calibrationProjection == null || calibrationProjection.sameGeometry(SceneProjectionFrame.capture(client)))
        {
            return true;
        }
        lapOptimizer.cameraTargetRejected();
        calibrationNote = "LAP SKIPPED: VIEWPORT CHANGED";
        return false;
    }

    private void clearCourseCalibration()
    {
        configManager.unsetConfiguration(RooftopCameraConfig.GROUP, travelProfileKey(course));
        configManager.unsetConfiguration(RooftopCameraConfig.GROUP, markerLayoutKey(course));
        configManager.unsetConfiguration(RooftopCameraConfig.GROUP, searchHistoryKey(course));
        bestTravelProfile = null;
        bestMarkerLayout = null;
        searchHistory = new SearchHistory();
        activeSearchTarget = null;
        guidanceSnapshot = null;
        calibrationProjection = null;
        calibrationTargetSamples = CameraSearchPlanner.INITIAL_VALID_LAPS;
        lastClickedObstacle = -1;
        unusableViewTicks = 0;
        lapOptimizer.reset(course.routeSize());
        reachabilityTracker.reset();
        automaticCameraShiftDetector.reset();
        cameraSettleTracker.reset();
        calibrationNote = "COURSE RESET - START A LAP";
    }

    private void logMarkerRenderState()
    {
        boolean complete = searchPlanner.isComplete(searchHistory, calibrationTargetSamples);
        CameraGuidanceState guidance = getCameraGuidanceState();
        String state;
        if (!complete)
        {
            state = "blocked:calibration " + searchHistory.totalSamples() + "/" + calibrationTargetSamples;
        }
        else if (bestMarkerLayout == null)
        {
            state = "blocked:no-layout";
        }
        else if (!bestMarkerLayout.verifiedInnerRectangles)
        {
            state = "blocked:unverified-layout count=" + bestMarkerLayout.markers.size();
        }
        else if (bestTravelProfile == null || guidance == null)
        {
            state = "blocked:no-profile layout=" + bestMarkerLayout.markers.size();
        }
        else if (guidance.calibration || !guidance.isAligned())
        {
            state = "blocked:camera delta=" + guidance.yawDelta + "/" + guidance.pitchDelta + "/"
                + guidance.zoomDelta + " target=" + bestTravelProfile.yaw + "/" + bestTravelProfile.pitch
                + "/" + bestTravelProfile.zoom;
        }
        else
        {
            state = "active:layout=" + bestMarkerLayout.markers.size() + " delta=" + guidance.yawDelta + "/"
                + guidance.pitchDelta + "/" + guidance.zoomDelta;
        }
        if (!state.equals(lastMarkerRenderState))
        {
            log.info("Rooftop screen markers {}", state);
            lastMarkerRenderState = state;
        }
    }

    static List<Rectangle> mergeLiveMarkers(List<Rectangle> saved, Map<Integer, Rectangle> live)
    {
        List<Rectangle> merged = new ArrayList<>(saved);
        for (Map.Entry<Integer, Rectangle> entry : live.entrySet())
        {
            int index = entry.getKey();
            // A live projection is authoritative after rooftop camera shifts.
            // Saved coordinates are only a fallback for an obstacle that is not
            // currently projectable by the client.
            if (index >= 0 && index < merged.size() && entry.getValue() != null)
            {
                merged.set(index, new Rectangle(entry.getValue()));
            }
        }
        return merged;
    }

    static boolean markersAvailable(boolean calibrationComplete, ScreenMarkerLayout layout,
        TravelProfile profile, int yaw, int pitch, int zoom)
    {
        CameraGuidanceState guidance = profile == null ? null : new CameraGuidanceState(
            CameraTarget.yawDelta(yaw, profile.yaw), profile.pitch - pitch, profile.zoom - zoom, false, 0);
        return markersAvailable(calibrationComplete, layout, guidance);
    }

    static boolean markersAvailable(boolean calibrationComplete, ScreenMarkerLayout layout,
        CameraGuidanceState guidance)
    {
        return calibrationComplete && layout != null && layout.verifiedInnerRectangles
            && layout.releaseValidated && guidance != null && !guidance.calibration && guidance.isAligned();
    }

    static boolean cameraAligned(int yaw, int pitch, int zoom, TravelProfile profile)
    {
        return profile != null && new CameraTarget(profile.yaw, profile.pitch, profile.zoom).matches(yaw, pitch, zoom);
    }

    static boolean cameraAligned(int yaw, int pitch, int zoom, CameraTarget target)
    {
        return target != null && target.matches(yaw, pitch, zoom);
    }
    /** A first clean lap establishes the baseline instead of requiring a target that does not exist yet. */
    static boolean calibrationCameraAccepted(CameraTarget target, int yaw, int pitch, int zoom)
    {
        return target == null || cameraAligned(yaw, pitch, zoom, target);
    }

    int getTestedCameraCount() { return searchHistory.testedCount(); }
    int getValidCalibrationLaps() { return Math.min(searchHistory.totalSamples(), calibrationTargetSamples); }
    CameraTarget getSearchTarget()
    {
        if (course == null) return null;
        // The game can still settle or reposition the camera while a course loads.
        // Do not freeze a target from that transient frame; the first click locks
        // the player's actual usable starting view as the baseline experiment.
        if (shouldFollowLiveCameraForBaseline(searchHistory.totalSamples(), lapOptimizer.isActive()))
        {
            activeSearchTarget = currentCameraTarget();
            return activeSearchTarget;
        }
        if (requiresLiveMarkerVerification())
        {
            return bestTravelProfile == null ? null
                : new CameraTarget(bestTravelProfile.yaw, bestTravelProfile.pitch, bestTravelProfile.zoom);
        }
        if (activeSearchTarget == null)
        {
            activeSearchTarget = searchPlanner.nextTarget(
                searchHistory, searchHistory.bestOperational(), currentCameraTarget(), cameraBounds,
                calibrationTargetSamples);
        }
        return activeSearchTarget;
    }

    static boolean shouldFollowLiveCameraForBaseline(int completedSamples, boolean lapActive)
    {
        return completedSamples == 0 && !lapActive;
    }
    int getSearchTargetSamples()
    {
        CameraTarget target = getSearchTarget();
        CameraCandidateStats candidate = target == null ? null : searchHistory.get(target);
        return candidate == null ? 0 : candidate.samples;
    }
    int getNextObstacleId() { return course == null ? -1 : course.nextAfter(lastClickedObstacle); }
    int getNextObstacleNumber()
    {
        int next = getNextObstacleId();
        return course == null || next < 0 ? -1 : course.indexOf(next) + 1;
    }

    String cameraGuidance()
    {
        CameraTarget target = getSearchTarget();
        if (target == null)
        {
            if (bestTravelProfile == null) return "Complete a lap to begin calibration";
            CameraTarget best = new CameraTarget(bestTravelProfile.yaw, bestTravelProfile.pitch, bestTravelProfile.zoom);
            return cameraAligned(client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom(),
                bestTravelProfile) ? "Optimized camera locked - markers active" : directionsTo(best);
        }
        if (alignedTo(target))
        {
            return "Calibration lap " + (getValidCalibrationLaps() + 1) + " / "
                + calibrationTargetSamples + " - hold camera";
        }
        return directionsTo(target);
    }

    CameraGuidanceState getCameraGuidanceState()
    {
        CameraGuidanceState snapshot = guidanceSnapshot;
        return snapshot == null ? computeCameraGuidanceState() : snapshot;
    }

    private CameraGuidanceState computeCameraGuidanceState()
    {
        CameraTarget target = getSearchTarget();
        boolean calibration = target != null;
        if (target == null && bestTravelProfile != null)
        {
            target = new CameraTarget(bestTravelProfile.yaw, bestTravelProfile.pitch, bestTravelProfile.zoom);
        }
        if (target == null) return null;
        return new CameraGuidanceState(
            CameraTarget.yawDelta(client.getCameraYaw(), target.yaw),
            target.pitch - client.getCameraPitch(),
            target.zoom - currentCameraZoom(), calibration, getValidCalibrationLaps(), calibrationTargetSamples,
            client.getCameraYaw(), target.yaw, lapOptimizer.isActive());
    }

    private boolean alignedTo(CameraTarget target)
    {
        return cameraAligned(client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom(), target);
    }

    private CameraTarget alignmentTarget()
    {
        return effectiveAlignmentTarget(getSearchTarget(), bestTravelProfile);
    }

    static CameraTarget effectiveAlignmentTarget(CameraTarget searchTarget, TravelProfile bestProfile)
    {
        if (searchTarget != null || bestProfile == null)
        {
            return searchTarget;
        }
        return new CameraTarget(bestProfile.yaw, bestProfile.pitch, bestProfile.zoom);
    }

    private String directionsTo(CameraTarget target)
    {
        CameraGuidanceState state = new CameraGuidanceState(CameraTarget.yawDelta(client.getCameraYaw(), target.yaw),
            target.pitch - client.getCameraPitch(), target.zoom - currentCameraZoom(), false, 0);
        return state.turnLabel() + " | " + state.tiltLabel() + " | " + state.zoomLabel();
    }

    String nextExperiment()
    {
        CameraTarget target = getSearchTarget();
        return target == null ? "Search complete"
            : "Y " + target.yaw + "  P " + target.pitch + "  Z " + target.zoom;
    }

    private RooftopCourse detectCourse()
    {
        if (client.getLocalPlayer() == null)
        {
            return null;
        }
        WorldPoint point = WorldPoint.fromLocalInstance(client, client.getLocalPlayer().getLocalLocation());
        return RooftopCourse.forRegion(point.getRegionID());
    }

    private void onTileObject(TileObject oldObject, TileObject newObject)
    {
        updateTracked(tracked, oldObject, newObject, TileObject::getId,
            course == null ? id -> false : course::contains,
            course == null ? id -> -1 : course::indexOf);
    }

    static <T> void updateTracked(Map<T, Integer> objects, T oldObject, T newObject,
        ToIntFunction<T> idReader, IntPredicate acceptedId, IntUnaryOperator routeIndex)
    {
        if (oldObject != null)
        {
            objects.remove(oldObject);
        }
        if (newObject != null)
        {
            int id = idReader.applyAsInt(newObject);
            if (acceptedId.test(id))
            {
                objects.put(newObject, routeIndex.applyAsInt(id));
            }
        }
    }

    private void scanScene()
    {
        if (course == null || client.getTopLevelWorldView() == null)
        {
            return;
        }
        Tile[][][] tiles = client.getTopLevelWorldView().getScene().getTiles();
        for (Tile[][] plane : tiles)
        {
            for (Tile[] column : plane)
            {
                for (Tile tile : column)
                {
                    if (tile == null)
                    {
                        continue;
                    }
                    onTileObject(null, tile.getWallObject());
                    onTileObject(null, tile.getDecorativeObject());
                    onTileObject(null, tile.getGroundObject());
                    for (TileObject object : tile.getGameObjects())
                    {
                        onTileObject(null, object);
                    }
                }
            }
        }
    }

    private List<Rectangle> orderedVisibleClickboxes()
    {
        List<Map.Entry<TileObject, Integer>> entries = new ArrayList<>(tracked.entrySet());
        entries.sort(Comparator.comparingInt(Map.Entry::getValue));
        List<Rectangle> boxes = new ArrayList<>();
        for (Map.Entry<TileObject, Integer> entry : entries)
        {
            if (!isOnCurrentPlane(entry.getKey())) continue;
            Shape clickbox = entry.getKey().getClickbox();
            if (clickbox != null && !clickbox.getBounds().isEmpty())
            {
                boxes.add(clickbox.getBounds());
            }
        }
        return boxes;
    }

    private Rectangle currentSafeMarker(int step, SceneProjectionFrame frame)
    {
        Rectangle largest = null;
        for (Map.Entry<TileObject, Integer> entry : tracked.entrySet())
        {
            if (entry.getValue() != step || !isOnCurrentPlane(entry.getKey())) continue;
            Rectangle marker = safeInViewport(entry.getKey().getClickbox(), frame);
            if (marker != null && (largest == null || marker.width * marker.height > largest.width * largest.height))
            {
                largest = marker;
            }
        }
        return largest;
    }

    boolean isOnCurrentPlane(TileObject object)
    {
        return object.getPlane() == client.getPlane();
    }

    private static Rectangle safeInViewport(Shape shape, SceneProjectionFrame frame)
    {
        if (shape == null || !frame.valid() || !shape.intersects(frame.viewport())) return null;
        java.awt.geom.Area visible = new java.awt.geom.Area(shape);
        visible.intersect(new java.awt.geom.Area(frame.viewport()));
        return ClickboxNormalizer.largestSafeRectangle(visible, frame.canvasWidth, frame.canvasHeight);
    }

    private Rectangle clickboxFor(int objectId, int mouseX, int mouseY)
    {
        List<Rectangle> candidates = new ArrayList<>();
        SceneProjectionFrame frame = SceneProjectionFrame.capture(client);
        for (TileObject object : tracked.keySet())
        {
            if (object.getId() != objectId || !isOnCurrentPlane(object)) continue;
            Rectangle safe = safeInViewport(object.getClickbox(), frame);
            if (safe != null)
            {
                candidates.add(safe);
            }
        }
        return ClickboxNormalizer.nearest(new Rectangle(mouseX, mouseY, 1, 1), candidates);
    }

    private void learnFrom(LapOptimizer.CompletedLap lap)
    {
        boolean searchComplete = searchPlanner.isComplete(searchHistory, calibrationTargetSamples);
        CameraTarget requested = searchComplete ? alignmentTarget() : getSearchTarget();
        if (!lap.stableCamera || Double.isNaN(lap.markerTravel)
            || !calibrationCameraAccepted(requested, lap.yaw, lap.pitch, lap.zoom))
        {
            calibrationNote = !lap.stableCamera ? "LAST LAP SKIPPED: CAMERA SHIFTED"
                : Double.isNaN(lap.markerTravel) ? "LAST LAP SKIPPED: MARKER DATA"
                : "LAST LAP SKIPPED: CAMERA MISALIGNED";
            log.info("Calibration lap skipped for {}: stable={}, markerTravel={}, requested={}, actual={}/{}/{}",
                course, lap.stableCamera, lap.markerTravel,
                requested == null ? "none" : requested.key(), lap.yaw, lap.pitch, lap.zoom);
            return;
        }
        calibrationNote = null;
        CameraTarget measured = searchHistory.measurementTarget(lap.yaw, lap.pitch, lap.zoom);
        int yaw = measured.yaw;
        int pitch = measured.pitch;
        int zoom = measured.zoom;
        if (calibrationProjection == null || !calibrationProjection.valid() || !lapViewportUnchanged())
        {
            calibrationNote = "LAP SKIPPED: VIEWPORT CHANGED";
            return;
        }
        ScreenMarkerLayout layout = new ScreenMarkerLayout(calibrationProjection, lap.markers);
        if (!CameraCandidateStats.usableLayout(layout))
        {
            calibrationNote = "LAST LAP SKIPPED: TARGET TOO SMALL";
            if (!searchComplete && requested != null && searchHistory.totalSamples() > 0)
            {
                CameraCandidateStats attempt = searchHistory.getOrCreate(requested.yaw, requested.pitch, requested.zoom);
                attempt.reject();
                if (attempt.isRejected()) rejectCameraTarget(requested);
            }
            return;
        }
        if (searchComplete)
        {
            if (requiresLiveMarkerVerification())
            {
                searchHistory.getOrCreate(yaw, pitch, zoom).add(lap, layout);
                configManager.setConfiguration(RooftopCameraConfig.GROUP, searchHistoryKey(course),
                    searchHistory.serialize());
                applyBestCandidate();
                calibrationNote = "LIVE MARKERS VERIFIED";
            }
            return;
        }
        searchHistory.getOrCreate(yaw, pitch, zoom).add(lap, layout);
        configManager.setConfiguration(RooftopCameraConfig.GROUP, searchHistoryKey(course), searchHistory.serialize());
        applyBestCandidate();
        activeSearchTarget = null;
    }

    private static int quantize(int value, int step)
    {
        return Math.round((float) value / step) * step;
    }

    private void rejectCameraTarget(CameraTarget target)
    {
        searchHistory.getOrCreate(target.yaw, target.pitch, target.zoom).rejectAsUnreachable();
        configManager.setConfiguration(RooftopCameraConfig.GROUP, searchHistoryKey(course),
            searchHistory.serialize());
        lapOptimizer.cameraTargetRejected();
        activeSearchTarget = null;
        reachabilityTracker.reset();
        automaticCameraShiftDetector.reset();
    }

    /** Reject a calibration view before a lap if it has hidden the route entirely. */
    private void rejectVisuallyUselessSearchView()
    {
        CameraTarget target = getSearchTarget();
        if (target == null || !shouldRejectVisuallyUselessView(
            lapOptimizer.isActive(), alignedTo(target), tracked.size(), visibleObstacleCount))
        {
            unusableViewTicks = 0;
            return;
        }
        if (++unusableViewTicks >= 3)
        {
            rejectCameraTarget(target);
            calibrationNote = "VIEW REJECTED: COURSE HIDDEN";
            unusableViewTicks = 0;
        }
    }

    static boolean shouldRejectVisuallyUselessView(boolean lapActive, boolean targetAligned,
        int trackedObstacles, int visibleObstacles)
    {
        return !lapActive && targetAligned && trackedObstacles >= 3 && visibleObstacles == 0;
    }

    private CameraTarget currentCameraTarget()
    {
        return canonicalCameraTarget(client.getCameraYaw(), client.getCameraPitch(), currentCameraZoom());
    }

    static CameraTarget canonicalCameraTarget(int yaw, int pitch, int zoom)
    {
        return new CameraTarget(quantize(yaw, 16),
            quantize(pitch, 8), quantize(zoom, 16));
    }

    private int currentCameraZoom()
    {
        return client.getVarcIntValue(client.isResized()
            ? VarClientInt.CAMERA_ZOOM_RESIZABLE_VIEWPORT : VarClientInt.CAMERA_ZOOM_FIXED_VIEWPORT);
    }

    private void bootstrapLegacyProfile()
    {
        if (bestTravelProfile == null || searchHistory.best() != null) return;
        CameraCandidateStats candidate = searchHistory.getOrCreate(bestTravelProfile.yaw,
            bestTravelProfile.pitch, bestTravelProfile.zoom);
        candidate.samples = Math.max(2, bestTravelProfile.samples);
        candidate.overlapTotal = bestTravelProfile.overlappingTransitions * candidate.samples;
        candidate.overlapAreaTotal = bestTravelProfile.overlapArea * candidate.samples;
        candidate.gapTotal = bestTravelProfile.markerGap * candidate.samples;
        candidate.centerTotal = bestTravelProfile.markerTravel * candidate.samples;
        candidate.mouseTotal = bestTravelProfile.observedMouseTravel * candidate.samples;
        candidate.representativeLayout = bestMarkerLayout;
        configManager.setConfiguration(RooftopCameraConfig.GROUP, searchHistoryKey(course), searchHistory.serialize());
    }

    private void applyBestCandidate()
    {
        CameraCandidateStats best = searchHistory.bestOperational();
        if (best == null) return;
        bestTravelProfile = new TravelProfile(best.yaw, best.pitch, best.zoom, best.averageCenter(),
            best.averageGap(), best.averageOverlap(), best.averageOverlapArea(), best.averageMouse(), best.samples);
        bestMarkerLayout = best.representativeLayout;
        configManager.setConfiguration(RooftopCameraConfig.GROUP, travelProfileKey(course), bestTravelProfile.serialize());
        if (bestMarkerLayout != null)
        {
            configManager.setConfiguration(RooftopCameraConfig.GROUP, markerLayoutKey(course), bestMarkerLayout.serialize());
        }
    }

    private boolean requiresLiveMarkerVerification()
    {
        return bestTravelProfile != null && (bestMarkerLayout == null || !bestMarkerLayout.releaseValidated
            || bestMarkerLayout.projectionFrame == null);
    }

    private String travelProfileKey(RooftopCourse course)
    {
        return "travelProfile." + course.name().toLowerCase(java.util.Locale.ROOT) + cameraModeSuffix();
    }

    private String markerLayoutKey(RooftopCourse course)
    {
        return "markerLayout." + course.name().toLowerCase(java.util.Locale.ROOT) + cameraModeSuffix();
    }

    private String searchHistoryKey(RooftopCourse course)
    {
        return "searchHistory." + course.name().toLowerCase(java.util.Locale.ROOT) + cameraModeSuffix();
    }

    private String cameraModeSuffix()
    {
        return resizedViewport ? ".jau14.resizable" : ".jau14.fixed";
    }

    private String cameraBoundsKey()
    {
        return "cameraBounds" + cameraModeSuffix();
    }

    private void persistCameraBounds()
    {
        configManager.setConfiguration(RooftopCameraConfig.GROUP, cameraBoundsKey(), cameraBounds.serialize());
    }

    private void reset()
    {
        tracked.clear();
        course = null;
        guidanceSnapshot = null;
        bestTravelProfile = null;
        bestMarkerLayout = null;
        lapOptimizer.reset(0);
        searchHistory = new SearchHistory();
        activeSearchTarget = null;
        cameraBounds = new CameraBounds();
        cameraSettleTracker.reset();
        calibrationProjection = null;
        currentScore = 0;
        lastClickedObstacle = -1;
        visibleObstacleCount = 0;
        ticksSinceScan = 0;
        calibrationNote = null;
        wheelInputPending.set(false);
        cameraDragPending.set(false);
        reachabilityTracker.reset();
        automaticCameraShiftDetector.reset();
    }
}
