package forge3d.core

import kotlin.math.*

object LowPoly {
    private fun face(m: Mesh, vararg v: Int) { m.f.add(Face(v, Array(v.size) { Vec2(0.0, 0.0) }, 0)) }
    fun rock(seed: Int, radius: Double, roughness: Double): Mesh {
        val rnd = kotlin.random.Random(seed)
        val m = Primitives.create("icosphere", mapOf("subdivisions" to 1, "radius" to 1.0))
        for (i in m.p.indices) m.p[i] = m.p[i].normalized() * (radius * (1 + (rnd.nextDouble() - 0.5) * roughness.coerceIn(0.0, 1.0)))
        return m
    }
    /** Returns the mesh and the number of trunk faces (they come first). Parts are closed and overlap. */
    fun tree(tiers: Int, height: Double, sides: Int): Pair<Mesh, Int> {
        val m = Mesh(); val n = sides.coerceIn(3, 16)
        fun ring(r: Double, y: Double): Int { val s = m.p.size; for (i in 0 until n) { val a = 2 * PI * i / n; m.p.add(Vec3(r * cos(a), y, -r * sin(a))) }; return s }
        val a = ring(height * 0.06, 0.0); val b = ring(height * 0.05, height * 0.3)
        for (i in 0 until n) face(m, a + i, a + (i + 1) % n, b + (i + 1) % n, b + i)
        face(m, *IntArray(n) { a + n - 1 - it }); face(m, *IntArray(n) { b + it })
        val trunk = m.f.size; val t = tiers.coerceIn(1, 6); val step = height * 0.75 / (t + 1)
        for (k in 0 until t) {
            val y = height * 0.25 + k * step; val base = ring(height * 0.3 * (1 - 0.55 * k / t), y)
            val tip = m.p.size; m.p.add(Vec3(0.0, if (k == t - 1) height else y + step * 1.8, 0.0))
            for (i in 0 until n) face(m, base + i, base + (i + 1) % n, tip)
            face(m, *IntArray(n) { base + n - 1 - it })
        }
        return m to trunk
    }
    /** Open surface made of triangles, centred on the origin. */
    fun terrain(seed: Int, size: Double, cells: Int, height: Double): Mesh {
        val n = cells.coerceIn(2, 64); val rnd = kotlin.random.Random(seed); val m = Mesh()
        val coarse = Array(6) { DoubleArray(6) { rnd.nextDouble() } }
        fun noise(u: Double, v: Double): Double {
            val x = u * 4.999; val y = v * 4.999; val i = x.toInt(); val j = y.toInt(); val fx = x - i; val fy = y - j
            return (coarse[i][j] * (1 - fx) + coarse[i + 1][j] * fx) * (1 - fy) + (coarse[i][j + 1] * (1 - fx) + coarse[i + 1][j + 1] * fx) * fy
        }
        for (z in 0..n) for (x in 0..n) m.p.add(Vec3(size * (x.toDouble() / n - 0.5), height * noise(x.toDouble() / n, z.toDouble() / n), size * (z.toDouble() / n - 0.5)))
        for (z in 0 until n) for (x in 0 until n) { val a = z * (n + 1) + x; val c = a + n + 1; face(m, a, c, a + 1); face(m, a + 1, c, c + 1) }
        return m
    }
}
