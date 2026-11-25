package com.example.xrimageviewer

import com.example.stereoviewer.Projection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageMetadataTest {
    private val full = """
        <rdf:Description xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"
            GPano:ProjectionType="equirectangular"
            GPano:FullPanoWidthPixels="2400" GPano:FullPanoHeightPixels="1200"
            GPano:CroppedAreaImageWidthPixels="2400" GPano:CroppedAreaImageHeightPixels="1200"
            GPano:CroppedAreaLeftPixels="0" GPano:CroppedAreaTopPixels="0"/>
    """.trimIndent()

    @Test fun recognizesOnlyFullEquirectangularGpano() {
        assertEquals(Projection.VR360, gpanoProjection(full))
        assertNull(gpanoProjection(full.replace("equirectangular", "fisheye")))
        assertNull(gpanoProjection(full.replace("CroppedAreaImageWidthPixels=\"2400\"", "CroppedAreaImageWidthPixels=\"1200\"")))
        assertNull(gpanoProjection(full.replace("CroppedAreaTopPixels=\"0\"", "CroppedAreaTopPixels=\"1\"")))
    }
}
