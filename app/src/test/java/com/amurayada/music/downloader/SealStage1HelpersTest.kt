package com.amurayada.music.downloader

import com.amurayada.music.utils.CoverArtHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SealStage1HelpersTest {

    @Test
    fun buildVideoFormatSortArg_preferH264_prioritizesH264AndProto() {
        assertEquals(
            "proto,vcodec:h264,ext,res,fps,br",
            YtDlpRequestBuilder.buildVideoFormatSortArg(preferH264 = true, hasHwAv1 = true)
        )
        assertEquals(
            "proto,vcodec:h264,ext,res,fps,br",
            YtDlpRequestBuilder.buildVideoFormatSortArg(preferH264 = true, hasHwAv1 = false)
        )
    }

    @Test
    fun buildVideoFormatSortArg_autoWithHwAv1_prioritizesAv1() {
        assertEquals(
            "res,fps,br,vcodec:av01",
            YtDlpRequestBuilder.buildVideoFormatSortArg(preferH264 = false, hasHwAv1 = true)
        )
    }

    @Test
    fun buildVideoFormatSortArg_autoWithoutHwAv1_fallsBackToVp9() {
        assertEquals(
            "res,fps,br,vcodec:vp9",
            YtDlpRequestBuilder.buildVideoFormatSortArg(preferH264 = false, hasHwAv1 = false)
        )
    }

    @Test
    fun isSponsorBlockError_detectsExpectedMessages() {
        assertTrue(YtDlpRequestBuilder.isSponsorBlockError("ERROR: Unable to communicate with SponsorBlock API"))
        assertTrue(YtDlpRequestBuilder.isSponsorBlockError("SponsorBlock timeout while fetching segments"))
        assertFalse(YtDlpRequestBuilder.isSponsorBlockError("HTTP Error 403: Forbidden"))
        assertFalse(YtDlpRequestBuilder.isSponsorBlockError(null))
        assertFalse(YtDlpRequestBuilder.isSponsorBlockError(""))
    }

    @Test
    fun computeSquareCropRect_16by9_cropsCenteredSquare() {
        val rect = CoverArtHelper.computeSquareCropRect(width = 1280, height = 720)
        assertEquals(CoverArtHelper.CropRect(left = 280, top = 0, width = 720, height = 720), rect)
    }

    @Test
    fun computeSquareCropRect_4by3WithLetterbox_trimsBarsAndCentersSquare() {
        val rect = CoverArtHelper.computeSquareCropRect(
            width = 480,
            height = 360,
            trimTop = 45,
            trimBottom = 45
        )
        assertEquals(CoverArtHelper.CropRect(left = 105, top = 45, width = 270, height = 270), rect)
    }

    @Test
    fun computeSquareCropRect_vertical_cropsCenteredSquare() {
        val rect = CoverArtHelper.computeSquareCropRect(width = 720, height = 1280)
        assertEquals(CoverArtHelper.CropRect(left = 0, top = 280, width = 720, height = 720), rect)
    }

    @Test
    fun computeSquareCropRect_exactSquare_keepsFullImage() {
        val rect = CoverArtHelper.computeSquareCropRect(width = 500, height = 500)
        assertEquals(CoverArtHelper.CropRect(left = 0, top = 0, width = 500, height = 500), rect)
    }

    @Test
    fun computeSquareCropRect_nonPositiveDimensions_returnsSafeZeroRect() {
        assertEquals(
            CoverArtHelper.CropRect(left = 0, top = 0, width = 0, height = 100),
            CoverArtHelper.computeSquareCropRect(width = 0, height = 100)
        )
        assertEquals(
            CoverArtHelper.CropRect(left = 0, top = 0, width = 0, height = 100),
            CoverArtHelper.computeSquareCropRect(width = -10, height = 100)
        )
    }

    @Test
    fun computeSquareCropRect_excessiveTrim_clampsSafelyWithinBounds() {
        val rect = CoverArtHelper.computeSquareCropRect(
            width = 480,
            height = 360,
            trimTop = 300,
            trimBottom = 300
        )
        assertTrue(rect.width >= 1 && rect.height >= 1)
        assertEquals(rect.width, rect.height)
        assertTrue(rect.top >= 0 && rect.top + rect.height <= 360)
        assertTrue(rect.left >= 0 && rect.left + rect.width <= 480)
    }
}
