package com.vistra.app.pano

import android.graphics.Bitmap

/** Android wrapper around [StitchCore]. */
object Stitcher {
    class Shot(val bmp: Bitmap, val r: FloatArray)

    fun stitch(
        shots: List<Shot>, hFovDeg: Float, vFovDeg: Float, yaw0: Float,
        outW: Int, outH: Int, progress: (Float) -> Unit,
    ): Bitmap {
        val frames = shots.map { s ->
            val px = IntArray(s.bmp.width * s.bmp.height)
            s.bmp.getPixels(px, 0, s.bmp.width, 0, 0, s.bmp.width, s.bmp.height)
            Frame(s.bmp.width, s.bmp.height, px, s.r)
        }
        val res = StitchCore.stitch(frames, StitchOptions(hFovDeg, vFovDeg, yaw0, outW, outH), progress)
        return Bitmap.createBitmap(res.pixels, res.width, res.height, Bitmap.Config.ARGB_8888)
    }
}
