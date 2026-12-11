package com.mvpitsolutions.rooftopcamera;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
public class QuarterTurnRegressionTest
{
    @Test public void distinctQuarterHeadingsNeverAlign()
    {
        CameraTarget target = new CameraTarget(800, 1112, 512);
        for (int heading : new int[]{4896, 8992, 13088})
        {
            assertFalse("Camera heading " + heading + " must not align with 800",
                RooftopCameraPlugin.cameraAligned(heading, 1112, 512, target));
        }
    }
}
