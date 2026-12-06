package com.maysk.gallery.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.webkit.MimeTypeMap
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Секретный альбом. Файлы копируются в закрытую папку приложения
 * (недоступна галереям и файловым менеджерам), PIN хранится только в виде хэша.
 */
class SecretVault(private val context: Context) {

    private val prefs = context.getSharedPreferences("maysk_vault", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "secret").apply { mkdirs() }

    val hasPin: Boolean get() = prefs.contains(K_HASH)

    var biometric: Boolean
        get() = prefs.getBoolean(K_BIO, true)
        set(v) { prefs.edit().putBoolean(K_BIO, v).apply() }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(K_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(K_HASH, Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP))
            .putInt(K_FAILS, 0)
            .putLong(K_LOCK_UNTIL, 0L)
            .apply()
    }

    fun lockRemainingMs(): Long = (prefs.getLong(K_LOCK_UNTIL, 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    /** Проверка PIN. После 5 ошибок подряд вход блокируется на растущее время. */
    fun verify(pin: String): Boolean {
        if (lockRemainingMs() > 0) return false
        val salt = Base64.decode(prefs.getString(K_SALT, "") ?: "", Base64.NO_WRAP)
        val expected = Base64.decode(prefs.getString(K_HASH, "") ?: "", Base64.NO_WRAP)
        val ok = MessageDigest.isEqual(hash(pin, salt), expected)
        if (ok) {
            prefs.edit().putInt(K_FAILS, 0).putLong(K_LOCK_UNTIL, 0L).apply()
        } else {
            val fails = prefs.getInt(K_FAILS, 0) + 1
            val e = prefs.edit().putInt(K_FAILS, fails)
            if (fails >= 5) e.putLong(K_LOCK_UNTIL, System.currentTimeMillis() + 30_000L * (fails - 4))
            e.apply()
        }
        return ok
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 100_000, 256))
            .encoded

    // ---------- файлы ----------

    fun list(): List<MediaItem> =
        dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }
            .sortedByDescending { it.lastModified() }
            .map { f ->
                val display = f.name.substringAfter("__", f.name)
                val ext = display.substringAfterLast('.', "").lowercase()
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "image/*"
                val album = f.parentFile?.takeIf { it != dir }?.name ?: "Сейф"
                MediaItem(
                    id = f.absolutePath.hashCode().toLong() and 0x7fffffffL,
                    uri = Uri.fromFile(f),
                    isVideo = mime.startsWith("video"),
                    name = display,
                    mime = mime,
                    dateMillis = f.lastModified(),
                    bucket = album,
                    durationMs = 0L,
                    sizeBytes = f.length(),
                )
            }.toList()

    /** Копирует файл в сейф. Оригинал удаляет вызывающий код (нужно подтверждение системы). */
    fun hide(item: MediaItem): Boolean = hideFile(item) != null

    /**
     * Безопасное копирование в сейф: пишем во временный файл, проверяем размер,
     * затем атомарно переименовываем. При любой ошибке частичная копия удаляется,
     * а оригинал не трогается. Возвращает файл в сейфе или null.
     */
    fun hideFile(item: MediaItem): File? {
        val albumName = item.bucket.replace(Regex("[^\\p{L}\\p{N} _.-]"), "_").take(60).ifBlank { "Без альбома" }
        val albumDir = File(dir, albumName).apply { mkdirs() }
        val safeName = item.name.replace('/', '_').ifBlank { item.key }
        var target = File(albumDir, "${item.key}__$safeName")
        var n = 1
        while (target.exists()) target = File(albumDir, "${item.key}_${n++}__$safeName")
        val tmp = File(albumDir, ".${target.name}.part")
        return try {
            val copied = context.contentResolver.openInputStream(item.uri)?.use { input ->
                java.io.FileOutputStream(tmp).use { out ->
                    val bytes = input.copyTo(out)
                    out.fd.sync()
                    bytes
                }
            } ?: -1L
            val sizeOk = copied > 0L && (item.sizeBytes <= 0L || copied == item.sizeBytes)
            if (!sizeOk || !tmp.renameTo(target)) {
                tmp.delete()
                null
            } else {
                target.setLastModified(item.dateMillis)
                target
            }
        } catch (e: Exception) {
            tmp.delete()
            null
        }
    }

    /** Откат: удалить копии, если пользователь не разрешил удалить оригиналы. */
    fun discard(files: List<File>) {
        files.forEach { f -> if (f.canonicalPath.startsWith(dir.canonicalPath)) f.delete() }
    }

    /** Возвращает файл в общую галерею (Pictures/Restored) и удаляет из сейфа. */
    fun restore(item: MediaItem): Boolean {
        val file = File(item.uri.path ?: return false)
        if (!file.exists()) return false
        val uri = MediaSaver.save(context, item.name, item.mime, item.isVideo, "Restored") { out ->
            file.inputStream().use { it.copyTo(out) }
        }
        if (uri != null) file.delete()
        return uri != null
    }

    fun delete(item: MediaItem): Boolean {
        val path = item.uri.path ?: return false
        return File(path).delete()
    }

    private companion object {
        const val K_HASH = "hash"
        const val K_SALT = "salt"
        const val K_BIO = "bio"
        const val K_FAILS = "fails"
        const val K_LOCK_UNTIL = "lock_until"
    }
}
