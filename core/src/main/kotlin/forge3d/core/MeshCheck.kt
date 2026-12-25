package forge3d.core

object MeshCheck {
    fun inspect(m: Mesh): Map<String, Any> {
        val dir = HashMap<Long, MutableList<Boolean>>()
        var tris = 0; var degenerate = 0
        for (f in m.f) {
            tris += f.v.size - 2
            var a = Vec3.ZERO
            for (k in f.v.indices) {
                val i = f.v[k]; val j = f.v[(k + 1) % f.v.size]
                a += (m.p[i] - m.p[f.v[0]]).cross(m.p[j] - m.p[f.v[0]])
                dir.getOrPut(MeshEdit.key(i, j)) { ArrayList() }.add(i < j)
            }
            if (a.length() < 1e-10) degenerate++
        }
        val open = dir.values.count { it.size == 1 }
        val nonManifold = dir.values.count { it.size > 2 }
        val flipped = dir.values.count { it.size == 2 && it[0] == it[1] }
        val used = m.f.flatMap { it.v.toList() }.toSet()
        return linkedMapOf("vertices" to m.p.size, "edges" to dir.size, "faces" to m.f.size, "triangles" to tris,
            "open_edges" to open, "non_manifold_edges" to nonManifold, "inconsistent_winding_edges" to flipped,
            "degenerate_faces" to degenerate,
            "duplicate_faces" to m.f.size - m.f.map { it.v.sorted() }.toSet().size,
            "duplicate_vertices" to m.p.size - m.p.map { Triple(Math.round(it.x * 1e5), Math.round(it.y * 1e5), Math.round(it.z * 1e5)) }.toSet().size,
            "isolated_vertices" to m.p.indices.count { it !in used },
            "manifold" to (m.f.isNotEmpty() && open == 0 && nonManifold == 0 && flipped == 0))
    }

    /** Pairs of triangles that pierce each other. Coplanar overlap is not detected; -1 means too large to check. */
    fun selfIntersections(m: Mesh, limit: Int = 20000): Int {
        if (m.triangleCount() > limit) return -1
        val tris = m.f.flatMap { f -> (1 until f.v.size - 1).map { listOf(m.p[f.v[0]], m.p[f.v[it]], m.p[f.v[it + 1]]) } }
            .sortedBy { t -> t.minOf { it.x } }
        fun pierces(a: Vec3, b: Vec3, t: List<Vec3>): Boolean {
            val e1 = t[1] - t[0]; val e2 = t[2] - t[0]; val d = b - a; val h = d.cross(e2); val det = e1.dot(h)
            if (Math.abs(det) < 1e-12) return false
            val s = a - t[0]; val u = s.dot(h) / det; val q = s.cross(e1); val w = d.dot(q) / det; val x = e2.dot(q) / det
            return u > 1e-7 && w > 1e-7 && u + w < 1 - 1e-7 && x > 1e-7 && x < 1 - 1e-7
        }
        var count = 0
        for (i in tris.indices) {
            val a = tris[i]; val max = a.maxOf { it.x }
            var j = i + 1
            while (j < tris.size && tris[j].minOf { it.x } <= max) {
                val b = tris[j++]
                if ((0..2).any { pierces(a[it], a[(it + 1) % 3], b) || pierces(b[it], b[(it + 1) % 3], a) }) count++
            }
        }
        return count
    }

    /** Removes T-junctions: splits open edges at boundary vertices lying on them. Meant for convex faces (CSG output). */
    fun stitch(m: Mesh) {
        val half = m.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.toSet()
        val open = half.filter { (a, b) -> (b to a) !in half }.toSet()
        val border = open.flatMap { listOf(it.first, it.second) }.toSet()
        for (i in m.f.indices) {
            val f = m.f[i]; val ring = ArrayList<Int>()
            for (k in f.v.indices) {
                val a = f.v[k]; val b = f.v[(k + 1) % f.v.size]; ring.add(a)
                if ((a to b) !in open) continue
                val d = m.p[b] - m.p[a]; val len2 = d.dot(d)
                ring.addAll(border.map { it to (m.p[it] - m.p[a]).dot(d) / len2 }
                    .filter { (v, t) -> v != a && v != b && t > 0.0 && t < 1.0 && (m.p[a].lerp(m.p[b], t) - m.p[v]).length() < 2e-5 }
                    .sortedBy { it.second }.map { it.first })
            }
            if (ring.size == f.v.size) continue
            // Fan from the centre so collinear points never create zero-area triangles.
            var c = Vec3.ZERO; for (v in ring) c += m.p[v]
            val centre = m.p.size; m.p.add(c * (1.0 / ring.size))
            for (k in ring.indices) {
                val t = Face(intArrayOf(centre, ring[k], ring[(k + 1) % ring.size]), Array(3) { Vec2(0.0, 0.0) }, f.mat)
                if (k == 0) m.f[i] = t else m.f.add(t)
            }
        }
    }

