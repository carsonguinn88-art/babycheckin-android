package com.babycheckin.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoordTransformTest {

    // 公开知名地标（天安门广场、广州塔、伦敦大本钟）
    private val tiananmenWgs = LatLng(39.908722, 116.397499)
    private val cantonTowerWgs = LatLng(23.106414, 113.324553)
    private val londonWgs = LatLng(51.500729, -0.124625)

    @Test
    fun wgs84AndGcj02_roundTripErrorUnderTwoMeters() {
        listOf(tiananmenWgs, cantonTowerWgs).forEach { wgs ->
            val gcj = CoordTransform.wgs84ToGcj02(wgs.lat, wgs.lng)
            val offsetMeters = CoordTransform.haversineDistanceMeters(wgs.lat, wgs.lng, gcj.lat, gcj.lng)
            assertTrue("国内点应产生合理 GCJ-02 偏移，实际=$offsetMeters", offsetMeters > 50.0)

            val restored = CoordTransform.gcj02ToWgs84(gcj.lat, gcj.lng)
            val roundTripError = CoordTransform.haversineDistanceMeters(wgs.lat, wgs.lng, restored.lat, restored.lng)
            assertTrue("往返求逆误差应小于 2 米，实际=${roundTripError}m", roundTripError < 2.0)
        }
    }

    @Test
    fun bd09ToWgs84_restoresOriginalCoordinateWithinTwoMeters() {
        listOf(tiananmenWgs, cantonTowerWgs).forEach { wgs ->
            val gcj = CoordTransform.wgs84ToGcj02(wgs.lat, wgs.lng)
            val bd09 = CoordTransform.gcj02ToBd09(gcj.lat, gcj.lng)

            val restored = CoordTransform.toWgs84(bd09.lat, bd09.lng, CoordSystem.BD09)
            val error = CoordTransform.haversineDistanceMeters(wgs.lat, wgs.lng, restored.lat, restored.lng)
            assertTrue("BD-09 转回 WGS-84 误差应小于 2 米，实际=${error}m", error < 2.0)
        }
    }

    @Test
    fun toWgs84_routesAllCoordSystemsCorrectly() {
        val passthrough = CoordTransform.toWgs84(tiananmenWgs.lat, tiananmenWgs.lng, CoordSystem.WGS84)
        assertEquals(tiananmenWgs.lat, passthrough.lat, 1e-9)
        assertEquals(tiananmenWgs.lng, passthrough.lng, 1e-9)

        val gcj = CoordTransform.wgs84ToGcj02(tiananmenWgs.lat, tiananmenWgs.lng)
        val fromGcj = CoordTransform.toWgs84(gcj.lat, gcj.lng, CoordSystem.GCJ02)
        val err = CoordTransform.haversineDistanceMeters(tiananmenWgs.lat, tiananmenWgs.lng, fromGcj.lat, fromGcj.lng)
        assertTrue(err < 2.0)
    }

    @Test
    fun outOfChinaCoordinates_areNotShifted() {
        val gcj = CoordTransform.wgs84ToGcj02(londonWgs.lat, londonWgs.lng)
        assertEquals(londonWgs.lat, gcj.lat, 1e-9)
        assertEquals(londonWgs.lng, gcj.lng, 1e-9)
    }

    @Test
    fun haversineDistance_matchesKnownReferenceWithinOnePercent() {
        // 沿同一经线纬度相差 1 度 ≈ 111,195 米
        val oneDegMeters = CoordTransform.haversineDistanceMeters(30.0, 120.0, 31.0, 120.0)
        val expectedOneDeg = 111_195.0
        val relError1 = abs(oneDegMeters - expectedOneDeg) / expectedOneDeg
        assertTrue("1 度经线距离相对误差应 < 1%，实际=$relError1", relError1 < 0.01)

        // 天安门与广州塔直线距离约 1888 km
        val longDistKm = CoordTransform.haversineDistanceMeters(
            tiananmenWgs.lat,
            tiananmenWgs.lng,
            cantonTowerWgs.lat,
            cantonTowerWgs.lng,
        ) / 1000.0
        val expectedKm = 1888.0
        val relError2 = abs(longDistKm - expectedKm) / expectedKm
        assertTrue("北京-广州直线距离误差应 < 1%，实际=${longDistKm}km", relError2 < 0.01)
    }
}
