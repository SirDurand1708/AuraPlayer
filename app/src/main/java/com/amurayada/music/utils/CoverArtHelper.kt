package com.amurayada.music.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.amurayada.music.utils.AuraLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

object CoverArtHelper {
    private const val TAG = "CoverArtHelper"

    private val client = OkHttpClient.Builder()
        .dns(SafeHttpUrlValidator.safeDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor(blockHttpsDowngrade = true, allowHttp = false))
        .build()

    /**
     * Descarga los bytes binarios de la imagen de carátula desde la URL proporcionada
     * y los normaliza a JPEG/PNG para compatibilidad con ID3 APIC y QuickTime 'covr'.
     */
    internal data class CropRect(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int
    )

    internal fun computeSquareCropRect(
        width: Int,
        height: Int,
        trimTop: Int = 0,
        trimBottom: Int = 0
    ): CropRect {
        if (width <= 0 || height <= 0) {
            return CropRect(0, 0, maxOf(width, 0), maxOf(height, 0))
        }
        val safeTop = trimTop.coerceIn(0, height - 1)
        val safeBottom = trimBottom.coerceIn(0, height - safeTop - 1)
        val trimmedHeight = height - safeTop - safeBottom
        val side = minOf(width, trimmedHeight).coerceAtLeast(1)
        val left = (width - side) / 2
        val top = safeTop + (trimmedHeight - side) / 2
        return CropRect(left = left, top = top, width = side, height = side)
    }

