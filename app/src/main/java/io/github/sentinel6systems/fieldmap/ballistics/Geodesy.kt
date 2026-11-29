package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Distances and bearings on the WGS 84 ellipsoid, by Vincenty's formulae (T. Vincenty, "Direct and
 * Inverse Solutions of Geodesics on the Ellipsoid", Survey Review 23, 1975). Shooting distances are far
 * from the antipodal cases where the inverse method can fail to converge. Angles in degrees.
 */
object Geodesy {
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val B = A * (1 - F)

    /** Distance and the bearings at both ends. */
    data class Line(val distance: Double, val bearing: Double, val finalBearing: Double)

    /** From one point to another: meters, and the bearing clockwise from true north. */
    fun inverse(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Line {
        val l = Math.toRadians(lon2 - lon1)
        val u1 = atan((1 - F) * tan(Math.toRadians(lat1)))
        val u2 = atan((1 - F) * tan(Math.toRadians(lat2)))
        val sinU1 = sin(u1); val cosU1 = cos(u1); val sinU2 = sin(u2); val cosU2 = cos(u2)
        var lambda = l
        var sinSigma = 0.0; var cosSigma = 1.0; var sigma = 0.0; var cos2Alpha = 1.0; var cos2SigmaM = 0.0
        var sinLambda: Double; var cosLambda: Double
        for (i in 0 until 200) {
            sinLambda = sin(lambda); cosLambda = cos(lambda)
            sinSigma = sqrt((cosU2 * sinLambda).let { it * it } + (cosU1 * sinU2 - sinU1 * cosU2 * cosLambda).let { it * it })
            if (sinSigma == 0.0) return Line(0.0, 0.0, 0.0)
            cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda
            sigma = atan2(sinSigma, cosSigma)
            val sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma
            cos2Alpha = 1 - sinAlpha * sinAlpha
            cos2SigmaM = if (cos2Alpha != 0.0) cosSigma - 2 * sinU1 * sinU2 / cos2Alpha else 0.0
            val c = F / 16 * cos2Alpha * (4 + F * (4 - 3 * cos2Alpha))
            val prev = lambda
            lambda = l + (1 - c) * F * sinAlpha * (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)))
            if (abs(lambda - prev) < 1e-12) break
        }
        val uSq = cos2Alpha * (A * A - B * B) / (B * B)
        val bigA = 1 + uSq / 16384 * (4096 + uSq * (-768 + uSq * (320 - 175 * uSq)))
        val bigB = uSq / 1024 * (256 + uSq * (-128 + uSq * (74 - 47 * uSq)))
        val deltaSigma = bigB * sinSigma * (cos2SigmaM + bigB / 4 * (cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM) -
            bigB / 6 * cos2SigmaM * (-3 + 4 * sinSigma * sinSigma) * (-3 + 4 * cos2SigmaM * cos2SigmaM)))
        val s = B * bigA * (sigma - deltaSigma)
        sinLambda = sin(lambda); cosLambda = cos(lambda)
        val a1 = atan2(cosU2 * sinLambda, cosU1 * sinU2 - sinU1 * cosU2 * cosLambda)
        val a2 = atan2(cosU1 * sinLambda, -sinU1 * cosU2 + cosU1 * sinU2 * cosLambda)
        return Line(s, norm(Math.toDegrees(a1)), norm(Math.toDegrees(a2)))
    }

    /** The point `distance` meters from a point along `bearing` (clockwise from true north): latitude, longitude. */
    fun direct(lat: Double, lon: Double, bearing: Double, distance: Double): Pair<Double, Double> {
        val alpha1 = Math.toRadians(bearing)
        val sinAlpha1 = sin(alpha1); val cosAlpha1 = cos(alpha1)
        val tanU1 = (1 - F) * tan(Math.toRadians(lat))
        val cosU1 = 1 / sqrt(1 + tanU1 * tanU1); val sinU1 = tanU1 * cosU1
        val sigma1 = atan2(tanU1, cosAlpha1)
        val sinAlpha = cosU1 * sinAlpha1
        val cos2Alpha = 1 - sinAlpha * sinAlpha
        val uSq = cos2Alpha * (A * A - B * B) / (B * B)
        val bigA = 1 + uSq / 16384 * (4096 + uSq * (-768 + uSq * (320 - 175 * uSq)))
        val bigB = uSq / 1024 * (256 + uSq * (-128 + uSq * (74 - 47 * uSq)))
        var sigma = distance / (B * bigA)
        var cos2SigmaM: Double; var sinSigma: Double; var cosSigma: Double
        var i = 0
        while (true) {
            cos2SigmaM = cos(2 * sigma1 + sigma)
            sinSigma = sin(sigma); cosSigma = cos(sigma)
            val deltaSigma = bigB * sinSigma * (cos2SigmaM + bigB / 4 * (cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM) -
                bigB / 6 * cos2SigmaM * (-3 + 4 * sinSigma * sinSigma) * (-3 + 4 * cos2SigmaM * cos2SigmaM)))
            val prev = sigma
            sigma = distance / (B * bigA) + deltaSigma
            if (abs(sigma - prev) < 1e-12 || ++i > 200) break
        }
        cos2SigmaM = cos(2 * sigma1 + sigma); sinSigma = sin(sigma); cosSigma = cos(sigma)
        val x = sinU1 * sinSigma - cosU1 * cosSigma * cosAlpha1
        val lat2 = atan2(sinU1 * cosSigma + cosU1 * sinSigma * cosAlpha1, (1 - F) * sqrt(sinAlpha * sinAlpha + x * x))
        val lambda = atan2(sinSigma * sinAlpha1, cosU1 * cosSigma - sinU1 * sinSigma * cosAlpha1)
        val c = F / 16 * cos2Alpha * (4 + F * (4 - 3 * cos2Alpha))
        val l = lambda - (1 - c) * F * sinAlpha * (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)))
        var lon2 = lon + Math.toDegrees(l)
        lon2 = ((lon2 + 540) % 360) - 180
        return Math.toDegrees(lat2) to lon2
    }

    private fun norm(deg: Double) = ((deg % 360) + 360) % 360
}
