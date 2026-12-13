package com.stormvr.app.vrroom

import android.view.Surface

internal data class CameraImageGeometry(
    val width: Int, val height: Int, val rotation: Int,
    val fx: Float, val fy: Float, val cx: Float, val cy: Float
) {
    private val transpose get() = rotation == 90 || rotation == 270
    val orientedWidth get() = if (transpose) height else width
    val orientedHeight get() = if (transpose) width else height
    val orientedFx get() = if (transpose) fy else fx
    val orientedFy get() = if (transpose) fx else fy
    val orientedCx get() = when (rotation) {
        90 -> height - cy
        180 -> width - cx
        270 -> cy
        else -> cx
    }
    val orientedCy get() = when (rotation) {
        90 -> cx
        180 -> height - cy
        270 -> width - cx
        else -> cy
    }

    fun fill(job: HandTracker.Job) {
        job.rot = rotation
        job.fx = fx
        job.fy = fy
        job.cx = cx
        job.cy = cy
    }

    companion object {
        fun rotationForDisplay(sensorDegrees: Int, displayRotation: Int): Int {
            val displayDegrees = when (displayRotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            return (sensorDegrees - displayDegrees + 360) % 360
        }
    }
}
