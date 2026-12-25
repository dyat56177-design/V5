package forge3d.core

object FaceOps {
    private fun uv0(n: Int) = Array(n) { Vec2(0.0, 0.0) }
    fun poke(m: Mesh, faces: Set<Int>) {
        for (i in faces) {
            val f = m.f[i]; var c = Vec3.ZERO; var u = 0.0; var w = 0.0
            for (k in f.v.indices) { c += m.p[f.v[k]]; u += f.uv[k].u; w += f.uv[k].v }
            val s = 1.0 / f.v.size; val id = m.p.size; m.p.add(c * s)
            for (k in f.v.indices) {
                val j = (k + 1) % f.v.size
                val t = Face(intArrayOf(f.v[k], f.v[j], id), arrayOf(f.uv[k], f.uv[j], Vec2(u * s, w * s)), f.mat)
                if (k == 0) m.f[i] = t else m.f.add(t)
            }
        }
    }
    fun duplicate(m: Mesh, faces: Set<Int>): List<Int> {
        val map = HashMap<Int, Int>()
        return faces.map { i ->
            val f = m.f[i]
            m.f.add(Face(IntArray(f.v.size) { k -> map.getOrPut(f.v[k]) { m.p.add(m.p[f.v[k]]); m.p.size - 1 } }, f.uv.copyOf(), f.mat))
            m.f.size - 1
        }
    }
    fun fillHoles(m: Mesh): Int {
        val half = m.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.toSet()
        val next = HashMap<Int, Int>()
        for ((a, b) in half) if ((b to a) !in half && next.put(b, a) != null) throw ToolError("Cannot fill: two holes share a vertex.")
        val existing = m.f.map { it.v.toSet() }.toSet()
        var n = 0
        while (next.isNotEmpty()) {
            val start = next.keys.first(); val loop = ArrayList<Int>(); var v = start
            do { loop.add(v); v = next.remove(v) ?: throw ToolError("Cannot fill: open outline.") } while (v != start)
            if (loop.toSet() in existing) continue
            m.f.add(Face(loop.toIntArray(), uv0(loop.size), 0)); n++
        }
        return n
    }
    /** Splits the face that holds both vertices along the line between them. */
    fun connect(m: Mesh, a: Int, b: Int) {
        for (i in m.f.indices) {
            val f = m.f[i]; val x = f.v.indexOf(a); val y = f.v.indexOf(b); val n = f.v.size
            if (x < 0 || y < 0 || (x - y + n) % n == 1 || (y - x + n) % n == 1 || x == y) continue
            fun part(from: Int, to: Int): Face {
                val ks = generateSequence(from) { if (it == to) null else (it + 1) % n }.toList()
                return Face(ks.map { f.v[it] }.toIntArray(), ks.map { f.uv[it] }.toTypedArray(), f.mat)
            }
            m.f[i] = part(x, y); m.f.add(part(y, x)); return
        }
        throw ToolError("Pick two non-adjacent vertices of the same face.")
    }
    private fun area(m: Mesh, i: Int): Double { val v = m.f[i].v; var n = Vec3.ZERO; for (k in 1 until v.size - 1) n += (m.p[v[k]] - m.p[v[0]]).cross(m.p[v[k + 1]] - m.p[v[0]]); return n.length() / 2 }
    /** Detaches faces along the edges. A vertex is copied once for each separate fan of faces around it. */
    fun edgeSplit(m: Mesh, edges: Set<Long>): Int {
        val byEdge = MeshEdit.edgeFaces(m); var made = 0
        val around = HashMap<Int, MutableList<Int>>()
        m.f.forEachIndexed { i, f -> f.v.forEach { around.getOrPut(it) { ArrayList() }.add(i) } }
        val touched = byEdge.filterKeys { it in edges }.values.flatten().flatMap { m.f[it].v.toList() }.toSet()
        val original = m.f.map { it.v.copyOf() }
        for (v in touched) {
            val left = around[v]!!.toMutableSet(); var first = true
            while (left.isNotEmpty()) {
                val group = arrayListOf(left.first()); left.remove(group[0]); var h = 0
                while (h < group.size) {
                    val o = original[group[h++]]
                    for (k in o.indices) {
                        val a = o[k]; val b = o[(k + 1) % o.size]; val key = MeshEdit.key(a, b)
                        if ((a != v && b != v) || key in edges) continue
                        for (j in byEdge[key].orEmpty()) if (left.remove(j)) group.add(j)
                    }
                }
                if (first) { first = false; continue }
                val copy = m.p.size; m.p.add(m.p[v]); made++
                for (i in group) m.f[i].v[original[i].indexOf(v)] = copy
            }
        }
        return made
    }
    /** Moves the vertices of the faces along their averaged normals. */
    fun offset(m: Mesh, faces: Set<Int>, distance: Double) {
        val n = HashMap<Int, Vec3>()
        for (i in faces) { val fn = m.faceNormal(i); for (v in m.f[i].v) n[v] = (n[v] ?: Vec3.ZERO) + fn }
        for ((v, d) in n) m.p[v] = m.p[v] + d.normalized() * distance
    }
    fun adjust(m: Mesh, sel: Set<Int>, mode: String): Set<Int> = when (mode) {
        "grow" -> { val v = sel.flatMap { m.f[it].v.toList() }.toSet(); m.f.indices.filter { i -> m.f[i].v.any { it in v } }.toSet() }
        "shrink" -> { val v = m.f.indices.filter { it !in sel }.flatMap { m.f[it].v.toList() }.toSet(); sel.filter { i -> m.f[i].v.none { it in v } }.toSet() }
        "invert" -> m.f.indices.filter { it !in sel }.toSet()
        "similar_normal" -> { val n = sel.map { m.faceNormal(it) }; m.f.indices.filter { i -> n.any { it.dot(m.faceNormal(i)) > 0.999 } }.toSet() }
        "similar_area" -> { val a = sel.map { area(m, it) }; m.f.indices.filter { i -> val x = area(m, i); a.any { Math.abs(it - x) <= 0.01 * it } }.toSet() }
        "similar_material" -> { val k = sel.map { m.f[it].mat }.toSet(); m.f.indices.filter { m.f[it].mat in k }.toSet() }
        else -> throw ToolError("Unknown selection mode")
    }
}
