package com.onde.music.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Size

/** Pochette d'un fichier audio : vignette MediaStore, sinon image intégrée (ID3). Appel bloquant. */
fun decodeArtwork(ctx: Context, uri: Uri, px: Int): Bitmap? {
    try {
        return ctx.contentResolver.loadThumbnail(uri, Size(px, px), null)
    } catch (_: Throwable) {
    }
    try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val bytes = r.embeddedPicture ?: return null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1
            while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
        } finally {
            r.release()
        }
    } catch (_: Throwable) {
    }
    return null
}