    fun downloadCoverBytes(coverUrl: String?, cropToSquare: Boolean = false): ByteArray? {
        if (coverUrl.isNullOrBlank()) return null
        val candidates = mutableListOf(coverUrl)
        if (coverUrl.contains("i.ytimg.com") && !coverUrl.contains("hqdefault.jpg")) {
            val replaced = coverUrl
                .replace("/vi_webp/", "/vi/")
                .replace(Regex("/[^/]+\\.(webp|jpg)(\\?.*)?$"), "/hqdefault.jpg")
            if (replaced != coverUrl) candidates.add(replaced)
        }
        for (url in candidates) {
            if (!SafeHttpUrlValidator.isSafeHttpUrl(url, allowHttp = false)) continue
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                    .build()

                val rawBytes = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val ct = resp.header("Content-Type")?.lowercase().orEmpty()
                    if (ct.isNotEmpty() && !ct.startsWith("image/")) return@use null
                    SafeHttpUrlValidator.readBoundedBytes(resp.body, SafeHttpUrlValidator.DEFAULT_MAX_COVER_BYTES)
                }
                if (rawBytes != null && rawBytes.isNotEmpty()) {
                    return if (cropToSquare) {
                        cropCoverBytesToSquare(rawBytes)
                    } else {
                        normalizeCoverToJpegOrPng(rawBytes)
                    }
                }
            } catch (e: Exception) {
                AuraLogger.w(TAG, "No se pudo descargar la carátula desde $url: ${e.message}")
            }
        }
        return null
    }

    private fun decodeBoundedBitmap(bytes: ByteArray, maxDimensionPx: Int = 1280): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val outW = bounds.outWidth
        val outH = bounds.outHeight
        if (outW <= 0 || outH <= 0) return null
        var sampleSize = 1
        while (outW / sampleSize > maxDimensionPx || outH / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun cropCoverBytesToSquare(bytes: ByteArray): ByteArray {
        var source: Bitmap? = null
        var cropped: Bitmap? = null
        return try {
            source = decodeBoundedBitmap(bytes) ?: return normalizeCoverToJpegOrPng(bytes)
            val w = source.width
            val h = source.height
            if (w <= 0 || h <= 0) return normalizeCoverToJpegOrPng(bytes)

            val aspect = w.toFloat() / h.toFloat()
            var trimTop = 0
            var trimBottom = 0
            if (aspect > 1.25f) {
                val minKeptHeight = (h * 0.55f).toInt().coerceAtLeast(1)
                val maxTotalTrim = (h - minKeptHeight).coerceAtLeast(0)
                val maxBar = maxTotalTrim / 2
                val rawTop = detectBlackBarRows(source, fromTop = true, maxRows = maxBar)
                val rawBottom = detectBlackBarRows(source, fromTop = false, maxRows = maxBar)
                // Exigir franjas superior e inferior para no descentrar fotos con cielo oscuro arriba.
                if (rawTop > 0 && rawBottom > 0) {
                    trimTop = rawTop
                    trimBottom = rawBottom
                }
            }

            if (w == h && trimTop == 0 && trimBottom == 0) {
                return normalizeCoverToJpegOrPng(bytes)
            }

            val rect = computeSquareCropRect(w, h, trimTop, trimBottom)
            if (rect.width <= 0 || rect.height <= 0 ||
                rect.left < 0 || rect.top < 0 ||
                rect.left + rect.width > w || rect.top + rect.height > h
            ) {
                return normalizeCoverToJpegOrPng(bytes)
            }

            cropped = Bitmap.createBitmap(source, rect.left, rect.top, rect.width, rect.height)
            val out = ByteArrayOutputStream()
            cropped.compress(Bitmap.CompressFormat.JPEG, 92, out)
            val result = out.toByteArray()
            if (result.isNotEmpty()) result else normalizeCoverToJpegOrPng(bytes)
        } catch (oom: OutOfMemoryError) {
            AuraLogger.w(TAG, "OOM al recortar carátula a 1:1: ${oom.message}")
            if (isJpegBytes(bytes) || isPngBytes(bytes)) bytes else ByteArray(0)
        } catch (e: Exception) {
            AuraLogger.w(TAG, "Error al recortar carátula a 1:1: ${e.message}")
            if (isJpegBytes(bytes) || isPngBytes(bytes)) bytes else ByteArray(0)
        } finally {
            if (cropped != null && cropped !== source && !cropped.isRecycled) {
                cropped.recycle()
            }
            if (source != null && !source.isRecycled) {
                source.recycle()
            }
        }
    }

    private fun detectBlackBarRows(bitmap: Bitmap, fromTop: Boolean, maxRows: Int): Int {
        if (maxRows <= 0) return 0
        val width = bitmap.width
        val height = bitmap.height
        val rowPixels = IntArray(width)
        val stepX = maxOf(1, width / 64)
        var detected = 0
        for (offset in 0 until maxRows) {
            val y = if (fromTop) offset else height - 1 - offset
            bitmap.getPixels(rowPixels, 0, width, 0, y, width, 1)
            var sumBrightness = 0
            var maxBrightness = 0
            var samples = 0
            var x = 0
            while (x < width) {
                val pixel = rowPixels[x]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val lum = (r * 299 + g * 587 + b * 114) / 1000
                sumBrightness += lum
                if (lum > maxBrightness) maxBrightness = lum
                samples++
                x += stepX
            }
            if (samples == 0) break
            val avgBrightness = sumBrightness / samples
            if (avgBrightness < 14 && maxBrightness < 40) {
                detected++
            } else {
                break
            }
        }
        return detected
    }

    private fun isJpegBytes(bytes: ByteArray): Boolean =
        bytes.size > 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()

    private fun isPngBytes(bytes: ByteArray): Boolean =
        bytes.size > 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()

    private fun normalizeCoverToJpegOrPng(bytes: ByteArray): ByteArray {
        val needsCompression = bytes.size > 800 * 1024
        if (!needsCompression && (isJpegBytes(bytes) || isPngBytes(bytes))) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth in 1..1024 && bounds.outHeight in 1..1024) {
                return bytes
            }
        }

        var bmp: Bitmap? = null
        return try {
            bmp = decodeBoundedBitmap(bytes, maxDimensionPx = 1024)
                ?: return if (isJpegBytes(bytes) || isPngBytes(bytes)) bytes else ByteArray(0)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            val converted = out.toByteArray()
            when {
                converted.isNotEmpty() -> converted
                isJpegBytes(bytes) || isPngBytes(bytes) -> bytes
                else -> ByteArray(0)
            }
        } catch (oom: OutOfMemoryError) {
            AuraLogger.w(TAG, "OOM al normalizar carátula: ${oom.message}")
            if (isJpegBytes(bytes) || isPngBytes(bytes)) bytes else ByteArray(0)
        } catch (_: Exception) {
            if (isJpegBytes(bytes) || isPngBytes(bytes)) bytes else ByteArray(0)
        } finally {
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    /**
     * Incrusta la carátula, letras e información ID3v2.3 en un archivo de audio MP3.
     */
    fun embedCoverInMp3(mp3File: File, coverBytes: ByteArray, title: String, artist: String, lyrics: String? = null): Boolean {
        if (!mp3File.exists() || coverBytes.isEmpty()) return false
        val normalizedCover = normalizeCoverToJpegOrPng(coverBytes)
        val tempOutput = File(mp3File.parentFile, "${mp3File.name}.tagged")
        return try {
            val isPng = normalizedCover.size > 8 && normalizedCover[0] == 0x89.toByte() && normalizedCover[1] == 0x50.toByte()
            val mime = if (isPng) "image/png" else "image/jpeg"

            // 1. Frame APIC (Front Cover)
            val apicBody = ByteArrayOutputStream()
            apicBody.write(0x00) // Encoding ISO-8859-1 para el MIME
            apicBody.write(mime.toByteArray(Charsets.ISO_8859_1))
            apicBody.write(0x00) // Null terminator MIME
            apicBody.write(0x03) // Tipo de imagen: Cover (Front)
            apicBody.write(0x00) // Descripción vacía (null terminator)
            apicBody.write(normalizedCover)
            val apicFrame = makeId3Frame("APIC", apicBody.toByteArray())

            // 2. Frame TIT2 (Título con UTF-16LE + BOM para máxima compatibilidad Android)
            val cleanTitle = if (title.isNotBlank()) title else mp3File.nameWithoutExtension
            val tit2Body = ByteArrayOutputStream()
            tit2Body.write(0x01) // Encoding UTF-16 con BOM
            tit2Body.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            tit2Body.write(cleanTitle.toByteArray(Charsets.UTF_16LE))
            val tit2Frame = makeId3Frame("TIT2", tit2Body.toByteArray())

            // 3. Frame TPE1 (Artista con UTF-16LE + BOM)
            val cleanArtist = if (artist.isNotBlank()) artist else "OmniVault Audio"
            val tpe1Body = ByteArrayOutputStream()
            tpe1Body.write(0x01) // Encoding UTF-16 con BOM
            tpe1Body.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            tpe1Body.write(cleanArtist.toByteArray(Charsets.UTF_16LE))
            val tpe1Frame = makeId3Frame("TPE1", tpe1Body.toByteArray())

            // 4. Frame TALB (Álbum: usa contenedor neutro 'OmniVault' para no generar cientos de álbumes de 1 canción)
            val albumName = "OmniVault"
            val talbBody = ByteArrayOutputStream()
            talbBody.write(0x01)
            talbBody.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            talbBody.write(albumName.toByteArray(Charsets.UTF_16LE))
            val talbFrame = makeId3Frame("TALB", talbBody.toByteArray())

            // 5. Frame TPE2 (Artista del Álbum)
            val tpe2Body = ByteArrayOutputStream()
            tpe2Body.write(0x01)
            tpe2Body.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            tpe2Body.write(cleanArtist.toByteArray(Charsets.UTF_16LE))
            val tpe2Frame = makeId3Frame("TPE2", tpe2Body.toByteArray())

            // 6. Frame USLT (Letras sincronizadas / texto para Karaoke)
            var usltFrame: ByteArray? = null
            if (!lyrics.isNullOrBlank()) {
                val usltBody = ByteArrayOutputStream()
                usltBody.write(0x01) // UTF-16 con BOM
                usltBody.write("eng".toByteArray(Charsets.ISO_8859_1))
                usltBody.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
                usltBody.write(byteArrayOf(0x00, 0x00)) // Descriptor nulo
                usltBody.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
                usltBody.write(lyrics.toByteArray(Charsets.UTF_16LE))
                usltFrame = makeId3Frame("USLT", usltBody.toByteArray())
            }

            // 7. Agrupar frames
            val allFrames = ByteArrayOutputStream()
            allFrames.write(apicFrame)
            allFrames.write(tit2Frame)
            allFrames.write(tpe1Frame)
            allFrames.write(talbFrame)
            allFrames.write(tpe2Frame)
            if (usltFrame != null) {
                allFrames.write(usltFrame)
            }
            val framesBytes = allFrames.toByteArray()

            // Header ID3v2.3 (10 bytes): "ID3", ver 3.0, flags 0, syncsafe size
            val id3Header = ByteArray(10)
            id3Header[0] = 'I'.code.toByte()
            id3Header[1] = 'D'.code.toByte()
            id3Header[2] = '3'.code.toByte()
            id3Header[3] = 0x03 // v2.3
            id3Header[4] = 0x00
            id3Header[5] = 0x00
            writeSyncsafeInt(framesBytes.size, id3Header, 6)

            // 5. Leer audio existente omitiendo ID3 antiguo si existía usando streaming seguro (sin agotar memoria RAM)
            java.io.FileInputStream(mp3File).use { fis ->
                java.io.BufferedInputStream(fis, 65536).use { bis ->
                    bis.mark(10)
                    val headerProbe = ByteArray(10)
                    val readLen = bis.read(headerProbe)
                    var skipBytes = 0L
                    if (readLen == 10 && headerProbe[0] == 'I'.code.toByte() && headerProbe[1] == 'D'.code.toByte() && headerProbe[2] == '3'.code.toByte()) {
                        val oldSize = readSyncsafeInt(headerProbe, 6)
                        val hasId3v24Footer = headerProbe[3] == 0x04.toByte() && (headerProbe[5].toInt() and 0x10) != 0
                        skipBytes = oldSize.toLong() + if (hasId3v24Footer) 10L else 0L
                    } else {
                        bis.reset()
                    }

                    if (skipBytes > 0) {
                        var skipped = 0L
                        val discard = ByteArray(8192)
                        while (skipped < skipBytes) {
                            val s = bis.skip(skipBytes - skipped)
                            if (s > 0) {
                                skipped += s
                            } else {
                                val r = bis.read(discard, 0, minOf(discard.size.toLong(), skipBytes - skipped).toInt())
                                if (r <= 0) break
                                skipped += r
                            }
                        }
                    }

                    // 6. Escribir archivo final etiquetado mediante streaming por búferes de 64KB
                    FileOutputStream(tempOutput).use { fos ->
                        java.io.BufferedOutputStream(fos, 65536).use { bos ->
                            bos.write(id3Header)
                            bos.write(framesBytes)

                            val buffer = ByteArray(65536)
                            var bytesRead: Int
                            while (bis.read(buffer).also { bytesRead = it } != -1) {
                                bos.write(buffer, 0, bytesRead)
                            }
                            bos.flush()
                        }
                    }
                }
            }

            if (tempOutput.exists() && tempOutput.length() > 0L) {
                val replaced = atomicReplaceFile(tempOutput, mp3File)
                if (replaced) {
                    AuraLogger.i(TAG, "Carátula ID3v2.3 incrustada exitosamente en ${mp3File.name}")
                }
                replaced
            } else {
                tempOutput.delete()
                false
            }
        } catch (oom: OutOfMemoryError) {
            runCatching { tempOutput.delete() }
            AuraLogger.e(TAG, "OOM al incrustar carátula ID3 en ${mp3File.name}", oom)
            false
        } catch (e: Exception) {
            runCatching { tempOutput.delete() }
            AuraLogger.e(TAG, "Error al incrustar carátula ID3 en ${mp3File.name}", e)
            false
        }
    }

    private fun atomicReplaceFile(tempFile: File, targetFile: File): Boolean {
        if (tempFile.renameTo(targetFile)) return true
        val backupFile = File(targetFile.parentFile, "${targetFile.name}.bak")
        return try {
            if (backupFile.exists()) backupFile.delete()
            if (!targetFile.renameTo(backupFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
                return true
            }
            if (tempFile.renameTo(targetFile)) {
                backupFile.delete()
                true
            } else {
                try {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                    backupFile.delete()
                    true
                } catch (_: Exception) {
                    backupFile.renameTo(targetFile)
                    false
                }
            }
        } catch (_: Exception) {
            if (backupFile.exists() && !targetFile.exists()) {
                runCatching { backupFile.renameTo(targetFile) }
            }
            runCatching { tempFile.delete() }
            false
        }
    }

    /**
     * Incrusta la carátula, letras y metadatos en contenedores M4A / MP4 utilizando el átomo QuickTime estándar 'covr'.
     * Usa streaming por disco en bloques de 64 KB para soportar archivos de varias horas (2h, 3h, 4h+) sin riesgo de OOM.
     */
    fun embedCoverInM4a(mediaFile: File, coverBytes: ByteArray, title: String, artist: String, lyrics: String? = null): Boolean {
        if (!mediaFile.exists() || coverBytes.isEmpty()) return false

        val normalizedCover = normalizeCoverToJpegOrPng(coverBytes)
        val tempFile = File(mediaFile.parentFile, "${mediaFile.name}.tagged")
        return try {
            val isPng = isPngBytes(normalizedCover)
            val fileLength = mediaFile.length()

            // 1. Localizar cajas 'moov' y primer 'mdat' haciendo seek en disco (0 MB en RAM)
            var moovPos = -1L
            var moovSize = 0L
            var moovIsExtended = false
            var firstMdatPos = -1L
            var mdatCount = 0
            var hasMoof = false

            RandomAccessFile(mediaFile, "r").use { raf ->
                var idx = 0L
                val typeBuf = ByteArray(4)
                while (idx + 8L <= fileLength) {
                    raf.seek(idx)
                    var size = raf.readInt().toLong() and 0xFFFFFFFFL
                    raf.readFully(typeBuf)
                    val type = String(typeBuf, Charsets.ISO_8859_1)
                    var extended = false

                    if (size == 1L) {
                        if (idx + 16L > fileLength) break
                        size = raf.readLong()
                        extended = true
                        if (size < 16L) break
                    } else if (size == 0L) {
                        size = fileLength - idx
                        if (size < 8L) break
                    } else if (size < 8L) {
                        break
                    }
                    if (size > fileLength - idx) break

                    if (type == "moov" && moovPos < 0L) {
                        moovPos = idx
                        moovSize = size
                        moovIsExtended = extended
                    } else if (type == "mdat") {
                        if (firstMdatPos < 0L) firstMdatPos = idx
                        mdatCount++
                    } else if (type == "moof") {
                        hasMoof = true
                    }

                    idx += size
                }
            }

            if (hasMoof || mdatCount > 1) {
                AuraLogger.w(TAG, "MP4 fragmentado o multi-mdat omitido para evitar corrupción de offsets en ${mediaFile.name}")
                return false
            }

            if (moovPos < 0L || moovSize <= (if (moovIsExtended) 16L else 8L) || moovSize > 32L * 1024L * 1024L) {
                AuraLogger.w(TAG, "Caja moov no válida (pos=$moovPos, size=$moovSize) en ${mediaFile.name}")
                return false
            }

            // 2. Leer únicamente la caja 'moov' en RAM (normalmente 0.2-3 MB incluso en audios de 4h)
            val moovBytes = ByteArray(moovSize.toInt())
            RandomAccessFile(mediaFile, "r").use { raf ->
                raf.seek(moovPos)
                raf.readFully(moovBytes)
            }

            // 3. Reemplazar caja 'udta' previa dentro de 'moov' si existe (evita duplicados con yt-dlp --add-metadata)
            val moovHeaderSize = if (moovIsExtended) 16 else 8
            val moovWithoutUdta = stripDirectChildBox(moovBytes, moovHeaderSize, "udta")
            val udtaBox = buildUdtaBox(title, artist, normalizedCover, isPng, lyrics)
            val newMoovSize = moovWithoutUdta.size.toLong() + udtaBox.size.toLong()
            val delta = newMoovSize - moovSize
            val newMoovBytes = ByteArray(newMoovSize.toInt())
            System.arraycopy(moovWithoutUdta, 0, newMoovBytes, 0, moovWithoutUdta.size)
            System.arraycopy(udtaBox, 0, newMoovBytes, moovWithoutUdta.size, udtaBox.size)

            // Actualizar tamaño de la caja 'moov' (32-bit o extended 64-bit)
            if (moovIsExtended) {
                writeUInt64(newMoovSize, newMoovBytes, 8)
            } else if (newMoovSize <= 0xFFFFFFFFL) {
                writeUInt32(newMoovSize, newMoovBytes, 0)
            } else {
                return false
            }

            // 4. Si moov estaba antes del primer mdat, ajustar tablas reales 'stco' y 'co64'
            if (firstMdatPos >= 0L && moovPos < firstMdatPos && delta != 0L) {
                if (!adjustChunkOffsetsInContainers(newMoovBytes, moovHeaderSize, newMoovBytes.size, delta)) {
                    return false
                }
            }

            // 5. Escribir archivo final mediante streaming en bloques de 64 KB
            val moovEnd = moovPos + moovSize
            FileInputStream(mediaFile).use { fis ->
                BufferedInputStream(fis, 65536).use { bis ->
                    FileOutputStream(tempFile).use { fos ->
                        BufferedOutputStream(fos, 65536).use { bos ->
                            val buffer = ByteArray(65536)
                            // Copiar prefijo [0 .. moovPos)
                            var remaining = moovPos
                            while (remaining > 0L) {
                                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                                val read = bis.read(buffer, 0, toRead)
                                if (read <= 0) break
                                bos.write(buffer, 0, read)
                                remaining -= read
                            }
                            // Saltar el moov original
                            var toSkip = moovSize
                            while (toSkip > 0L) {
                                val skipped = bis.skip(toSkip)
                                if (skipped <= 0L) {
                                    val r = bis.read(buffer, 0, minOf(toSkip, buffer.size.toLong()).toInt())
                                    if (r <= 0) break
                                    toSkip -= r
                                } else {
                                    toSkip -= skipped
                                }
                            }
                            // Escribir nuevo moov con 'covr'
                            bos.write(newMoovBytes)
                            // Copiar sufijo [moovEnd .. fileLength)
                            if (moovEnd < fileLength) {
                                var bytesRead: Int
                                while (bis.read(buffer).also { bytesRead = it } != -1) {
                                    bos.write(buffer, 0, bytesRead)
                                }
                            }
                            bos.flush()
                        }
                    }
                }
            }

            if (tempFile.exists() && tempFile.length() > 0L) {
                val replaced = atomicReplaceFile(tempFile, mediaFile)
                if (replaced) {
                    AuraLogger.i(TAG, "Carátula 'covr' incrustada con éxito (streaming) en ${mediaFile.name} (${fileLength / (1024 * 1024)} MB)")
                }
                replaced
            } else {
                tempFile.delete()
                false
            }
        } catch (oom: OutOfMemoryError) {
            runCatching { tempFile.delete() }
            AuraLogger.e(TAG, "OOM al incrustar átomo covr en ${mediaFile.name}", oom)
            false
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            AuraLogger.e(TAG, "Error al incrustar átomo covr en ${mediaFile.name}", e)
            false
        }
    }

    private fun stripDirectChildBox(moovBytes: ByteArray, headerSize: Int, targetType: String): ByteArray {
        val out = ByteArrayOutputStream(moovBytes.size)
        out.write(moovBytes, 0, headerSize)
        var offset = headerSize
        while (offset + 8 <= moovBytes.size) {
            var size = readUInt32(moovBytes, offset)
            val type = String(moovBytes, offset + 4, 4, Charsets.ISO_8859_1)
            val hdr = if (size == 1L) 16 else 8
            if (size == 1L) {
                if (offset + 16 > moovBytes.size) break
                size = readUInt64(moovBytes, offset + 8)
            } else if (size == 0L) {
                size = (moovBytes.size - offset).toLong()
            }
            if (size < hdr || offset + size > moovBytes.size) {
                return moovBytes
            }
            if (type != targetType) {
                out.write(moovBytes, offset, size.toInt())
            }
            offset += size.toInt()
        }
        return out.toByteArray()
    }

    private fun adjustChunkOffsetsInContainers(data: ByteArray, start: Int, end: Int, delta: Long): Boolean {
        var offset = start
        while (offset + 8 <= end) {
            var size = readUInt32(data, offset)
            val type = String(data, offset + 4, 4, Charsets.ISO_8859_1)
            val hdr = if (size == 1L) 16 else 8
            if (size == 1L) {
                if (offset + 16 > end) return false
                size = readUInt64(data, offset + 8)
            } else if (size == 0L) {
                size = (end - offset).toLong()
            }
            if (size < hdr || offset + size > end) return false
            val boxEnd = (offset + size).toInt()
            when (type) {
                "trak", "mdia", "minf", "stbl", "edts", "mvex" -> {
                    if (!adjustChunkOffsetsInContainers(data, offset + hdr, boxEnd, delta)) return false
                }
                "stco" -> {
                    if (offset + hdr + 8 > boxEnd) return false
                    val count = readUInt32(data, offset + hdr + 4).toInt()
                    val entriesStart = offset + hdr + 8
                    if (count < 0 || entriesStart + count.toLong() * 4L > boxEnd) return false
                    for (c in 0 until count) {
                        val pos = entriesStart + c * 4
                        val updated = readUInt32(data, pos) + delta
                        if (updated < 0L || updated > 0xFFFFFFFFL) return false
                        writeUInt32(updated, data, pos)
                    }
                }
                "co64" -> {
                    if (offset + hdr + 8 > boxEnd) return false
                    val count = readUInt32(data, offset + hdr + 4).toInt()
                    val entriesStart = offset + hdr + 8
                    if (count < 0 || entriesStart + count.toLong() * 8L > boxEnd) return false
                    for (c in 0 until count) {
                        val pos = entriesStart + c * 8
                        val updated = readUInt64(data, pos) + delta
                        if (updated < 0L) return false
                        writeUInt64(updated, data, pos)
                    }
                }
            }
            offset = boxEnd
        }
        return true
    }

    private fun buildUdtaBox(title: String, artist: String, coverBytes: ByteArray, isPng: Boolean, lyrics: String? = null): ByteArray {
        val ilstBody = ByteArrayOutputStream()

        if (title.isNotBlank()) {
            val titleData = buildDataAtom(1, title.toByteArray(Charsets.UTF_8))
            ilstBody.write(buildAtom("\u00a9nam", titleData))
        }

        if (artist.isNotBlank()) {
            val artistData = buildDataAtom(1, artist.toByteArray(Charsets.UTF_8))
            ilstBody.write(buildAtom("\u00a9ART", artistData))
            ilstBody.write(buildAtom("aART", artistData))
        }

        val albumName = "OmniVault"
        val albumData = buildDataAtom(1, albumName.toByteArray(Charsets.UTF_8))
        ilstBody.write(buildAtom("\u00a9alb", albumData))

        if (!lyrics.isNullOrBlank()) {
            val lyricsData = buildDataAtom(1, lyrics.toByteArray(Charsets.UTF_8))
            ilstBody.write(buildAtom("\u00a9lyr", lyricsData))
        }

        if (coverBytes.isNotEmpty()) {
            val typeFlag = if (isPng) 14 else 13
            val coverData = buildDataAtom(typeFlag, coverBytes)
            ilstBody.write(buildAtom("covr", coverData))
        }

        val ilstAtom = buildAtom("ilst", ilstBody.toByteArray())

        // hdlr box: 33 bytes
        val hdlrBody = ByteArrayOutputStream()
        hdlrBody.write(byteArrayOf(0, 0, 0, 0)) // version/flags
        hdlrBody.write(byteArrayOf(0, 0, 0, 0)) // pre-defined
        hdlrBody.write("mdir".toByteArray(Charsets.ISO_8859_1))
        hdlrBody.write("appl".toByteArray(Charsets.ISO_8859_1))
        hdlrBody.write(ByteArray(8)) // reserved
        hdlrBody.write(0) // name null-terminator
        val hdlrAtom = buildAtom("hdlr", hdlrBody.toByteArray())

        // meta FullBox: 4 bytes version/flags (0) + hdlr + ilst
        val metaBody = ByteArrayOutputStream()
        metaBody.write(byteArrayOf(0, 0, 0, 0))
        metaBody.write(hdlrAtom)
        metaBody.write(ilstAtom)
        val metaAtom = buildAtom("meta", metaBody.toByteArray())

        return buildAtom("udta", metaAtom)
    }

    private fun buildDataAtom(typeFlag: Int, data: ByteArray): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write((typeFlag shr 24) and 0xFF)
        payload.write((typeFlag shr 16) and 0xFF)
        payload.write((typeFlag shr 8) and 0xFF)
        payload.write(typeFlag and 0xFF)
        payload.write(byteArrayOf(0, 0, 0, 0)) // locale
        payload.write(data)
        return buildAtom("data", payload.toByteArray())
    }

    private fun buildAtom(type: String, payload: ByteArray): ByteArray {
        val totalSize = payload.size + 8
        val out = ByteArrayOutputStream()
        out.write((totalSize shr 24) and 0xFF)
        out.write((totalSize shr 16) and 0xFF)
        out.write((totalSize shr 8) and 0xFF)
        out.write(totalSize and 0xFF)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 24) or
                ((buf[offset + 1].toLong() and 0xFF) shl 16) or
                ((buf[offset + 2].toLong() and 0xFF) shl 8) or
                (buf[offset + 3].toLong() and 0xFF)
    }

    private fun writeUInt32(value: Long, buf: ByteArray, offset: Int) {
        buf[offset] = ((value shr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun readUInt64(buf: ByteArray, offset: Int): Long {
        var res = 0L
        for (i in 0 until 8) {
            res = (res shl 8) or (buf[offset + i].toLong() and 0xFF)
        }
        return res
    }

    private fun writeUInt64(value: Long, buf: ByteArray, offset: Int) {
        for (i in 7 downTo 0) {
            buf[offset + i] = ((value shr ((7 - i) * 8)) and 0xFF).toByte()
        }
    }

    private fun sanitizeCacheItemId(itemId: String): String {
        val clean = itemId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        if (clean.isBlank() || clean.length > 96) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(itemId.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(32)
        }
        return clean
    }

    /**
     * Guarda la carátula en la caché para mostrarla de inmediato en la lista del historial.
     */
    fun cacheCoverLocally(context: Context, itemId: String, coverBytes: ByteArray): File? {
        return try {
            val cacheDir = File(context.cacheDir, "covers")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val safeId = sanitizeCacheItemId(itemId)
            val coverFile = File(cacheDir, "cover_${safeId}.jpg")
            if (!coverFile.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator)) return null
            coverFile.writeBytes(coverBytes)
            coverFile
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Obtiene la referencia al archivo de carátula en caché para un elemento específico.
     */
    fun getCachedCoverFile(context: Context, itemId: String): File {
        val cacheDir = File(context.cacheDir, "covers")
        val safeId = sanitizeCacheItemId(itemId)
        val coverFile = File(cacheDir, "cover_${safeId}.jpg")
        return if (runCatching { coverFile.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator) }.getOrDefault(false)) {
            coverFile
        } else {
            File(cacheDir, "cover_invalid.jpg")
        }
    }

    private fun makeId3Frame(id: String, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id.toByteArray(Charsets.ISO_8859_1))
        val size = body.size
        out.write((size shr 24) and 0xFF)
        out.write((size shr 16) and 0xFF)
        out.write((size shr 8) and 0xFF)
        out.write(size and 0xFF)
        out.write(0x00) // Flags
        out.write(0x00)
        out.write(body)
        return out.toByteArray()
    }

    private fun writeSyncsafeInt(value: Int, buffer: ByteArray, offset: Int) {
        buffer[offset] = ((value shr 21) and 0x7F).toByte()
        buffer[offset + 1] = ((value shr 14) and 0x7F).toByte()
        buffer[offset + 2] = ((value shr 7) and 0x7F).toByte()
        buffer[offset + 3] = (value and 0x7F).toByte()
    }

    private fun readSyncsafeInt(buffer: ByteArray, offset: Int): Int {
        return ((buffer[offset].toInt() and 0x7F) shl 21) or
                ((buffer[offset + 1].toInt() and 0x7F) shl 14) or
                ((buffer[offset + 2].toInt() and 0x7F) shl 7) or
                (buffer[offset + 3].toInt() and 0x7F)
    }
}
