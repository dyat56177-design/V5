package forge3d.core

import kotlin.math.*

object MoreModifiers {
    /** Ear clipping, so concave faces stay correct. */
    fun triangulate(m: Mesh): Mesh {
        val out = Mesh(m.p.toMutableList())
        for (i in m.f.indices) {
            val f = m.f[i]; val n = m.faceNormal(i)
            val left = f.v.indices.toMutableList()
            fun p(k: Int) = m.p[f.v[k]]
            fun turn(a: Vec3, b: Vec3, c: Vec3) = (b - a).cross(c - a).dot(n)
            fun add(a: Int, b: Int, c: Int) = out.f.add(Face(intArrayOf(f.v[a], f.v[b], f.v[c]), arrayOf(f.uv[a], f.uv[b], f.uv[c]), f.mat))
            while (left.size > 3) {
                val ear = left.indices.firstOrNull { j ->
                    val a = left[(j + left.size - 1) % left.size]; val b = left[j]; val c = left[(j + 1) % left.size]
                    turn(p(a), p(b), p(c)) > 1e-12 && left.none { q -> f.v[q] != f.v[a] && f.v[q] != f.v[b] && f.v[q] != f.v[c] &&
                        turn(p(a), p(b), p(q)) >= 0 && turn(p(b), p(c), p(q)) >= 0 && turn(p(c), p(a), p(q)) >= 0 }
                } ?: break
                add(left[(ear + left.size - 1) % left.size], left[ear], left[(ear + 1) % left.size]); left.removeAt(ear)
            }
            for (k in 1 until left.size - 1) add(left[0], left[k], left[k + 1])
        }
        return out
    }

    /** A frame along every face border, then given thickness. */
    fun wireframe(m: Mesh, thickness: Double): Mesh {
        val t = thickness.coerceIn(0.001, 10.0)
        val out = Mesh(m.p.toMutableList())
        for (f in m.f) {
            var c = Vec3.ZERO; for (v in f.v) c += m.p[v]; c *= 1.0 / f.v.size
            val inner = IntArray(f.v.size) { k ->
                val a = m.p[f.v[k]]
                out.p.add(a.lerp(c, min(0.9, t / max((c - a).length(), 1e-9)))); out.p.size - 1 }
            for (k in f.v.indices) {
                val j = (k + 1) % f.v.size
                out.f.add(Face(intArrayOf(f.v[k], f.v[j], inner[j], inner[k]), Array(4) { Vec2(0.0, 0.0) }, f.mat))
            }
        }
        return MeshOps.solidify(out, t, -1.0)
    }

    /** Revolves a curve profile around Y, rising by [height] over the whole angle. */
    fun screw(profile: List<Vec3>, degrees: Double, height: Double, steps: Int): Mesh {
        val out = Mesh(); val n = steps.coerceIn(3, 512); val size = profile.size
        for (s in 0..n) {
            val a = Math.toRadians(degrees) * s / n
            for (q in profile) out.p.add(Vec3(q.x * cos(a) + q.z * sin(a), q.y + height * s / n, q.z * cos(a) - q.x * sin(a)))
        }
        for (s in 0 until n) for (i in 0 until size - 1) {
            val a = s * size + i; val b = a + size
            out.f.add(Face(intArrayOf(a, a + 1, b + 1, b), Array(4) { Vec2(0.0, 0.0) }, 0))
        }
        out.mergeByDistance(1e-6); Uv.smartProject(out)
        return out
    }
}