    /** Closes the cut left on a plane. Refuses open loops; holes are bridged and triangulated. */
    fun cap(m: Mesh, point: Vec3, normal: Vec3): Int {
        val n = normal.normalized()
        val on = m.p.map { Math.abs((it - point).dot(n)) < 1e-6 }
        val half = m.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.toSet()
        val next = HashMap<Int, Int>()
        for ((a, b) in half) if (on[a] && on[b] && (b to a) !in half)
            if (next.put(b, a) != null) throw ToolError("Cannot cap: cut outline touches itself.")
        val loops = ArrayList<List<Int>>()
        while (next.isNotEmpty()) {
            val start = next.keys.first(); val loop = ArrayList<Int>(); var v = start
            do { loop.add(v); v = next.remove(v) ?: throw ToolError("Cannot cap: cut outline is open.") } while (v != start)
            loops.add(loop)
        }
        fillLoops(m, loops, n, 0)
        return loops.size
    }

    /** Adds faces for outlines in one plane; outlines inside another become holes. */
    fun fillLoops(m: Mesh, loops: List<List<Int>>, n: Vec3, mat: Int) {
        val u = n.cross(if (Math.abs(n.x) < 0.9) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)).normalized()
        val w = n.cross(u)
        fun uv(i: Int) = Vec2(m.p[i].dot(u), m.p[i].dot(w))
        fun inside(q: Vec2, loop: List<Int>): Boolean {
            var r = false
            for (k in loop.indices) {
                val a = uv(loop[k]); val b = uv(loop[(k + 1) % loop.size])
                if ((a.v > q.v) != (b.v > q.v) && q.u < a.u + (q.v - a.v) / (b.v - a.v) * (b.u - a.u)) r = !r
            }
            return r
        }
        val parents = loops.indices.map { i -> loops.indices.filter { j -> i != j && inside(uv(loops[i][0]), loops[j]) } }
        fun side(a: Vec2, b: Vec2, c: Vec2) = (b.u - a.u) * (c.v - a.v) - (b.v - a.v) * (c.u - a.u)
        fun crosses(a: Int, b: Int, ring: List<Int>) = ring.indices.any { k ->
            val c = uv(ring[k]); val d = uv(ring[(k + 1) % ring.size])
            side(uv(a), uv(b), c) * side(uv(a), uv(b), d) < 0 && side(c, d, uv(a)) * side(c, d, uv(b)) < 0 }
        for (i in loops.indices) {
            if (parents[i].size % 2 == 1) continue
            val holes = loops.indices.filter { parents[it].size == parents[i].size + 1 && i in parents[it] }.map { loops[it] }
                .sortedByDescending { h -> h.maxOf { uv(it).u } }
            var ring = loops[i]
            for ((n0, h) in holes.withIndex()) {
                val at = h.indices.maxByOrNull { uv(h[it]).u }!!; val from = h[at]
                val k = ring.indices.sortedBy { (m.p[ring[it]] - m.p[from]).length() }
                    .firstOrNull { c -> !crosses(from, ring[c], ring) && holes.drop(n0).none { crosses(from, ring[c], it) } }
                    ?: throw ToolError("Cannot cap this hollow outline.")
                ring = ring.take(k + 1) + h.drop(at) + h.take(at + 1) + ring.drop(k)
            }
            val face = Face(ring.toIntArray(), ring.map { uv(it) }.toTypedArray(), mat)
            if (holes.isEmpty()) { m.f.add(face); continue }
            val tris = MoreModifiers.triangulate(Mesh(m.p.toMutableList(), mutableListOf(face))).f.map { it.v.toList() }.toMutableList()
            // A sliver with three points in line is removed by flipping its long edge with the neighbour.
            fun flat(t: List<Int>) = (m.p[t[1]] - m.p[t[0]]).cross(m.p[t[2]] - m.p[t[0]]).length() < 1e-10
            repeat(tris.size) {
                val i = tris.indexOfFirst { flat(it) }
                if (i >= 0) {
                    val t = tris[i]; val k = (0..2).maxByOrNull { (m.p[t[(it + 1) % 3]] - m.p[t[it]]).length() }!!
                    val x = t[k]; val y = t[(k + 1) % 3]; val z = t[(k + 2) % 3]
                    val j = tris.indices.firstOrNull { j -> j != i && (0..2).any { tris[j][it] == y && tris[j][(it + 1) % 3] == x } }
                    if (j != null) { val d = tris[j].first { it != x && it != y }; tris[i] = listOf(y, z, d); tris[j] = listOf(z, x, d) }
                }
            }
            for (t in tris) m.f.add(Face(t.toIntArray(), t.map { uv(it) }.toTypedArray(), mat))
        }
    }
}
