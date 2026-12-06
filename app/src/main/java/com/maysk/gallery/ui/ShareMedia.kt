package com.maysk.gallery.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.maysk.gallery.data.MediaItem

/** Больше URI за раз Binder может не пропустить (TransactionTooLargeException). */
const val MAX_SHARE_ITEMS = 300

/** Общий MIME для набора: точный (image/jpeg), общий по типу (image или video) или любой. */
internal fun commonMime(list: List<MediaItem>): String {
    val exact = list.map { it.mime.lowercase() }.distinct()
    if (exact.size == 1 && !exact[0].endsWith("/*") && exact[0].contains('/')) return exact[0]
    val kinds = list.map { if (it.isVideo) "video" else "image" }.distinct()
    return if (kinds.size == 1) "${kinds[0]}/*" else "*/*"
}

/**
 * Android Sharesheet: ACTION_SEND для одного файла, ACTION_SEND_MULTIPLE для нескольких.
 * URI из MediaStore передаются с временным разрешением на чтение (ClipData + FLAG_GRANT_READ_URI_PERMISSION).
 */
fun shareMedia(ctx: Context, list: List<MediaItem>): Boolean {
    if (list.isEmpty()) return false
    if (list.size > MAX_SHARE_ITEMS) {
        Toast.makeText(ctx, "За один раз можно отправить до $MAX_SHARE_ITEMS файлов", Toast.LENGTH_LONG).show()
        return false
    }
    val uris = ArrayList<Uri>(list.map { it.uri })
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    send.type = commonMime(list)
    send.clipData = ClipData.newRawUri(null, uris[0]).apply {
        for (i in 1 until uris.size) addItem(ClipData.Item(uris[i]))
    }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        ctx.startActivity(Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Нет приложений, чтобы поделиться", Toast.LENGTH_SHORT).show()
        false
    } catch (e: RuntimeException) {
        // например, TransactionTooLargeException, завёрнутый в RuntimeException
        Toast.makeText(ctx, "Не удалось открыть меню «Поделиться»", Toast.LENGTH_SHORT).show()
        false
    }
}
