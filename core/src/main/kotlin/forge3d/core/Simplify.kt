package forge3d.core

import kotlin.math.abs

object Simplify {
    private fun volume(m: Mesh) = m.f.sumOf { f -> (1 until f.v.size - 1).sumOf { m.p[f.v[0]].dot(m.p[f.v[it]].cross(m.p[f.v[it + 1]])) } } / 6.0

    /** Re-triangulates each flat region of a closed mesh. The mesh is only replaced if the result checks out. */
    fun coplanar(m: Mesh) {
        if (MeshCheck.inspect(m)["manifold"] != true) return
        val byEdge = MeshEdit.edgeFaces(m); val normals = m.f.indices.map { m.faceNormal(it) }
        val region = IntArray(m.f.size) { -1 }; val regions = ArrayList<List<Int>>()
        for (s in m.f.indices) {
            if (region[s] >= 0) continue
            val id = regions.size; val list = arrayListOf(s); region[s] = id; var h = 0
            val n = normals[s]; val origin = m.p[m.f[s].v[0]]
            while (h < list.size) {
                val f = m.f[list[h++]]
                for (k in f.v.indices) for (j in byEdge[MeshEdit.key(f.v[k], f.v[(k + 1) % f.v.size])].orEmpty())
                    if (region[j] < 0 && m.f[j].mat == f.mat && normals[j].dot(n) > 1 - 1e-8 && m.f[j].v.all { abs((m.p[it] - origin).dot(n)) < 2e-5 }) { region[j] = id; list.add(j) }
            }
            regions.add(list)
        }
        val locked = HashSet<Int>()
        val outlines = regions.map { list ->
            val half = list.flatMap { i -> val v = m.f[i].v; v.indices.map { v[it] to v[(it + 1) % v.size] } }.toSet()
            val next = HashMap<Int, Int>(); var ok = true
            for ((a, b) in half) if ((b to a) !in half && next.put(a, b) != null) ok = false
            val loops = ArrayList<List<Int>>()
            while (ok && next.isNotEmpty()) {
                val start = next.keys.first(); val loop = ArrayList<Int>(); var v = start
                do { loop.add(v); v = next.remove(v) ?: run { ok = false; start } } while (v != start)
                loops.add(loop)
            }
            if (!ok) list.forEach { locked.addAll(m.f[it].v.toList()) }
            if (ok) loops else null
        }
        // A vertex may go only if every region border through it runs straight on.
        val links = HashMap<Int, MutableSet<Int>>()
        for ((key, faces) in byEdge) if (faces.size == 2 && region[faces[0]] != region[faces[1]]) {
            val v = m.f[faces[0]].v
            for (k in v.indices) { val a = v[k]; val b = v[(k + 1) % v.size]; if (MeshEdit.key(a, b) == key) { links.getOrPut(a) { HashSet() }.add(b); links.getOrPut(b) { HashSet() }.add(a) } }
        }
        fun removable(v: Int): Boolean {
            if (v in locked) return false
            val l = links[v]?.toList() ?: return true
            if (l.size != 2) return false
            val a = (m.p[v] - m.p[l[0]]).normalized(); val b = (m.p[l[1]] - m.p[v]).normalized()
            return a.cross(b).length() < 1e-5 && a.dot(b) > 0
        }
        val out = Mesh(m.p.toMutableList())
        try {
            for ((i, list) in regions.withIndex()) {
                val loops = outlines[i]?.map { l -> l.filter { !removable(it) } }
                if (loops == null || loops.any { it.size < 3 }) { if (outlines[i] != null) return; list.forEach { out.f.add(m.f[it]) }; continue }
                val first = out.f.size
                MeshCheck.fillLoops(out, loops, normals[list[0]], m.f[list[0]].mat)
                val made = out.f.subList(first, out.f.size)
                val flat = MoreModifiers.triangulate(Mesh(out.p, made.toMutableList())).f; made.clear(); out.f.addAll(flat)
            }
        } catch (e: ToolError) { return }
        out.removeUnused()
        val r = MeshCheck.inspect(out)
        if (r["manifold"] != true || r["degenerate_faces"] != 0 || out.triangleCount() >= m.triangleCount() || abs(volume(out) - volume(m)) > 1e-5 * maxOf(1.0, abs(volume(m)))) return
        m.p.clear(); m.p.addAll(out.p); m.f.clear(); m.f.addAll(out.f)
    }

    /** Joins flat neighbouring faces into larger convex polygons. */
    fun mergeConvex(m: Mesh) {
        var again = true
        while (again) {
            again = false
            val by = MeshEdit.edgeFaces(m); val dead = HashSet<Int>(); val used = HashSet<Int>()
            for ((_, fs) in by) {
                if (fs.size != 2 || fs[0] in used || fs[1] in used) continue
                val (i, j) = fs; val a = m.f[i]; val b = m.f[j]; val n = m.faceNormal(i)
                if (a.mat != b.mat || n.dot(m.faceNormal(j)) < 1 - 1e-8) continue
                val k = a.v.indices.firstOrNull { val x = a.v[it]; val y = a.v[(it + 1) % a.v.size]; val p = b.v.indexOf(y); p >= 0 && b.v[(p + 1) % b.v.size] == x } ?: continue
                val y = a.v[(k + 1) % a.v.size]; val x = a.v[k]
                val ring = (1..a.v.size).map { a.v[(k + it) % a.v.size] } + (1 until b.v.size - 1).map { b.v[(b.v.indexOf(x) + it) % b.v.size] }
                if (ring.toSet().size != ring.size || ring.first() != y) continue
                val convex = ring.indices.all { t -> val p = m.p[ring[(t + ring.size - 1) % ring.size]]; val q = m.p[ring[t]]; val r = m.p[ring[(t + 1) % ring.size]]; (q - p).cross(r - q).dot(n) > 1e-9 }
                if (!convex) continue
                m.f[i] = Face(ring.toIntArray(), Array(ring.size) { Vec2(0.0, 0.0) }, a.mat); dead.add(j); used.add(i); used.add(j); again = true
            }
            for (d in dead.sortedDescending()) m.f.removeAt(d)
        }
    }
}
