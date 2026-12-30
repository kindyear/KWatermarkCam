package cn.kindyear.kwatermarkcam.core.enterprise

import kotlin.math.*

data class EnterpriseFence(
    val type: String,
    val center: Pair<Double, Double> = 0.0 to 0.0,
    val radius: Double = 0.0,
    val points: List<Pair<Double, Double>> = emptyList(),
    val maxAccuracy: Double = 100.0,
)

/** Same GCJ-02 geometry as the server; works without a map SDK or network. */
object EnterpriseGeofence {
    fun toGcj02(lng: Double, lat: Double): Pair<Double, Double> {
        if (lng < 72.004 || lng > 137.8347 || lat < .8293 || lat > 55.8271) return lng to lat
        val x = lng - 105
        val y = lat - 35
        fun wave(v: Double) = (20 * sin(6 * v * PI) + 20 * sin(2 * v * PI)) * 2 / 3
        var dy = -100 + 2*x + 3*y + .2*y*y + .1*x*y + .2*sqrt(abs(x)) + wave(x)
        dy += (20*sin(y*PI)+40*sin(y*PI/3))*2/3 + (160*sin(y*PI/12)+320*sin(y*PI/30))*2/3
        var dx = 300+x+2*y+.1*x*x+.1*x*y+.1*sqrt(abs(x)) + wave(x)
        dx += (20*sin(x*PI)+40*sin(x*PI/3))*2/3 + (150*sin(x*PI/12)+300*sin(x*PI/30))*2/3
        val rad = lat*PI/180
        val magic = 1 - .00669342162296594323*sin(rad).pow(2)
        return lng+dx*180/(6378245/sqrt(magic)*cos(rad)*PI) to lat+dy*180/(6378245*(1-.00669342162296594323)/(magic*sqrt(magic))*PI)
    }

    fun contains(fence: EnterpriseFence, longitude: Double, latitude: Double): Boolean {
        val (x,y) = toGcj02(longitude,latitude)
        if (fence.type == "circle") {
            val (cx,cy) = fence.center
            val rad = PI/180
            val a = sin((y-cy)*rad/2).pow(2) + cos(y*rad)*cos(cy*rad)*sin((x-cx)*rad/2).pow(2)
            return 6371008.8*2*atan2(sqrt(a),sqrt(max(0.0,1-a))) <= fence.radius
        }
        if (fence.type != "polygon" || fence.points.size < 3) return false
        var inside = false
        var j = fence.points.lastIndex
        for (i in fence.points.indices) {
            val (ax,ay) = fence.points[j]
            val (bx,by) = fence.points[i]
            val cross = (x-ax)*(by-ay)-(y-ay)*(bx-ax)
            if (abs(cross)<1e-10 && x>=min(ax,bx)-1e-10 && x<=max(ax,bx)+1e-10 && y>=min(ay,by)-1e-10 && y<=max(ay,by)+1e-10) return true
            if ((ay>y)!=(by>y) && x<(bx-ax)*(y-ay)/(by-ay)+ax) inside=!inside
            j=i
        }
        return inside
    }
}
