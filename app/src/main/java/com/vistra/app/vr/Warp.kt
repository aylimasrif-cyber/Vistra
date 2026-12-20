package com.vistra.app.vr

import kotlin.math.tan

/** Pure maths for mixed-reality passthrough corrections (unit tested). */
object Warp {
    /**
     * Rotational time-warp: the camera frame was captured when the head pointed somewhere else than it does now.
     * [dYawRad]/[dPitchRad] = head rotation since the frame was captured (yaw to the right, pitch up are positive).
     * Writes the shift to add to the image centre, in eye-viewport NDC units, into [out].
     */
    fun shift(dYawRad: Float, dPitchRad: Float, tanH: Float, tanV: Float, sx: Float, sy: Float, flipX: Float, flipY: Float, out: FloatArray) {
        out[0] = -(tan(dYawRad) / tanH) * sx * flipX
        out[1] = -(tan(dPitchRad) / tanV) * sy * flipY
    }

    /**
     * Calibration scale so that the passthrough image has the real-world angular size.
     * [vImgDeg] vertical camera FOV of the displayed image, [lensVDeg] vertical FOV of the headset lens,
     * [contentAspect] image aspect, [viewAspect] eye viewport aspect.
     */
    fun trueScale(vImgDeg: Float, lensVDeg: Float, contentAspect: Float, viewAspect: Float): Float {
        val syReal = tan(Math.toRadians(vImgDeg / 2.0)).toFloat() / tan(Math.toRadians(lensVDeg / 2.0)).toFloat()
        val syCover = if (contentAspect > viewAspect) 1f else viewAspect / contentAspect
        return (syReal / syCover).coerceIn(0.3f, 2f)
    }
}
