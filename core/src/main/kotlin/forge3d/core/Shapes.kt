package forge3d.core

import kotlin.math.*

object Shapes {
    private fun face(m: Mesh, mat: Int, vararg v: Int) { m.f.add(Face(v, Array(v.size) { Vec2(0.0, 0.0) }, mat)) }
    /** Insets and/or extrudes each face on its own. inset is a fraction toward the centre. */
    fun individual(m: Mesh, faces: Set<Int>, inset: Double, height: Double) {
        for (i in faces) {
            val f = m.f[i]; val n = m.faceNormal(i); var c = Vec3.ZERO; for (v in f.v) c += m.p[v]; c *= 1.0 / f.v.size
            val top = IntArray(f.v.size) { m.p.add(m.p[f.v[it]].lerp(c, inset) + n * height); m.p.size - 1 }
            for (k in f.v.indices) { val j = (k + 1) % f.v.size; face(m, f.mat, f.v[k], f.v[j], top[j], top[k]) }
            m.f[i] = Face(top, f.uv.copyOf(), f.mat)
        }
    }
    /** Removes two faces and joins their outlines with quads (a tunnel or a handle). */
    fun bridge(m: Mesh, a: Int, b: Int) {
        val x = m.f[a].v; val y = m.f[b].v; val n = x.size
        if (y.size != n || x.any { it in y }) throw ToolError("Pick two separate faces with the same number of corners.")
        val s = (0 until n).minByOrNull { s -> (0 until n).sumOf { (m.p[x[it]] - m.p[y[(s - it + n) % n]]).length() } }!!
        val mat = m.f[a].mat
        m.f.removeAt(maxOf(a, b)); m.f.removeAt(minOf(a, b))
        for (k in 0 until n) face(m, mat, x[k], x[(k + 1) % n], y[(s - k - 1 + 2 * n) % n], y[(s - k + n) % n])
    }
    fun roundedBox(w: Double, h: Double, d: Double, radius: Double, segments: Int): Mesh {
        val half = doubleArrayOf(w / 2, h / 2, d / 2); val s = segments.coerceIn(1, 8)
        if (radius <= 0 || radius >= half.min()) throw ToolError("Radius must be above 0 and below half of the smallest side.")
        val lines = half.map { e -> val inner = e - radius
            (s downTo 0).map { -inner - radius * tan(PI / 4 * it / s) } + (0..s).map { inner + radius * tan(PI / 4 * it / s) } }
        val m = Mesh()
        for (axis in 0..2) for (side in listOf(-1, 1)) {
            val u = (axis + 1) % 3; val v = (axis + 2) % 3; val base = m.p.size; val nu = lines[u].size
            for (b in lines[v]) for (a in lines[u]) {
                val p = DoubleArray(3); p[axis] = side * half[axis]; p[u] = a; p[v] = b
                val c = DoubleArray(3) { p[it].coerceIn(-(half[it] - radius), half[it] - radius) }
                val q = Vec3(c[0], c[1], c[2]); m.p.add(q + (Vec3(p[0], p[1], p[2]) - q).normalized() * radius)
            }
            for (j in 0 until lines[v].size - 1) for (i in 0 until nu - 1) {
                val k = base + j * nu + i
                if (side > 0) face(m, 0, k, k + 1, k + nu + 1, k + nu) else face(m, 0, k, k + nu, k + nu + 1, k + 1)
            }
        }
        m.mergeByDistance(1e-6); return m
    }
    /** Half-ring arch standing on y = 0. */
    fun arch(inner: Double, outer: Double, depth: Double, segments: Int): Mesh {
        if (inner <= 0 || outer <= inner || depth <= 0) throw ToolError("Need 0 < inner < outer and a positive depth.")
        val m = Mesh(); val n = segments.coerceIn(3, 64)
        for (i in 0..n) { val a = PI * i / n
            for ((r, z) in listOf(outer to depth / 2, outer to -depth / 2, inner to -depth / 2, inner to depth / 2)) m.p.add(Vec3(r * cos(a), r * sin(a), z)) }
        for (i in 0 until n) for (k in 0..3) { val a = i * 4 + k; val b = i * 4 + (k + 1) % 4; face(m, 0, a, b, b + 4, a + 4) }
        face(m, 0, 3, 2, 1, 0); face(m, 0, n * 4, n * 4 + 1, n * 4 + 2, n * 4 + 3)
        return m
    }
}
