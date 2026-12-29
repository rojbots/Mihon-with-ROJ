// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import kotlin.math.*

/** Reconstruct a smooth field from undamaged boundary colours. Decline textured edges. */
internal object RojSurfaceRepair {
    // Include disconnected glyphs near the ends of a line. Reject border-connected ink.
    fun extend(rgb: IntArray, w: Int, h: Int, box: IntArray): IntArray {
        val result=box.copyOf()
        val line=box[3]-box[1]
        if (line < 10 || w*h > 650000 || box[2]-box[0] < line) return result
        fun white(c: Int) = min(c ushr 16 and 255,min(c ushr 8 and 255,c and 255)) > 215
        if (rgb.count { white(it) } < rgb.size*0.70f) return result
        fun ink(i: Int): Boolean {
            val c=rgb[i]
            return ((c ushr 16 and 255)+(c ushr 8 and 255)+(c and 255)) < 490
        }
        val stack=IntArray(rgb.size)
        val seen=BooleanArray(rgb.size)
        for (start in rgb.indices) {
            if (seen[start] || !ink(start)) continue
            seen[start]=true
            var n=1
            stack[0]=start
            var left=w
            var top=h
            var right=0
            var bottom=0
            var count=0
            while(n>0) {
                val k=stack[--n]
                val x=k%w
                val y=k/w
                count++
                left=min(left,x)
                right=max(right,x)
                top=min(top,y)
                bottom=max(bottom,y)
                for (v in max(0,y-1)..min(h-1,y+1)) for (u in max(0,x-1)..min(w-1,x+1)) {
                    val z=v*w+u
                    if (!seen[z] && ink(z)) { seen[z]=true; stack[n++]=z }
                }
            }
            if (left<4 || top<4 || right>=w-4 || bottom>=h-4) continue
            val gap=max(box[0]-right,left-box[2])
            if (gap !in 0..line/2 || bottom < box[1] || top > box[3]) continue
            if (bottom-top !in line/6..line || right-left !in 2..line || count < line/2) continue
            result[0]=min(result[0],left)
            result[1]=min(result[1],top)
            result[2]=max(result[2],right+1)
            result[3]=max(result[3],bottom+1)
        }
        return result
    }

    fun reconstruct(rgb: IntArray, w: Int, h: Int, margin: Int): Boolean {
        if (margin < 4 || min(w,h) <= 2*margin || rgb.size != w*h) return false
        val ends = IntArray((w+h)*2) { i ->
            when {
                i < w -> i
                i < w*2 -> (h-1)*w+i-w
                i < w*2+h -> (i-2*w)*w
                else -> (i-2*w-h)*w+w-1
            }
        }
        val result = IntArray(w*h)
        for (shift in intArrayOf(16,8,0)) {
            fun c(i: Int) = rgb[i] ushr shift and 255
            val lo = ends.minOf { c(it) }
            val hi = ends.maxOf { c(it) }
            if (hi-lo > 86) return false
            fun line(start: Int, step: Int, n: Int): FloatArray {
                return FloatArray(n) { k ->
                    var sum = 0
                    for (j in -3..3) sum += c(start+(k+j).coerceIn(0,n-1)*step)
                    sum/7f
                }
            }
            val t=line(0,1,w)
            val b=line((h-1)*w,1,w)
            val l=line(0,w,h)
            val r=line(w-1,w,h)
            for (edge in listOf(t,b,l,r)) {
                for (i in 4 until edge.size) if (abs(edge[i]-edge[i-4]) > 17f) return false
            }
            for (y in 0 until h) {
                val v=y.toFloat()/(h-1)
                val a=t.first()*(1-v)+b.first()*v
                val z=t.last()*(1-v)+b.last()*v
                for (x in 0 until w) {
                    val u=x.toFloat()/(w-1)
                    val k=y*w+x
                    val field=(t[x]*(1-v)+b[x]*v+(l[y]-a)*(1-u)+(r[y]-z)*u)
                        .coerceIn(max(0,lo-24).toFloat(),min(255,hi+36).toFloat())
                    val dist=min(min(x,w-1-x),min(y,h-1-y))
                    if (dist < margin/4 && abs(c(k)-field)>42) return false
                    val q=min(1f,dist*1.6f/margin)
                    val alpha=q*q*(3-2*q)
                    result[k]=result[k] or ((c(k)+(field-c(k))*alpha).roundToInt() shl shift)
                }
            }
        }
        for (i in rgb.indices) rgb[i]=(rgb[i] and -0x1000000) or result[i]
        return true
    }
}
