package com.babycheckin.app.location

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class CoordSystem(val label: String) {
    WGS84("WGS-84"),
    GCJ02("GCJ-02 (高德/腾讯)"),
    BD09("BD-09 (百度)"),
}

data class LatLng(
    val lat: Double,
    val lng: Double,
)

object CoordTransform {
    private const val EARTH_RADIUS_M = 6371000.0
    private const val KRASOVSKY_A = 6378245.0
    private const val KRASOVSKY_EE = 0.00669342162296594323
    private const val X_PI = PI * 3000.0 / 180.0

    fun toWgs84(lat: Double, lng: Double, source: CoordSystem): LatLng {
        return when (source) {
            CoordSystem.WGS84 -> LatLng(lat, lng)
            CoordSystem.GCJ02 -> gcj02ToWgs84(lat, lng)
            CoordSystem.BD09 -> bd09ToWgs84(lat, lng)
        }
    }

    fun wgs84ToGcj02(lat: Double, lng: Double): LatLng {
        if (outOfChina(lat, lng)) return LatLng(lat, lng)
        val (dLat, dLng) = delta(lat, lng)
        return LatLng(lat + dLat, lng + dLng)
    }

    fun gcj02ToWgs84(lat: Double, lng: Double): LatLng {
        if (outOfChina(lat, lng)) return LatLng(lat, lng)
        var wgsLat = lat
        var wgsLng = lng
        repeat(8) {
            val gcj = wgs84ToGcj02(wgsLat, wgsLng)
            val dLat = gcj.lat - lat
            val dLng = gcj.lng - lng
            wgsLat -= dLat
            wgsLng -= dLng
            if (abs(dLat) < 1e-9 && abs(dLng) < 1e-9) {
                return LatLng(wgsLat, wgsLng)
            }
        }
        return LatLng(wgsLat, wgsLng)
    }

    fun gcj02ToBd09(lat: Double, lng: Double): LatLng {
        val z = sqrt(lng * lng + lat * lat) + 0.00002 * sin(lat * X_PI)
        val theta = atan2(lat, lng) + 0.000003 * cos(lng * X_PI)
        return LatLng(
            lat = z * sin(theta) + 0.006,
            lng = z * cos(theta) + 0.0065,
        )
    }

    fun bd09ToGcj02(lat: Double, lng: Double): LatLng {
        val x = lng - 0.0065
        val y = lat - 0.006
        val z = sqrt(x * x + y * y) - 0.00002 * sin(y * X_PI)
        val theta = atan2(y, x) - 0.000003 * cos(x * X_PI)
        return LatLng(
            lat = z * sin(theta),
            lng = z * cos(theta),
        )
    }

    fun bd09ToWgs84(lat: Double, lng: Double): LatLng {
        val gcj = bd09ToGcj02(lat, lng)
        return gcj02ToWgs84(gcj.lat, gcj.lng)
    }

    fun haversineDistanceMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2).pow(2) +
            cos(rLat1) * cos(rLat2) * sin(dLng / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    private fun outOfChina(lat: Double, lng: Double): Boolean {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
    }

    private fun delta(lat: Double, lng: Double): Pair<Double, Double> {
        val dLatRaw = transformLat(lng - 105.0, lat - 35.0)
        val dLngRaw = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - KRASOVSKY_EE * magic * magic
        val sqrtMagic = sqrt(magic)
        val dLat = (dLatRaw * 180.0) /
            ((KRASOVSKY_A * (1 - KRASOVSKY_EE)) / (magic * sqrtMagic) * PI)
        val dLng = (dLngRaw * 180.0) /
            (KRASOVSKY_A / sqrtMagic * cos(radLat) * PI)
        return dLat to dLng
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y +
            0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y +
            0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
