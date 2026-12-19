/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.util

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal object ThemesRepo {

    private const val BASE_URL =
        "https://raw.githubusercontent.com/crdroidandroid/android_vendor_themes/17.0/"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    val SAFE_NAME = Regex("[A-Za-z0-9._-]+")
    val SHA256 = Regex("[0-9a-fA-F]{64}")

    class DownloadException(message: String) : IOException(message)
    class ChecksumException(message: String) : IOException(message)

    fun isSafeName(name: String) = SAFE_NAME.matches(name) && !name.startsWith(".")

    fun fetchBytes(path: String, limit: Long): ByteArray = open(path).use { conn ->
        conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw DownloadException("$path exceeds $limit bytes")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    fun download(
        path: String,
        size: Long,
        sha256: String,
        target: File,
        onProgress: (Float) -> Unit = {},
    ) {
        val temp = File(target.parentFile, "${target.name}.part")
        var done = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            open(path).use { conn ->
                conn.inputStream.use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var lastReported = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > size) throw ChecksumException("$path is larger than listed")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            val percent = (total * 100 / size).toInt()
                            if (percent != lastReported) {
                                lastReported = percent
                                onProgress(percent / 100f)
                            }
                        }
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (total != size || hash != sha256) {
                throw ChecksumException("$path doesn't match the catalog")
            }
            if (!temp.renameTo(target)) throw DownloadException("Can't move $path")
            done = true
        } catch (e: ChecksumException) {
            throw e
        } catch (e: DownloadException) {
            throw e
        } catch (e: Exception) {
            throw DownloadException("Download of $path failed: $e")
        } finally {
            if (!done) temp.delete()
        }
    }

    private class Connection(val connection: HttpURLConnection) : Closeable {
        val inputStream get() = connection.inputStream
        override fun close() = connection.disconnect()
    }

    private fun open(path: String): Connection {
        val conn = URL(BASE_URL + path).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.useCaches = false
        conn.instanceFollowRedirects = true
        val code = conn.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect()
            throw DownloadException("HTTP $code for $path")
        }
        return Connection(conn)
    }
}
