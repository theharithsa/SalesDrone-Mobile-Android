package com.salesdrone.app.data

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import android.net.Uri
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import android.icu.text.DateTimePatternGenerator
import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import android.icu.util.ULocale

/** Only the packaged CRM code runs here. The runtime has no network, file, or Android object bindings. */
class ReviewEngine(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "salesdrone-review-v1.json"))
    private val random = SecureRandom()
    private var runtime: QuickJs? = null
    private var argument = ""

    @Synchronized
    fun exchange(method: String, uri: Uri, bytes: ByteArray?, contentType: String, key: String?): JSONObject {
        try {
            return runBlocking {
                val engine = runtime ?: QuickJs.create(Dispatchers.Default).also { js ->
                    runtime = js
                    js.memoryLimit = 160L * 1024 * 1024
                    js.maxStackSize = 1024L * 1024
                    js.function<String, String>("androidReviewPlatform") { command -> platform(JSONArray(command)) }
                    js.function("reviewInput") { _ -> argument }
                    val code = context.assets.open("reviewer/workspace.js").bufferedReader().use { it.readText() }
                    js.evaluate<Any?>(code + "\n;void 0", "salesdrone-review.js", asModule = false)
                    argument = try { file.openRead().bufferedReader().use { it.readText() } }
                        catch (missing: FileNotFoundException) { if (file.baseFile.exists()) throw missing else "" }
                    js.evaluate<Boolean>("await ReviewCRM.open(reviewInput())", asModule = false)
                }
                val query = JSONObject()
                for (name in uri.queryParameterNames) query.put(name, uri.getQueryParameter(name))
                val body = when {
                    bytes == null -> null
                    contentType.startsWith("application/octet-stream") -> encode(bytes)
                    else -> JSONTokener(bytes.toString(Charsets.UTF_8)).nextValue()
                }
                argument = JSONObject().put("method", method).put("path", uri.path).put("query", query)
                    .put("type", contentType).put("key", key).put("body", body).toString()
                JSONObject(engine.evaluate<String>("await ReviewCRM.exchange(reviewInput())", asModule = false))
            }
        } catch (failure: Exception) {
            // Discard all in-memory changes if committing the snapshot failed. Retry loads the last complete write.
            runtime?.close()
            runtime = null
            throw failure
        } finally {
            argument = ""
        }
    }
    @Synchronized fun close() { runtime?.close(); runtime = null }
    @Synchronized fun reset() { close(); file.delete() }
    private fun encode(value: ByteArray) = Base64.encodeToString(value, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.DEFAULT)
    private fun platform(a: JSONArray): String {
        val result: Any = when (a.getString(0)) {
            "uuid" -> UUID.randomUUID().toString()
            "random" -> encode(ByteArray(a.getInt(1).also { require(it in 1..4096) }).also(random::nextBytes))
            "equal" -> MessageDigest.isEqual(decode(a.getString(1)), decode(a.getString(2)))
            "utf8" -> Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(decode(a.getString(1)))).toString()
            "digest" -> {
                require(a.getString(1).lowercase(Locale.ROOT) == "sha256")
                val bytes = decode(a.getString(3))
                if (a.isNull(2)) encode(MessageDigest.getInstance("SHA-256").digest(bytes))
                else encode(Mac.getInstance("HmacSHA256").run {
                    init(SecretKeySpec(decode(a.getString(2)), "HmacSHA256")); doFinal(bytes)
                })
            }
            "aes" -> {
                val encrypt = a.getBoolean(1)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
                    SecretKeySpec(decode(a.getString(2)), "AES"), GCMParameterSpec(128, decode(a.getString(3))))
                cipher.updateAAD(decode(a.getString(4)))
                val input = decode(a.getString(5))
                val bytes = cipher.doFinal(if (encrypt) input else input + decode(a.getString(6)))
                val data = if (encrypt) bytes.copyOfRange(0, bytes.size - 16) else bytes
                JSONObject().put("data", encode(data)).put("tag", if (encrypt) encode(bytes.copyOfRange(bytes.size - 16,bytes.size)) else "")
            }
            "timezone" -> { java.time.ZoneId.of(a.getString(1)); true }
            "formatDate", "dateParts" -> date(a)
            "persist" -> {
                val output = file.startWrite()
                try {
                    output.write(a.getString(1).toByteArray(Charsets.UTF_8))
                    file.finishWrite(output)
                } catch (failure: Exception) { file.failWrite(output); throw failure }
                true
            }
            else -> throw IllegalArgumentException("Unknown review operation")
        }
        return if (result is String) JSONObject.quote(result) else result.toString()
    }
    private fun date(a: JSONArray): Any {
        val locale = ULocale.forLanguageTag(a.getString(1))
        val options = a.getJSONObject(2)
        val zone = TimeZone.getTimeZone(options.optString("timeZone", "UTC"))
        val time = Date(a.getLong(3))
        val parts = JSONArray()
        val skeleton = StringBuilder()
        val patterns = linkedMapOf("weekday" to "E", "year" to "y", "month" to "M", "day" to "d",
            "hour" to if (options.optString("hourCycle") == "h23" || options.opt("hour12") == false) "H" else "h",
            "minute" to "m", "second" to "s")
        for ((field, letter) in patterns) {
            if (!options.has(field)) continue
            val width = when (options.getString(field)) { "2-digit" -> 2; "short" -> 3; "long" -> 4; "narrow" -> 5; else -> 1 }
            val pattern = letter.repeat(width)
            skeleton.append(pattern)
            val formatter = SimpleDateFormat(pattern, locale).also { it.timeZone = zone }
            parts.put(JSONObject().put("type", field).put("value", formatter.format(time)))
        }
        if (a.getString(0) == "dateParts") return parts
        val pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern(skeleton.toString().ifEmpty { "yMd" })
        return SimpleDateFormat(pattern, locale).also { it.timeZone = zone }.format(time)
    }
}
