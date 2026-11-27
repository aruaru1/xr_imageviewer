package com.example.xrimageviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareToSbsTest {
    @Test
    fun twoPhotosWithoutEditorOfferSbs() {
        assertEquals(ShareOffer.MAKE_SBS, ShareOffer.of(false, listOf("image/jpeg", "image/heic")))
    }

    @Test
    fun otherSharesWithoutEditorOpenInViewer() {
        assertEquals(ShareOffer.VIEW, ShareOffer.of(false, listOf("image/jpeg")))
        assertEquals(ShareOffer.VIEW, ShareOffer.of(false, listOf("image/jpeg", "video/mp4")))
        assertEquals(ShareOffer.VIEW, ShareOffer.of(false, listOf("image/jpeg", "image/png", "image/png")))
        assertEquals(ShareOffer.VIEW, ShareOffer.of(false, listOf("image/jpeg", null)))
    }

    @Test
    fun onePhotoWhileEditingOffersAnEye() {
        assertEquals(ShareOffer.USE_AS_EYE, ShareOffer.of(true, listOf("image/png")))
    }

    @Test
    fun twoPhotosWhileEditingOfferReplacingThePair() {
        assertEquals(ShareOffer.REPLACE_PAIR, ShareOffer.of(true, listOf("image/png", "image/jpeg")))
    }

    @Test
    fun videosOrManyItemsWhileEditingAskBeforeClosing() {
        assertEquals(ShareOffer.CLOSE_EDITOR_TO_VIEW, ShareOffer.of(true, listOf("video/mp4")))
        assertEquals(ShareOffer.CLOSE_EDITOR_TO_VIEW, ShareOffer.of(true, listOf("image/png", "image/png", "image/png")))
        assertEquals(ShareOffer.CLOSE_EDITOR_TO_VIEW, ShareOffer.of(true, emptyList()))
    }
}
