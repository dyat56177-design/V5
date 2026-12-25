package forge3d.core

import kotlin.math.*

/** Holes and pockets whose rim bevel is built into the cutter, so no bevel pass is needed afterwards. */
object Machining {
    /** Cuts down from the top (+Y, local) of [target]. depth <= 0 or beyond the thickness goes right through. */
    fun cut(target: Mesh, outline: (Double) -> List<Pair<Double, Double>>, x: Double, z: Double, depth: Double, bevel: Double, steps: Int): Mesh {
        if (target.f.isEmpty()) throw ToolError("The object has no faces.")
        val top = target.p.maxOf { it.y }; val bottom = target.p.minOf { it.y }
        val through = depth <= 0.0 || depth >= top - bottom
        val room = if (through) (top - bottom) / 2 else depth
        if (bevel < 0 || bevel >= room) throw ToolError("Bevel must be smaller than the cut depth (half the thickness for a through hole).")
        val e = max(0.01, (top - bottom) * 0.05)
        // Each entry is (outward offset, height), listed from top to bottom.
        val profile = ArrayList<Pair<Double, Double>>()
        val rim = if (bevel == 0.0) emptyList() else (0..steps.coerceIn(1, 8)).map { val a = PI / 2 * it / steps.coerceIn(1, 8); bevel * (1 - sin(a)) to bevel * (1 - cos(a)) }
        if (rim.isEmpty()) profile.add(0.0 to top + e) else { profile.add(bevel + e to top + e); rim.forEach { profile.add(it.first to top - it.second) } }
        if (!through) profile.add(0.0 to top - depth)
        else if (rim.isEmpty()) profile.add(0.0 to bottom - e)
        else { rim.asReversed().forEach { profile.add(it.first to bottom + it.second) }; profile.add(bevel + e to bottom - e) }
        val cutter = Mesh(); var n = 0
        for ((off, y) in profile) { val ring = outline(off); n = ring.size; for ((px, pz) in ring) cutter.p.add(Vec3(x + px, y, z + pz)) }
        fun face(v: IntArray) = cutter.f.add(Face(v, Array(v.size) { Vec2(0.0, 0.0) }, 0))
        for (i in 0 until profile.size - 1) for (j in 0 until n) { val k = (j + 1) % n; face(intArrayOf(i * n + j, (i + 1) * n + j, (i + 1) * n + k, i * n + k)) }
        face(IntArray(n) { it }); face(IntArray(n) { (profile.size - 1) * n + n - 1 - it })
        val result = try { Csg.boolean(target, cutter, "difference") } catch (ex: IllegalArgumentException) { throw ToolError(ex.message ?: "Cut failed.") }
        if (MeshCheck.inspect(target)["manifold"] == true && MeshCheck.inspect(result)["manifold"] != true) throw ToolError("Cut cancelled: it would break the mesh. Move it slightly or use fewer rim segments.")
        return result
    }
    fun circle(radius: Double, segments: Int): (Double) -> List<Pair<Double, Double>> {
        if (radius <= 0) throw ToolError("Radius must be positive.")
        return { off -> (0 until segments).map { val a = 2 * PI * it / segments; (radius + off) * cos(a) to -(radius + off) * sin(a) } }
    }
    fun rectangle(width: Double, length: Double): (Double) -> List<Pair<Double, Double>> {
        if (width <= 0 || length <= 0) throw ToolError("Width and length must be positive.")
        return { off -> val w = width / 2 + off; val l = length / 2 + off; listOf(w to l, w to -l, -w to -l, -w to l) }
    }
}
