package com.example.xrimageviewer

/**
 * What to offer when photos are shared into the app. Sharing from Google Photos is the way to get cloud
 * photos on devices whose photo picker has no cloud media (for example XREAL Aura), so shared photos can
 * become SBS originals without a Google sign-in.
 */
internal enum class ShareOffer {
    /** Just open the shared items in the viewer (current behaviour). */
    VIEW,

    /** Editor closed, two photos: offer "SBS로 만들기" with the first as left and the second as right. */
    MAKE_SBS,

    /** Editor open, one photo: offer "왼쪽/오른쪽 사진으로 사용" or viewing it. */
    USE_AS_EYE,

    /** Editor open, two photos: offer replacing both originals or viewing them. */
    REPLACE_PAIR,

    /** Editor open and the share cannot become originals (videos or more than two items): ask before closing. */
    CLOSE_EDITOR_TO_VIEW;

    companion object {
        /** `mimeTypes` holds one entry per shared item; unknown types are null. */
        fun of(editorOpen: Boolean, mimeTypes: List<String?>): ShareOffer {
            val allPhotos = mimeTypes.isNotEmpty() && mimeTypes.all { it?.startsWith("image/") == true }
            return when {
                editorOpen && allPhotos && mimeTypes.size == 1 -> USE_AS_EYE
                editorOpen && allPhotos && mimeTypes.size == 2 -> REPLACE_PAIR
                editorOpen -> CLOSE_EDITOR_TO_VIEW
                allPhotos && mimeTypes.size == 2 -> MAKE_SBS
                else -> VIEW
            }
        }
    }
}
