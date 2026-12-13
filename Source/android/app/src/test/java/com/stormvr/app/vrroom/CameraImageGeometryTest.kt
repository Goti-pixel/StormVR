package com.stormvr.app.vrroom

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraImageGeometryTest {
    @Test fun backCameraRotationForBothLandscapeOrientations() {
        assertEquals(0, CameraImageGeometry.rotationForDisplay(90, Surface.ROTATION_90))
        assertEquals(180, CameraImageGeometry.rotationForDisplay(90, Surface.ROTATION_270))
        assertEquals(180, CameraImageGeometry.rotationForDisplay(270, Surface.ROTATION_90))
        assertEquals(0, CameraImageGeometry.rotationForDisplay(270, Surface.ROTATION_270))
    }

    @Test fun rotationTransformsOffCenterIntrinsics() {
        val base = CameraImageGeometry(640, 480, 0, 440f, 450f, 310f, 230f)
        val ninety = base.copy(rotation = 90)
        assertEquals(480, ninety.orientedWidth)
        assertEquals(640, ninety.orientedHeight)
        assertEquals(450f, ninety.orientedFx, 0f)
        assertEquals(440f, ninety.orientedFy, 0f)
        assertEquals(250f, ninety.orientedCx, 0f)
        assertEquals(310f, ninety.orientedCy, 0f)
        assertEquals(330f, base.copy(rotation = 180).orientedCx, 0f)
        assertEquals(250f, base.copy(rotation = 180).orientedCy, 0f)
        assertEquals(230f, base.copy(rotation = 270).orientedCx, 0f)
        assertEquals(330f, base.copy(rotation = 270).orientedCy, 0f)
    }
}
