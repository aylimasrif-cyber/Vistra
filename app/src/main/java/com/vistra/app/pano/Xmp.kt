package com.vistra.app.pano

import java.io.ByteArrayOutputStream

/** Inserts Google Photo Sphere (GPano) XMP into a JPEG so viewers treat it as a 360 image. */
object Xmp {
    fun injectGPano(jpeg: ByteArray, w: Int, h: Int): ByteArray {
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return jpeg
        val xml = """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"
 GPano:ProjectionType="equirectangular" GPano:UsePanoramaViewer="True"
 GPano:FullPanoWidthPixels="$w" GPano:FullPanoHeightPixels="$h"
 GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h"
 GPano:CroppedAreaLeftPixels="0" GPano:CroppedAreaTopPixels="0"/>
</rdf:RDF></x:xmpmeta><?xpacket end="w"?>"""
        val header = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
        val payload = xml.toByteArray(Charsets.UTF_8)
        val len = 2 + header.size + payload.size
        if (len > 65535) return jpeg
        val out = ByteArrayOutputStream(jpeg.size + len + 4)
        out.write(jpeg, 0, 2)                         // SOI
        out.write(0xFF); out.write(0xE1)              // APP1
        out.write(len shr 8); out.write(len and 0xFF)
        out.write(header); out.write(payload)
        out.write(jpeg, 2, jpeg.size - 2)
        return out.toByteArray()
    }
}
