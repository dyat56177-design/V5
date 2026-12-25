package forge3d.core

object Knife {
    /** Cuts faces along a polyline projected in [view]. through = false only cuts faces that look against the view. */
    fun cut(m: Mesh, path: List<Vec3>, view: Vec3, through: Boolean): Int {
        var total = 0
        for (s in 0 until path.size - 1) {
            val p = path[s]; val d = path[s + 1] - p; val dir = view.normalized()
            val flat = d - dir * d.dot(dir); val len2 = flat.dot(flat)
            if (len2 < 1e-12) throw ToolError("A knife segment is parallel to the view direction.")
            val n = flat.cross(dir).normalized()
            val side = m.p.map { (it - p).dot(n) }
            val chosen = m.f.indices.filter { through || m.faceNormal(it).dot(dir) < -1e-6 }
            val cuts = HashMap<Long, Int>(); val marked = HashSet<Int>()
            fun within(q: Vec3) = (q - p).dot(flat) / len2 in -1e-9..1.000000001
            for (i in chosen) {
                val v = m.f[i].v
                for (k in v.indices) {
                    val a = v[k]; val b = v[(k + 1) % v.size]
                    if (Math.abs(side[a]) < 1e-7) { if (within(m.p[a])) marked.add(a); continue }
                    if (side[a] * side[b] >= 0 || Math.abs(side[b]) < 1e-7 || MeshEdit.key(a, b) in cuts) continue
                    val q = m.p[a].lerp(m.p[b], side[a] / (side[a] - side[b]))
                    if (within(q)) { cuts[MeshEdit.key(a, b)] = m.p.size; marked.add(m.p.size); m.p.add(q) }
                }
            }
            // Every face sharing a cut edge receives the new vertex, so no gaps open up.
            val targets = chosen.toSet(); val count = m.f.size
            for (i in 0 until count) {
                val f = m.f[i]; val ring = ArrayList<Int>(); val uv = ArrayList<Vec2>()
                for (k in f.v.indices) {
                    val j = (k + 1) % f.v.size; ring.add(f.v[k]); uv.add(f.uv[k])
                    val c = cuts[MeshEdit.key(f.v[k], f.v[j])] ?: continue
                    val t = (m.p[c] - m.p[f.v[k]]).length() / (m.p[f.v[j]] - m.p[f.v[k]]).length()
                    ring.add(c); uv.add(Vec2(f.uv[k].u + (f.uv[j].u - f.uv[k].u) * t, f.uv[k].v + (f.uv[j].v - f.uv[k].v) * t))
                }
                val at = ring.indices.filter { ring[it] in marked }; val size = ring.size
                if (i in targets && at.size == 2 && at[1] - at[0] > 1 && size - (at[1] - at[0]) > 1) {
                    fun part(ks: List<Int>) = Face(ks.map { ring[it] }.toIntArray(), ks.map { uv[it] }.toTypedArray(), f.mat)
                    m.f[i] = part((at[0]..at[1]).toList()); m.f.add(part((at[1] until size).toList() + (0..at[0]).toList())); total++
                } else if (size != f.v.size) m.f[i] = Face(ring.toIntArray(), uv.toTypedArray(), f.mat)
            }
        }
        return total
    }
    /** Extrudes a polyline by [offset]. A closed outline becomes a capped solid. */
    fun extrudeCurve(points: List<Vec3>, offset: Vec3, closed: Boolean): Mesh {
        val n = points.size
        if (n < (if (closed) 3 else 2) || offset.length() < 1e-9) throw ToolError("Need enough points and a non-zero offset.")
        val m = Mesh((points + points.map { it + offset }).toMutableList())
        fun face(v: IntArray) = m.f.add(Face(v, Array(v.size) { Vec2(0.0, 0.0) }, 0))
        for (i in 0 until (if (closed) n else n - 1)) { val j = (i + 1) % n; face(intArrayOf(i, j, n + j, n + i)) }
        if (!closed) return m
        face(IntArray(n) { n - 1 - it }); face(IntArray(n) { n + it })
        if (m.signedVolume() < 0) m.f.forEach { it.v.reverse() }
        return MoreModifiers.triangulate(m)
    }
}
