package forge3d.core

/** Edge marks kept as endpoint positions, so they survive vertex index changes. */
object EdgeMarks {
    fun key(m: Mesh, a: Int, b: Int): String = listOf(m.p[a], m.p[b]).map { "${Math.round(it.x * 1e5)},${Math.round(it.y * 1e5)},${Math.round(it.z * 1e5)}" }.sorted().joinToString("|")
    fun edges(m: Mesh, marks: Set<String>): Set<Long> = if (marks.isEmpty()) emptySet() else
        m.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.filter { (a, b) -> key(m, a, b) in marks }.map { (a, b) -> MeshEdit.key(a, b) }.toSet()
}

object Units {
    /** Metres per unit; one scene unit is one metre. */
    fun factor(unit: String): Double = when (unit) { "m" -> 1.0; "cm" -> 0.01; "mm" -> 0.001; else -> throw ToolError("unit is m, cm or mm") }
}
