package at.stefl.kinora.shared

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A round that people really run, for the pictures: the park drive of Central Park with the
 * crossing at 102nd Street. The way is from OpenStreetMap, © its contributors, ODbL.
 */
internal object DemoLoop {
    private const val WAY =
        "1596,2273 1631,2270 1678,2292 1758,2319 1796,2341 1858,2386 1915,2457 1950,2491 " +
            "1983,2515 2046,2549 2099,2590 2123,2619 2135,2642 2145,2669 2160,2728 2163,2753 " +
            "2151,2862 2157,2895 2172,2925 2190,2943 2630,3266 2692,3300 2723,3303 2773,3298 " +
            "2840,3316 2882,3306 2933,3264 2978,3267 3041,3306 3086,3342 3120,3378 3198,3475 " +
            "3223,3497 3247,3504 3314,3495 3432,3522 3446,3461 3444,3416 3434,3393 3395,3333 " +
            "3373,3288 3364,3255 3362,3227 3369,3186 3381,3152 3440,3066 3414,3030 3382,2923 " +
            "3368,2895 3346,2862 3319,2835 3281,2807 3167,2745 3140,2723 3111,2688 3080,2623 " +
            "3048,2590 3011,2578 2948,2583 2923,2575 2905,2562 2883,2529 2849,2427 2823,2374 " +
            "2792,2332 2729,2276 2682,2251 2640,2245 2595,2253 2514,2286 2475,2287 2445,2275 " +
            "2414,2252 2374,2215 2343,2177 2302,2103 2271,2070 2234,2055 2140,2058 2119,2050 " +
            "2090,2028 2066,2001 1984,1880 1880,1773 1806,1646 1772,1609 1739,1591 1711,1585 " +
            "1562,1600 1537,1596 1508,1583 1492,1569 1479,1546 1462,1478 1453,1456 1439,1439 " +
            "1370,1385 1307,1352 1228,1319 1183,1288 1149,1254 1098,1175 1058,1124 1014,1075 " +
            "972,1036 935,1012 901,1003 864,1019 830,1049 775,1129 734,1217 720,1278 720,1330 " +
            "728,1348 753,1377 828,1420 920,1481 946,1506 980,1552 992,1591 991,1637 982,1667 " +
            "960,1714 953,1759 958,1791 982,1840 1008,1871 1073,1909 1095,1928 1114,1956 " +
            "1157,2041 1192,2078 1245,2108 1295,2120 1317,2116 1375,2085 1419,2088 1486,2149 " +
            "1505,2179 1530,2234 1545,2258 1566,2272 1596,2273"

    private val points =
        WAY.split(" ").map { pair ->
            val (north, east) = pair.split(",").map { it.toInt() / 1e5 }
            40.76 + north to -73.99 + east
        }

    /** How far each point is along the way, in metres. */
    private val along =
        points
            .zipWithNext { (a, b), (c, d) -> hypot((c - a) * 111_195, (d - b) * 84_200) }
            .runningFold(0.0, Double::plus)

    val length = along.last()

    /** Latitude and longitude after so many [metres], round after round. */
    fun at(metres: Double): Pair<Double, Double> {
        val rest = metres.mod(length)
        val next = along.indexOfFirst { it > rest }.coerceAtLeast(1)
        val part = (rest - along[next - 1]) / (along[next] - along[next - 1])
        val (a, b) = points[next - 1]
        val (c, d) = points[next]
        return a + (c - a) * part to b + (d - b) * part
    }

    /** The hills there: gentle in the south, the steepest in the north. */
    fun height(metres: Double): Double {
        val a = metres / length * 2 * PI
        return 27 + 7 * sin(a - 0.6) + 6 * sin(3 * a) + 3 * cos(7 * a)
    }
}
