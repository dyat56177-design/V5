package forge3d.core

import kotlin.math.max
import kotlin.math.min

class ToolError(msg: String) : Exception(msg)

/** Platform services supplied by the host app (file system, image decoding, networking). */
interface Host {
    fun saveProject(editor: Editor, name: String?): JObj
    fun projectInfo(editor: Editor): JObj
    fun export(editor: Editor, format: String, name: String?): JObj
    /** Decode [bytes] (or download [url]) and register a texture asset in the scene. */
    fun importTexture(editor: Editor, name: String, bytes: ByteArray?, url: String?): TextureAsset
    fun textureBytes(id: String): ByteArray?
}

object NoHost : Host {
    private fun na(): Nothing = throw ToolError("This operation needs the Android host and is not available here.")
    override fun saveProject(editor: Editor, name: String?): JObj = na()
    override fun projectInfo(editor: Editor): JObj = mapOf("name" to "unsaved", "objects" to editor.scene.objects.size)
    override fun export(editor: Editor, format: String, name: String?): JObj = na()
    override fun importTexture(editor: Editor, name: String, bytes: ByteArray?, url: String?): TextureAsset = na()
    override fun textureBytes(id: String): ByteArray? = null
}

object Colors {
    fun parse(v: Any?): FloatArray {
        if (v is List<*> && v.size >= 3) return floatArrayOf(v[0].asDouble().toFloat().coerceIn(0f, 1f), v[1].asDouble().toFloat().coerceIn(0f, 1f), v[2].asDouble().toFloat().coerceIn(0f, 1f))
        val s = (v as? String)?.trim()?.removePrefix("#") ?: throw ToolError("Color must be '#RRGGBB' or [r,g,b] in 0..1")
        val h = if (s.length == 3) s.map { "$it$it" }.joinToString("") else s
        if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) throw ToolError("Invalid color '$v'. Use '#RRGGBB'.")
        val n = h.toInt(16)
        return floatArrayOf((n shr 16 and 255) / 255f, (n shr 8 and 255) / 255f, (n and 255) / 255f)
    }
    fun hex(c: FloatArray) = "#" + c.take(3).joinToString("") { String.format(java.util.Locale.ROOT, "%02x", (it * 255f + .5f).toInt().coerceIn(0, 255)) }
}

/** The editing core: owns the scene, selection and undo history. Used by the UI and by MCP tool calls alike. */
class Editor(var scene: Scene = Scene.default(), var host: Host = NoHost) {
    var selected: String? = null
    val faceSel = LinkedHashSet<Int>()
    val vertSel = LinkedHashSet<Int>()
    val edgeSel = LinkedHashSet<Long>()
    fun clearSelection() { faceSel.clear(); vertSel.clear(); edgeSel.clear() }
    var revision = 0; private set
    var dirty = false
    var projectName = "Untitled"

    private class Snap(val label: String, val json: String)
    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    private val limit = 60

    fun touch() { revision++; dirty = true }
    fun checkpoint(label: String) {
        undoStack.addLast(Snap(label, SceneJson.write(scene, selected)))
        while (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear(); touch()
    }
    /** Runs [block] as one undo step; on any failure the scene is rolled back untouched. */
    fun <T> atomic(label: String, block: () -> T): T {
        val undo = undoStack.toList(); val redo = redoStack.toList(); val snap = Snap(label, SceneJson.write(scene, selected)); val rev = revision
        fun history(u: List<Snap>, r: List<Snap>) { undoStack.clear(); undoStack.addAll(u); redoStack.clear(); redoStack.addAll(r) }
        try {
            val result = block()
            if (revision != rev) { history((undo + snap).takeLast(limit), emptyList()) }
            return result
        } catch (e: Throwable) { if (revision != rev) restore(snap); history(undo, redo); throw e }
    }
    fun addCurve(name: String, points: List<Vec3>, params: JObj): SceneObject {
        checkpoint("Add curve")
        val o = scene.addObject(name, Mesh()); o.mesh.p.addAll(points)
        o.modifiers.add(Modifier(scene.newId("mod"), "curve", true, Curve.defaults().also { d -> params.forEach { (k, v) -> if (k in d && v != null) d[k] = v } }))
        select(o.id); return o
    }
    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()
    fun history(): List<String> = undoStack.map { it.label }
    fun undo(): Boolean {
        val s = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(Snap(s.label, SceneJson.write(scene, selected))); restore(s); return true
    }
    fun redo(): Boolean {
        val s = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(Snap(s.label, SceneJson.write(scene, selected))); restore(s); return true
    }
    private fun restore(s: Snap) {
        val (sc, sel) = SceneJson.read(s.json); scene = sc
        selected = sel?.takeIf { scene.objects.containsKey(it) }; clearSelection(); touch()
    }
    fun load(sc: Scene, sel: String?) { scene = sc; selected = sel?.takeIf { sc.objects.containsKey(it) }; clearSelection(); undoStack.clear(); redoStack.clear(); revision++; dirty = false }

    // ---------- lookup ----------
    fun obj(ref: String?): SceneObject =
        (ref?.let { scene.findObject(it) }) ?: throw ToolError("Object not found: '${ref ?: "null"}'. Use list_objects to see valid ids.")
    fun editable(ref: String?): SceneObject { val o = obj(ref); if (o.locked) throw ToolError("Object '${o.name}' is locked."); return o }
    fun selectedObject(): SceneObject? = selected?.let { scene.objects[it] }

    fun select(id: String?, faces: Collection<Int>? = null) {
        selected = id?.let { obj(it).id }; clearSelection(); if (faces != null) faceSel.addAll(faces); revision++
    }

    fun resolveFaces(o: SceneObject, spec: Any?): Set<Int> {
        val n = o.mesh.f.size
        val res: Set<Int> = when (spec) {
            null -> if (faceSel.isNotEmpty() && selected == o.id) faceSel.toSet() else (0 until n).toSet()
            is String -> when (spec.lowercase()) {
                "all" -> (0 until n).toSet()
                "selected" -> faceSel.toSet()
                "none" -> emptySet()
                "+x", "-x", "+y", "-y", "+z", "-z" -> {
                    val ax = "xyz".indexOf(spec[1].lowercaseChar()); val sg = if (spec[0] == '+') 1.0 else -1.0
                    (0 until n).filter { o.mesh.faceNormal(it).axis(ax) * sg > 0.7 }.toSet()
                }
                else -> throw ToolError("Unknown face selector '$spec'. Use an index list, 'all', 'selected', or '+x','-x','+y','-y','+z','-z'.")
            }
            is List<*> -> spec.map { it.asInt(-1) }.toSet()
            else -> throw ToolError("Invalid faces value.")
        }
        for (i in res) if (i < 0 || i >= n) throw ToolError("Face index $i out of range (mesh has $n faces).")
        return res
    }

    // ---------- scene ----------
    fun addPrimitive(type: String, params: JObj = emptyMap(), name: String? = null, position: Vec3? = null): SceneObject {
        val mesh = try { Primitives.create(type, params) } catch (e: IllegalArgumentException) { throw ToolError(e.message ?: "Invalid primitive") }
        checkpoint("Add ${type.replace('_', ' ')}")
        val o = scene.addObject(name ?: type.split('_').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }, mesh)
        position?.let { o.transform.position = it }
        if (type == "cable" || type == "spring" || type == "pipe" || type == "spiral" || type == "rounded_rect") o.modifiers.add(Modifier("curve_${o.id}", "curve", true,
            Curve.defaults().also { d -> if (type == "pipe") { d["radius"] = 0.1; d["wall"] = 0.025 }; if (type == "rounded_rect") { d["closed"] = true; d["smooth"] = false; d["radius"] = 0.02 }; if (type == "spiral") d["radius"] = 0.02; params.forEach { (k, v) -> if (k in d) d[k] = v } }))
        select(o.id); return o
    }

    fun setTransform(id: String?, pos: Vec3? = null, rot: Vec3? = null, scl: Vec3? = null, relative: Boolean = false) {
        val o = editable(id); checkpoint("Transform ${o.name}")
        val t = o.transform
        if (pos != null) t.position = if (relative) t.position + pos else pos
        if (rot != null) t.rotation = if (relative) t.rotation + rot else rot
        if (scl != null) t.scale = if (relative) Vec3(t.scale.x * scl.x, t.scale.y * scl.y, t.scale.z * scl.z) else scl
    }

    fun duplicate(id: String?, offset: Vec3 = Vec3(0.5, 0.0, 0.5)): SceneObject {
        val src = obj(id); checkpoint("Duplicate ${src.name}")
        val o = scene.addObject(src.name, src.mesh.copy(), src.kind)
        o.transform.position = src.transform.position + offset; o.transform.rotation = src.transform.rotation; o.transform.scale = src.transform.scale
        o.materials.addAll(src.materials); o.parent = src.parent; o.collection = src.collection; o.smooth = src.smooth
        for (m in src.modifiers) o.modifiers.add(Modifier(scene.newId("mod"), m.type, m.enabled, LinkedHashMap(m.params)))
        select(o.id); return o
    }

    fun deleteObject(id: String?) { val o = obj(id); checkpoint("Delete ${o.name}"); scene.deleteObject(o.id); if (selected == o.id || selected !in scene.objects) select(null) }
    fun rename(id: String?, name: String) { val o = editable(id); if (name.isBlank()) throw ToolError("Name cannot be empty."); checkpoint("Rename ${o.name}"); o.name = scene.uniqueName(name.trim(), scene.objects.values.filter { it !== o }.map { it.name }) }
    fun setVisible(id: String?, v: Boolean) { val o = obj(id); checkpoint("Visibility"); o.visible = v }
    fun setLocked(id: String?, v: Boolean) { val o = obj(id); checkpoint("Lock"); o.locked = v }
    fun setSmooth(id: String?, v: Boolean) { val o = editable(id); checkpoint("Shading"); o.smooth = v }

    fun setParent(id: String?, parent: String?) {
        val o = editable(id); val p = parent?.let { obj(it) }
        if (p != null && scene.wouldCycle(o.id, p.id)) throw ToolError("Cannot parent an object to its own descendant.")
        checkpoint("Parent ${o.name}"); o.parent = p?.id
    }

    fun group(ids: List<String>): SceneObject {
        val objs = ids.map { obj(it) }; if (objs.isEmpty()) throw ToolError("Nothing to group.")
        checkpoint("Group")
        val g = scene.addObject("Group", Mesh(), "empty")
        g.transform.position = objs.fold(Vec3.ZERO) { a, b -> a + b.transform.position } / objs.size.toDouble()
        for (o in objs) { o.transform.position = o.transform.position - g.transform.position; o.parent = g.id }
        select(g.id); return g
    }

    fun ungroup(id: String?) {
        val g = obj(id); checkpoint("Ungroup")
        for (c in scene.children(g.id)) { c.transform.position = g.transform.position + c.transform.position; c.parent = g.parent }
        scene.objects.remove(g.id); select(null)
    }

    fun createCollection(name: String, parent: String? = null): SceneCollection {
        if (parent != null && scene.collections[parent] == null) throw ToolError("Parent collection not found: $parent")
        checkpoint("Create collection")
        val c = SceneCollection(scene.newId("col"), scene.uniqueName(name.ifBlank { "Collection" }, scene.collections.values.map { it.name }), parent)
        scene.collections[c.id] = c; return c
    }
    fun renameCollection(id: String, name: String) { val c = scene.collections[id] ?: throw ToolError("Collection not found: $id"); checkpoint("Rename collection"); c.name = name }
    fun deleteCollection(id: String) { if (scene.collections[id] == null) throw ToolError("Collection not found: $id"); checkpoint("Delete collection"); scene.deleteCollection(id) }
    fun moveToCollection(objId: String?, col: String?) {
        val o = obj(objId); if (col != null && scene.collections[col] == null) throw ToolError("Collection not found: $col")
        checkpoint("Move to collection"); o.collection = col
    }

    // ---------- mesh editing ----------
    private fun meshEdit(id: String?, label: String, block: (SceneObject) -> Unit): SceneObject {
        val o = editable(id); if (o.kind != "mesh") throw ToolError("'${o.name}' is not a mesh.")
        checkpoint(label); block(o); return o
    }
    /** For operations that only make sense on surfaces; on a curve they would destroy the control points. */
    private fun surfaceEdit(id: String?, label: String, block: (SceneObject) -> Unit): SceneObject {
        val o = editable(id); if (o.mesh.f.isEmpty()) throw ToolError("'${o.name}' is a curve. Apply its curve modifier first.")
        return meshEdit(o.id, label, block)
    }
    private fun keepSelection(o: SceneObject, faces: Set<Int>) { selected = o.id; faceSel.clear(); faceSel.addAll(faces) }
    fun extrude(id: String?, faces: Set<Int>, dist: Double, dir: Vec3? = null) = meshEdit(id, "Extrude") { o -> if (faces.isEmpty()) throw ToolError("No faces selected."); MeshOps.extrude(o.mesh, faces, dist, dir); keepSelection(o, faces) }
    fun inset(id: String?, faces: Set<Int>, t: Double, depth: Double) = meshEdit(id, "Inset") { o -> if (faces.isEmpty()) throw ToolError("No faces selected."); MeshOps.inset(o.mesh, faces, t, depth); keepSelection(o, faces) }
    fun subdivide(id: String?, levels: Int, smooth: Boolean) = surfaceEdit(id, "Subdivide") { o -> o.mesh = MeshOps.subdivide(o.mesh, levels, smooth, o.creases); faceSel.clear() }
    fun mirror(id: String?, axis: Int, merge: Boolean) = surfaceEdit(id, "Mirror") { o -> o.mesh.mirror(axis, merge) ; faceSel.clear() }
    fun mergeByDistance(id: String?, d: Double): Int { var n = 0; meshEdit(id, "Merge by distance") { o -> n = o.mesh.mergeByDistance(d); faceSel.clear() }; return n }
    fun flipNormals(id: String?, faces: Set<Int>) = meshEdit(id, "Flip normals") { o -> o.mesh.flipFaces(faces) }
    fun recalcNormals(id: String?) = meshEdit(id, "Recalculate normals") { o -> o.mesh.recalcNormals() }
    fun deleteFaces(id: String?, faces: Set<Int>) = meshEdit(id, "Delete faces") { o -> o.mesh.deleteFaces(faces); faceSel.clear() }
    fun separate(id: String?, faces: Set<Int>): SceneObject {
        val src = editable(id); if (faces.isEmpty() || faces.size >= src.mesh.f.size) throw ToolError("Select some (not all) faces to separate.")
        checkpoint("Separate")
        val m = src.mesh.separate(faces)
        val o = scene.addObject(src.name, m); o.transform.position = src.transform.position; o.transform.rotation = src.transform.rotation; o.transform.scale = src.transform.scale
        o.materials.addAll(src.materials); faceSel.clear(); select(o.id); return o
    }
    /** Bakes the scale (or, with [all], position + rotation + scale) into the mesh. */
    fun applyTransform(id: String?, all: Boolean = false) = meshEdit(id, "Apply transform") { o ->
        if (all) { if (scene.children(o.id).isNotEmpty()) throw ToolError("This object has children; apply their transforms first or unparent them."); o.mesh.applyTransform(o.transform); o.transform.position = Vec3.ZERO; o.transform.rotation = Vec3.ZERO; o.transform.scale = Vec3.ONE }
        else { o.mesh.applyTransform(Transform(Vec3.ZERO, Vec3.ZERO, o.transform.scale)); o.transform.scale = Vec3.ONE } }
    /** Pivot editing: moves the object origin to the centre of the current vertex/edge/face selection without moving the shape. */
    fun setOriginToSelection(id: String?, mode: String) = meshEdit(id, "Set origin to selection") { o ->
        val vs = activeVerts(o, mode); if (vs.isEmpty()) throw ToolError("Select vertices, edges or faces first."); val c = selectionCenter(o, vs); o.mesh.translate(-c); o.transform.position = o.transform.apply(c) }
    /** Moves the object origin to the geometry center, or to the bottom center when [bottom] is true. The shape stays where it is in the world. */
    fun setOriginToCenter(id: String?, bottom: Boolean = false) = meshEdit(id, "Set origin") { o ->
        val c = o.mesh.bounds()?.let { (a, b) -> Vec3((a.x + b.x) / 2, if (bottom) a.y else (a.y + b.y) / 2, (a.z + b.z) / 2) } ?: Vec3.ZERO
        o.mesh.translate(-c); o.transform.position = o.transform.apply(c)
    }

    fun join(ids: List<String>): SceneObject {
        val objs = ids.map { editable(it) }.distinct(); if (objs.size < 2) throw ToolError("Join needs at least two objects.")
        if (objs.any { it.kind != "mesh" }) throw ToolError("Only meshes can be joined.")
        checkpoint("Join")
        val target = objs[0]; val rel = Transform()
        // Curves are baked to their visible surface, otherwise only loose control points would be joined.
        fun baked(o: SceneObject) = (if (o.mesh.f.isEmpty()) Modifiers.evaluate(o, scene) else o.mesh).copy()
        if (target.mesh.f.isEmpty()) { val m = baked(target); if (m.f.isNotEmpty()) { target.mesh = m; target.modifiers.clear() } }
        for (o in objs.drop(1)) {
            val m = baked(o); val slotMap = o.materials.map { mid -> val i = target.materials.indexOf(mid); if (i >= 0) i else { target.materials.add(mid); target.materials.size - 1 } }
            for (fc in m.f) if (fc.mat < slotMap.size) fc.mat = slotMap[fc.mat]
            for (i in m.p.indices) m.p[i] = target.transform.inverseApply(o.transform.apply(m.p[i]))
            target.mesh.append(m, null); scene.deleteObject(o.id)
        }
        rel.position = Vec3.ZERO; select(target.id); return target
    }

    fun boolean(id: String?, operand: String?, op: String, deleteOperand: Boolean): SceneObject =
        booleanBatch(id, listOf(obj(operand).id), op, deleteOperand)

    /** Applies all cutters as one undo step. If any cutter fails, the scene is left unchanged. */
    fun booleanBatch(id: String?, operands: List<String>, op: String, deleteOperands: Boolean): SceneObject {
        val a = editable(id)
        if (operands.isEmpty() || operands.toSet().size != operands.size) throw ToolError("Give one or more different operand ids.")
        val start = Modifiers.solid(a, scene); var result = start
        val cutters = operands.map { obj(it) }
        for (b in cutters) {
            if (a.id == b.id) throw ToolError("Operand must be a different object.")
            val bm = Modifiers.solid(b, scene).copy(); for (i in bm.p.indices) bm.p[i] = a.transform.inverseApply(b.transform.apply(bm.p[i]))
            result = try { Csg.boolean(result, bm, op) } catch (e: IllegalArgumentException) { throw ToolError("Cutter '${b.name}': ${e.message}") }
        }
        checkpoint("Boolean $op")
        if (a.mesh.f.isEmpty() && start.f.isNotEmpty()) a.modifiers.removeAll { it.type != "boolean" }
        a.mesh = result
        if (deleteOperands) cutters.forEach { scene.deleteObject(it.id) }
        faceSel.clear(); select(a.id); return a
    }

    /** Edits a copy first, so a refused operation leaves no trace in the scene or undo history. */
    private fun faceEdit(id: String?, label: String, block: (Mesh) -> Unit): SceneObject {
        val o = editable(id); if (o.kind != "mesh" || o.mesh.f.isEmpty()) throw ToolError("'${o.name}' has no faces.")
        val m = o.mesh.copy(); block(m); checkpoint(label); o.mesh = m; return o
    }
    private fun needFaces(id: String?, faces: Set<Int>) { val n = editable(id).mesh.f.size; if (faces.isEmpty() || faces.any { it !in 0 until n }) throw ToolError("Select valid faces first.") }
    fun pokeFaces(id: String?, faces: Set<Int>): SceneObject { needFaces(id, faces); return faceEdit(id, "Poke faces") { FaceOps.poke(it, faces) }.also { clearSelection() } }
    fun duplicateFaces(id: String?, faces: Set<Int>): SceneObject { needFaces(id, faces); var made = listOf<Int>(); val o = faceEdit(id, "Duplicate faces") { made = FaceOps.duplicate(it, faces) }; clearSelection(); faceSel.addAll(made); return o }
    fun fillHoles(id: String?): SceneObject = faceEdit(id, "Fill holes") { if (FaceOps.fillHoles(it) == 0) throw ToolError("No holes to fill.") }.also { clearSelection() }
    fun connectVertices(id: String?, verts: List<Int>): SceneObject { if (verts.size != 2) throw ToolError("Select exactly two vertices."); return faceEdit(id, "Connect vertices") { FaceOps.connect(it, verts[0], verts[1]) }.also { clearSelection() } }
    fun adjustSelection(id: String?, mode: String) { val next = FaceOps.adjust(editable(id).mesh, faceSel.toSet(), mode); faceSel.clear(); faceSel.addAll(next) }

    private fun addLike(src: SceneObject, name: String, mesh: Mesh): SceneObject {
        val o = scene.addObject(name, mesh, src.kind)
        o.transform.position = src.transform.position; o.transform.rotation = src.transform.rotation; o.transform.scale = src.transform.scale
        o.materials.addAll(src.materials); o.parent = src.parent; o.collection = src.collection; o.smooth = src.smooth
        return o
    }
    private fun half(m: Mesh, point: Vec3, normal: Vec3, inner: Boolean, cap: Boolean): Mesh {
        val c = m.copy(); MeshEdit.bisect(c, point, normal, inner, !inner); if (cap) MeshCheck.cap(c, point, normal); return c
    }
    /** Cuts an object into two separate objects. Returns the new second half. */
    fun slice(id: String?, point: Vec3, normal: Vec3): SceneObject {
        val o = editable(id); val closed = MeshCheck.inspect(o.mesh)["manifold"] == true
        val a = half(o.mesh, point, normal, false, closed); val b = half(o.mesh, point, normal, true, closed)
        if (a.f.isEmpty() || b.f.isEmpty()) throw ToolError("The plane does not cross the object.")
        checkpoint("Slice"); o.mesh = a; clearSelection(); return addLike(o, o.name + " slice", b)
    }
    fun crossSection(id: String?, point: Vec3, normal: Vec3): SceneObject {
        val o = editable(id); val c = o.mesh.copy(); MeshEdit.bisect(c, point, normal, false, true)
        val before = c.f.size
        if (MeshCheck.cap(c, point, normal) == 0) throw ToolError("No closed outline on that plane.")
        val s = Mesh(c.p.toMutableList(), c.f.drop(before).toMutableList()); s.removeUnused()
        checkpoint("Cross section"); return addLike(o, o.name + " section", s)
    }
    fun radialCut(id: String?, axis: Int, count: Int): SceneObject {
        val o = editable(id); if (o.mesh.f.isEmpty() || count !in 1..64) throw ToolError("Need a mesh and a count of 1 to 64.")
        val m = o.mesh.copy()
        for (i in 0 until count) {
            val t = Math.PI * i / count
            val n = Vec3.ZERO.withAxis((axis + 1) % 3, Math.cos(t)) + Vec3.ZERO.withAxis((axis + 2) % 3, Math.sin(t))
            MeshEdit.bisect(m, Vec3.ZERO, n)
        }
        checkpoint("Radial cut"); o.mesh = m; clearSelection(); return o
    }
    fun radialArray(id: String?, axis: Int, count: Int): SceneObject {
        val o = editable(id); if (o.mesh.f.isEmpty() || count !in 2..64) throw ToolError("Need a mesh and a count of 2 to 64.")
        val m = Generators.radialArray(o.mesh, count, axis); checkpoint("Radial array"); o.mesh = m; clearSelection(); return o
    }
    fun addGenerated(name: String, mesh: Mesh): SceneObject { checkpoint("Add $name"); val o = scene.addObject(name, mesh); select(o.id); return o }

    private fun worldPoint(o: SceneObject, v: Vec3): Vec3 {
        if (o.parent == null) return o.transform.apply(v)
        val m = scene.worldMatrix(o)
        return Vec3(m[0] * v.x + m[4] * v.y + m[8] * v.z + m[12], m[1] * v.x + m[5] * v.y + m[9] * v.z + m[13], m[2] * v.x + m[6] * v.y + m[10] * v.z + m[14])
    }
    private fun vertexWorld(o: SceneObject, v: Int): Vec3 { if (v !in o.mesh.p.indices) throw ToolError("Vertex $v does not exist on '${o.name}'."); return worldPoint(o, o.mesh.p[v]) }
    private fun extents(points: List<Vec3>): Vec3 {
        if (points.isEmpty()) throw ToolError("The object has no geometry.")
        return Vec3(points.maxOf { it.x } - points.minOf { it.x }, points.maxOf { it.y } - points.minOf { it.y }, points.maxOf { it.z } - points.minOf { it.z })
    }
    private fun unparented(id: String?): SceneObject { val o = editable(id); if (o.parent != null) throw ToolError("Unparent '${o.name}' first."); return o }

    /** Sets local-axis size (base mesh times scale). A null axis is left as it is. */
    fun setDimensions(id: String?, x: Double?, y: Double?, z: Double?): SceneObject {
        val o = editable(id); val e = extents(o.mesh.p); val s = o.transform.scale
        fun axis(target: Double?, size: Double, old: Double): Double {
            if (target == null) return old
            if (target <= 0.0 || size < 1e-9) throw ToolError("Size must be positive, and the object must not be flat on that axis.")
            return Math.copySign(target / size, old)
        }
        val next = Vec3(axis(x, e.x, s.x), axis(y, e.y, s.y), axis(z, e.z, s.z))
        checkpoint("Set dimensions"); o.transform.scale = next; return o
    }
    fun distance(a: String?, va: Int, b: String?, vb: Int): Double = (vertexWorld(obj(a), va) - vertexWorld(obj(b), vb)).length()
    fun measure(id: String?): Map<String, Any> {
        val o = obj(id); val m = Mesh(o.mesh.p.map { worldPoint(o, it) }.toMutableList(), o.mesh.f)
        val e = extents(m.p); var area = 0.0
        for (f in m.f) { var n = Vec3.ZERO; for (k in 1 until f.v.size - 1) n += (m.p[f.v[k]] - m.p[f.v[0]]).cross(m.p[f.v[k + 1]] - m.p[f.v[0]]); area += n.length() / 2 }
        val out = linkedMapOf<String, Any>("world_size" to listOf(e.x, e.y, e.z), "surface_area" to area)
        if (MeshCheck.inspect(m)["manifold"] == true) out["volume"] = Math.abs(m.signedVolume())
        return out
    }
    /** Rounds position to [grid] units and rotation to [angle] degrees; 0 skips either. */
    fun snapTransform(id: String?, grid: Double, angle: Double): SceneObject {
        val o = editable(id)
        fun r(v: Vec3, s: Double) = if (s <= 0.0) v else Vec3(Math.round(v.x / s) * s, Math.round(v.y / s) * s, Math.round(v.z / s) * s)
        checkpoint("Snap"); o.transform.position = r(o.transform.position, grid); o.transform.rotation = r(o.transform.rotation, angle); return o
    }
    fun snapVertex(id: String?, v: Int, target: String?, tv: Int): SceneObject {
        val o = unparented(id); val t = obj(target); if (t.id == o.id) throw ToolError("Target must be another object.")
        val delta = vertexWorld(t, tv) - vertexWorld(o, v)
        checkpoint("Snap vertex"); o.transform.position = o.transform.position + delta; return o
    }
    fun dropToFloor(id: String?): SceneObject {
        val o = unparented(id); if (o.mesh.p.isEmpty()) throw ToolError("The object has no geometry.")
        val low = o.mesh.p.minOf { worldPoint(o, it).y }
        checkpoint("Drop to floor"); o.transform.position = o.transform.position - Vec3(0.0, low, 0.0); return o
    }

    fun unfoldUv(id: String?, seams: Set<Long>, sharpAngle: Double): Int {
        val o = editable(id); if (o.mesh.f.isEmpty()) throw ToolError("'${o.name}' has no faces.")
        val m = o.mesh.copy(); Uv.unfold(m, seams + seamEdges(o), sharpAngle); checkpoint("UV unfold"); o.mesh = m; return Uv.islands(m).size
    }
    fun selectUvIslands(id: String?) {
        val hit = Uv.islands(editable(id).mesh).filter { g -> g.any { it in faceSel } }.flatten()
        faceSel.addAll(hit)
    }

    fun edgeSplit(id: String?, edges: Set<Long>): SceneObject = faceEdit(id, "Edge split") { if (FaceOps.edgeSplit(it, edges) == 0) throw ToolError("Select edges that separate faces (a closed loop or a path to a boundary).") }.also { clearSelection() }
    fun faceOffset(id: String?, faces: Set<Int>, distance: Double): SceneObject { needFaces(id, faces); return faceEdit(id, "Face offset") { FaceOps.offset(it, faces, distance) } }

    private fun seamKey(m: Mesh, a: Int, b: Int): String = listOf(a, b).map { m.p[it] }.map { "${Math.round(it.x * 1e5)},${Math.round(it.y * 1e5)},${Math.round(it.z * 1e5)}" }.sorted().joinToString("|")
    fun seamEdges(o: SceneObject): Set<Long> = o.mesh.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }
        .filter { (a, b) -> seamKey(o.mesh, a, b) in o.seams }.map { (a, b) -> MeshEdit.key(a, b) }.toSet()
    fun markSeam(id: String?, edges: Set<Long>, clear: Boolean): Int {
        val o = editable(id)
        val keys = o.mesh.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.filter { (a, b) -> MeshEdit.key(a, b) in edges }.map { (a, b) -> seamKey(o.mesh, a, b) }.toSet()
        if (keys.isEmpty()) throw ToolError("Select edges first.")
        checkpoint("Mark seam"); if (clear) o.seams.removeAll(keys) else o.seams.addAll(keys); return seamEdges(o).size
    }

    fun machine(id: String?, outline: (Double) -> List<Pair<Double, Double>>, x: Double, z: Double, depth: Double, bevel: Double, steps: Int): SceneObject =
        faceEdit(id, "Cut") { m -> val r = Machining.cut(m.copy(), outline, x, z, depth, bevel, steps); m.p.clear(); m.p.addAll(r.p); m.f.clear(); m.f.addAll(r.f) }.also { clearSelection() }

    /** Evenly spaced holes on a circle around (x, z), as one undo step. */
    fun holeCircle(id: String?, count: Int, circle: Double, radius: Double, x: Double, z: Double, depth: Double, bevel: Double, steps: Int): SceneObject {
        if (count !in 1..36 || circle <= 0) throw ToolError("Use 1 to 36 holes on a positive circle radius.")
        return faceEdit(id, "Hole circle") { m ->
            for (i in 0 until count) {
                val a = 2 * Math.PI * i / count
                val r = Machining.cut(m.copy(), Machining.circle(radius, 24), x + circle * Math.cos(a), z + circle * Math.sin(a), depth, bevel, steps)
                m.p.clear(); m.p.addAll(r.p); m.f.clear(); m.f.addAll(r.f)
            }
        }.also { clearSelection() }
    }

    fun optimizeMesh(id: String?): SceneObject = faceEdit(id, "Optimize mesh") {
        val before = it.triangleCount(); Simplify.coplanar(it); Simplify.mergeConvex(it); it.removeUnused(); if (it.triangleCount() >= before) throw ToolError("Nothing could be safely reduced.")
    }.also { clearSelection() }

    fun paintFaces(id: String?, faces: Set<Int>?, color: String): SceneObject {
        val o = editable(id); if (faces != null) needFaces(o.id, faces)
        val rgb = Colors.parse(color); val name = "Paint $color"
        val mat = scene.materials.values.firstOrNull { it.name == name } ?: createMaterial(name, rgb)
        assignMaterial(o.id, mat.id, faces); return o
    }
    fun addLowPoly(name: String, mesh: Mesh): SceneObject { val o = addGenerated(name, mesh); o.smooth = false; return o }
    private fun copyOf(src: SceneObject, mesh: Mesh): SceneObject {
        val o = addLike(src, src.name + " copy", mesh)
        src.modifiers.forEach { o.modifiers.add(Modifier(it.id, it.type, it.enabled, LinkedHashMap(it.params))) }
        return o
    }
    fun linearPattern(id: String?, count: Int, step: Vec3): List<SceneObject> {
        val src = editable(id); if (count !in 1..100 || step.length() == 0.0) throw ToolError("Use 1 to 100 copies and a non-zero step.")
        checkpoint("Linear pattern")
        return (1..count).map { i -> copyOf(src, src.mesh.copy()).also { it.transform.position = src.transform.position + step * i.toDouble() } }
    }
    /** [count] counts the original; copies are turned around the world Y axis. */
    fun circlePattern(id: String?, count: Int): List<SceneObject> {
        val src = editable(id); if (count !in 2..100) throw ToolError("Use a count of 2 to 100.")
        val p = src.transform.position; if (Math.hypot(p.x, p.z) < 1e-6) throw ToolError("Move the object away from the Y axis first.")
        if (src.transform.rotation.x != 0.0 || src.transform.rotation.z != 0.0) throw ToolError("Only Y rotation is supported here.")
        checkpoint("Circle pattern")
        return (1 until count).map { i ->
            val a = 2 * Math.PI * i / count; val c = Math.cos(a); val s = Math.sin(a)
            copyOf(src, src.mesh.copy()).also { it.transform.position = Vec3(p.x * c + p.z * s, p.y, p.z * c - p.x * s); it.transform.rotation = src.transform.rotation + Vec3(0.0, 360.0 * i / count, 0.0) }
        }
    }
    /** A mirrored copy across the world plane whose normal is [axis]. */
    fun mirrorCopy(id: String?, axis: Int): SceneObject {
        val src = editable(id); if (src.parent != null) throw ToolError("Unparent the object first.")
        val m = src.mesh.copy()
        for (i in m.p.indices) m.p[i] = m.p[i].withAxis(axis, -listOf(m.p[i].x, m.p[i].y, m.p[i].z)[axis])
        for (f in m.f) { f.v.reverse(); f.uv.reverse() }
        checkpoint("Mirror copy"); val o = copyOf(src, m)
        val t = src.transform.position; o.transform.position = t.withAxis(axis, -listOf(t.x, t.y, t.z)[axis])
        val r = src.transform.rotation; o.transform.rotation = Vec3(if (axis == 0) r.x else -r.x, if (axis == 1) r.y else -r.y, if (axis == 2) r.z else -r.z)
        return o
    }

    fun individualFaces(id: String?, faces: Set<Int>, inset: Double, height: Double): SceneObject {
        needFaces(id, faces); if (inset < 0 || inset >= 1 || (inset == 0.0 && height == 0.0)) throw ToolError("Give an inset from 0 to below 1, or a height.")
        return faceEdit(id, "Individual faces") { Shapes.individual(it, faces, inset, height) }
    }
    fun bridgeFaces(id: String?, faces: Set<Int>): SceneObject { needFaces(id, faces); if (faces.size != 2) throw ToolError("Select exactly two faces."); val (a, b) = faces.toList(); return faceEdit(id, "Bridge faces") { Shapes.bridge(it, a, b) }.also { clearSelection() } }

    fun previewBoolean(id: String?, operand: String?, op: String): Mesh {
        val a = editable(id); val b = obj(operand); if (a.id == b.id) throw ToolError("Operand must be a different object.")
        val bm = Modifiers.solid(b, scene).copy(); for (i in bm.p.indices) bm.p[i] = a.transform.inverseApply(b.transform.apply(bm.p[i]))
        return try { Csg.boolean(Modifiers.solid(a, scene), bm, op) } catch (e: IllegalArgumentException) { throw ToolError(e.message ?: "Boolean failed.") }
    }
    fun sculptPoints(id: String?, brush: String, points: List<Vec3>, radius: Double, strength: Double): SceneObject {
        if (brush !in SculptStroke.BRUSHES || points.isEmpty() || points.size > 500) throw ToolError("Give a known brush and 1 to 500 points.")
        return faceEdit(id, "Sculpt") { m -> val s = SculptStroke(m, brush, radius, strength, mask = sculptMasks.getOrPut(editable(id).id) { HashMap() }); points.forEach { s.move(it) } }
    }

    /** Sculpt mask per object id (vertex to strength). Shared by the app and MCP; not saved with the project. */
    val sculptMasks = HashMap<String, HashMap<Int, Double>>()
    fun setSculptMask(id: String?, verts: List<Int>, value: Double): Int {
        val o = editable(id); if (verts.any { it !in o.mesh.p.indices }) throw ToolError("Unknown vertex index.")
        val mask = sculptMasks.getOrPut(o.id) { HashMap() }; if (value <= 0.0) verts.forEach { mask.remove(it) } else verts.forEach { mask[it] = value }
        return mask.size
    }
    fun knife(id: String?, path: List<Vec3>, view: Vec3, through: Boolean): SceneObject {
        if (path.size !in 2..200 || view.length() < 1e-9) throw ToolError("Give 2 to 200 points and a view direction.")
        return faceEdit(id, "Knife") { if (Knife.cut(it, path, view, through) == 0) throw ToolError("The line does not split any face.") }.also { clearSelection() }
    }
    fun dissolveGeometry(id: String?, mode: String, verts: Set<Int>, edges: Set<Long>, faces: Set<Int>): SceneObject = faceEdit(id, "Dissolve") {
        when (mode) { "vertices" -> MeshEdit.dissolveVertices(it, verts); "edges" -> MeshEdit.dissolveEdges(it, edges); "faces" -> MeshEdit.dissolveFaces(it, faces); else -> throw ToolError("mode is vertices, edges or faces") }
    }.also { clearSelection() }

    fun selectEdgeRing(id: String?): Int { val start = edgeSel.firstOrNull() ?: throw ToolError("Select one edge first."); edgeSel.addAll(Remaining.edgeRing(editable(id).mesh, start)); return edgeSel.size }
    fun bevelVertex(id: String?, v: Int, width: Double): SceneObject = faceEdit(id, "Bevel vertex") { if (v !in it.p.indices) throw ToolError("Unknown vertex."); Remaining.bevelVertex(it, v, width) }.also { clearSelection() }
    fun spin(id: String?, edges: Set<Long>, axis: Int, degrees: Double, steps: Int): SceneObject = faceEdit(id, "Spin") { Remaining.spin(it, edges, axis, degrees, steps) }.also { clearSelection() }
    fun skin(id: String?, radius: Double): SceneObject { val o = editable(id); val m = Remaining.skin(o.mesh, radius); checkpoint("Skin"); return addLike(o, o.name + " skin", m) }
    fun profileCut(id: String?, outline: List<Vec3>, direction: Vec3): SceneObject = faceEdit(id, "Profile cut") { m ->
        val cutter = Knife.extrudeCurve(outline, direction, true)
        val r = try { Csg.boolean(m.copy(), cutter, "difference") } catch (e: IllegalArgumentException) { throw ToolError(e.message ?: "Cut failed.") }
        m.p.clear(); m.p.addAll(r.p); m.f.clear(); m.f.addAll(r.f)
    }.also { clearSelection() }
    fun snapSurface(id: String?, v: Int, target: String?, surface: Boolean): SceneObject {
        val o = unparented(id); val t = obj(target); if (t.id == o.id) throw ToolError("Target must be another object.")
        val from = vertexWorld(o, v); val to = Remaining.closest(from, t.mesh.p.map { worldPoint(t, it) }, t.mesh.f, surface)
        checkpoint("Snap"); o.transform.position = o.transform.position + (to - from); return o
    }

    fun markCrease(id: String?, edges: Set<Long>, clear: Boolean): Int {
        val o = editable(id)
        val keys = o.mesh.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.filter { (a, b) -> MeshEdit.key(a, b) in edges }.map { (a, b) -> EdgeMarks.key(o.mesh, a, b) }.toSet()
        if (keys.isEmpty()) throw ToolError("Select edges first.")
        checkpoint("Crease"); if (clear) o.creases.removeAll(keys) else o.creases.addAll(keys); return EdgeMarks.edges(o.mesh, o.creases).size
    }

    /** Moves the object the shortest way so that one of its vertices touches another visible object. */
    fun snapNearest(id: String?, mode: String): SceneObject {
        val o = unparented(id); if (mode !in listOf("vertex", "edge", "face")) throw ToolError("mode is vertex, edge or face")
        val mine = o.mesh.p.map { worldPoint(o, it) }
        val others = scene.objects.values.filter { it.id != o.id && it.visible && it.mesh.f.isNotEmpty() }
        if (mine.isEmpty() || others.isEmpty()) throw ToolError("Nothing to snap to.")
        if (mine.size.toLong() * others.sumOf { it.mesh.f.size } > 3_000_000L) throw ToolError("These meshes are too large for nearest snapping.")
        var best: Vec3? = null
        for (t in others) {
            val points = t.mesh.p.map { worldPoint(t, it) }
            for (v in mine) {
                val to = if (mode == "vertex") points.minByOrNull { (it - v).length() }!! else Remaining.closest(v, points, t.mesh.f, mode == "face")
                val delta = to - v
                if (best == null || delta.length() < best.length()) best = delta
            }
        }
        checkpoint("Snap nearest"); o.transform.position = o.transform.position + best!!; return o
    }

    /** Copies objects and materials of [src] into the current scene with fresh ids. Returns old material id -> new material id. */
    fun mergeScene(src: Scene): Map<String, String> {
        checkpoint("Import")
        val matMap = HashMap<String, String>(); val objMap = HashMap<String, String>(); val added = ArrayList<SceneObject>()
        for (m in src.materials.values) { val c = m.copy(scene.newId("mat"), scene.uniqueName(m.name, scene.materials.values.map { it.name })); c.textures.clear(); scene.materials[c.id] = c; matMap[m.id] = c.id }
        for (o in src.objects.values) {
            val n = SceneObject(scene.newId("obj"), scene.uniqueName(o.name, scene.objects.values.map { it.name }), o.kind)
            n.mesh = o.mesh; n.transform.position = o.transform.position; n.transform.rotation = o.transform.rotation; n.transform.scale = o.transform.scale; n.smooth = o.smooth
            o.materials.forEach { n.materials.add(matMap[it] ?: "") }; scene.objects[n.id] = n; objMap[o.id] = n.id; added.add(n)
        }
        for (o in src.objects.values) objMap[o.id]?.let { scene.objects[it]?.parent = o.parent?.let { p -> objMap[p] } }
        added.lastOrNull { it.kind == "mesh" }?.let { select(it.id) }
        return matMap
    }

    // ---------- modifiers ----------
    fun addModifier(id: String?, type: String, params: JObj = emptyMap()): Modifier {
        val o = editable(id); val p = try { Modifiers.defaults(type) } catch (e: IllegalArgumentException) { throw ToolError(e.message ?: "") }
        checkpoint("Add modifier $type")
        for ((k, v) in params) if (p.containsKey(k)) p[k] = v
        val m = Modifier(scene.newId("mod"), type, true, p); o.modifiers.add(m); return m
    }
    fun removeModifier(id: String?, modId: String) { val o = editable(id); checkpoint("Remove modifier"); o.modifiers.removeAll { it.id == modId } }
    fun toggleModifier(id: String?, modId: String, on: Boolean) { val o = editable(id); checkpoint("Toggle modifier"); o.modifiers.firstOrNull { it.id == modId }?.enabled = on }
    /** Inserts after the selected control point (midpoint), otherwise extends the end of the path. */
    fun addCurvePoint(id: String?) {
        val o = editable(id); val p = o.mesh.p
        if (o.mesh.f.isNotEmpty() || p.size < 2) throw ToolError("Not an editable curve")
        checkpoint("Add control point")
        val s = vertSel.singleOrNull()
        val at = if (s != null && s < p.lastIndex) s + 1 else p.size
        p.add(at, if (at < p.size) p[at - 1].lerp(p[at], 0.5) else p[at - 1] * 2.0 - p[at - 2])
        editKnots(o) { k -> if (at <= k.size) k.add(at, Curve.knot(emptyMap(), 0)) }
        vertSel.clear(); vertSel.add(at)
    }

    /** Keeps per-point data aligned with the control points. Lists are replaced, never mutated (duplicates share them). */
    private fun editKnots(o: SceneObject, change: (MutableList<Any?>) -> Unit) {
        for (m in o.modifiers) if (m.type == "curve" && "knots" in m.params) m.params["knots"] = m.params["knots"].asList().toMutableList().also(change)
    }

    fun setKnot(id: String?, i: Int, radius: Double? = null, mode: Int? = null, out: Vec3? = null, inn: Vec3? = null) {
        val o = editable(id); val p = o.mesh.p
        val m = o.modifiers.firstOrNull { it.type == "curve" } ?: throw ToolError("Not a curve")
        if (i !in p.indices || p.size < 2) throw ToolError("Select one control point")
        checkpoint("Edit curve point")
        val k = Curve.knot(m.params, i).toMutableList()
        fun put(at: Int, v: Vec3) { k[at] = v.x; k[at + 1] = v.y; k[at + 2] = v.z }
        if (radius != null) k[0] = radius.coerceIn(0.01, 20.0)
        if (mode != null) {
            // Start editable handles from the current shape so switching type does not jump.
            val h = Curve.handles(p, m.params, i, m.params["closed"].asBool(false))
            put(2, h.second); put(5, h.first); k[1] = mode.coerceIn(0, 3).toDouble(); m.params["bezier"] = true
        }
        if (out != null) put(2, out)
        if (inn != null) put(5, inn)
        val all = m.params["knots"].asList().toMutableList()
        while (all.size <= i) all.add(Curve.knot(emptyMap(), 0))
        all[i] = k; m.params["knots"] = all
    }

    /** Creates a curve from a drawn stroke, or reshapes [id] while the finger is still moving. */
    fun drawCurve(id: String?, stroke: List<Vec3>, tol: Double): String? {
        val pts = Curve.simplify(stroke, tol)
        if (pts.size < 2 || pts.first().dist(pts.last()) < tol && pts.size == 2) return id
        val o = if (id != null) obj(id).also { touch() } else {
            checkpoint("Draw curve")
            scene.addObject("Curve", Mesh()).also { it.modifiers.add(Modifier(scene.newId("mod"), "curve", true, Curve.defaults())); select(it.id) }
        }
        o.mesh.p.clear(); o.mesh.p.addAll(pts)
        return o.id
    }

    fun relax(id: String?, iterations: Int) = surfaceEdit(id, "Relax") { Extras.relax(it.mesh, iterations) }
    fun remesh(id: String?, resolution: Int) = surfaceEdit(id, "Voxel remesh") { it.mesh = Extras.voxelRemesh(it.mesh, resolution); clearSelection() }
    fun meshReport(id: String?) = Extras.report(obj(id).mesh)

    fun moveModifier(id: String?, modId: String, delta: Int) {
        val o = editable(id); val i = o.modifiers.indexOfFirst { it.id == modId }; val j = i + delta
        if (i < 0 || j < 0 || j >= o.modifiers.size) return
        checkpoint("Reorder modifier"); val m = o.modifiers.removeAt(i); o.modifiers.add(j, m)
    }
    fun setModifierParam(id: String?, modId: String, key: String, value: Any?) {
        val o = editable(id); val m = o.modifiers.firstOrNull { it.id == modId } ?: throw ToolError("Modifier not found")
        if (!m.params.containsKey(key)) throw ToolError("Modifier '${m.type}' has no parameter '$key'")
        m.params[key] = value; touch()
    }
    fun applyModifier(id: String?, modId: String) { val o = editable(id); checkpoint("Apply modifier"); try { Modifiers.apply(o, scene, modId) } catch (e: IllegalArgumentException) { throw ToolError(e.message ?: "") } }

    // ---------- materials & textures ----------
    fun createMaterial(name: String, color: FloatArray? = null): Material {
        checkpoint("Create material"); val m = scene.addMaterial(name.ifBlank { "Material" }); color?.let { m.baseColor = it }; return m
    }
    fun material(ref: String?): Material = scene.findMaterial(ref ?: "") ?: throw ToolError("Material not found: '${ref ?: "null"}'.")
    fun duplicateMaterial(id: String?): Material { val m = material(id); checkpoint("Duplicate material"); val c = m.copy(scene.newId("mat"), scene.uniqueName(m.name, scene.materials.values.map { it.name })); scene.materials[c.id] = c; return c }
    fun deleteMaterial(id: String?) {
        val m = material(id); checkpoint("Delete material"); scene.materials.remove(m.id)
        for (o in scene.objects.values) { val i = o.materials.indexOf(m.id); if (i >= 0) { o.materials[i] = "" } }
    }
    fun assignMaterial(objId: String?, matId: String?, faces: Set<Int>? = null) {
        val o = editable(objId); val m = material(matId); checkpoint("Assign material")
        if (faces == null) { o.materials.clear(); o.materials.add(m.id); for (f in o.mesh.f) f.mat = 0 }
        else { var i = o.materials.indexOf(m.id); if (i < 0) { o.materials.add(m.id); i = o.materials.size - 1 }; for (fi in faces) o.mesh.f[fi].mat = i }
    }
    fun removeMaterial(objId: String?) { val o = editable(objId); checkpoint("Remove material"); o.materials.clear(); for (f in o.mesh.f) f.mat = 0 }
    fun setObjectColor(objId: String?, color: FloatArray): Material {
        val o = editable(objId); checkpoint("Set color")
        val cur = o.materials.firstOrNull()?.let { scene.materials[it] }
        val shared = cur != null && scene.objects.values.any { it !== o && it.materials.contains(cur.id) }
        val m = if (cur == null || shared) scene.addMaterial("${o.name} Material").also { o.materials.clear(); o.materials.add(it.id); for (f in o.mesh.f) f.mat = 0 } else cur
        m.baseColor = color; return m
    }
    fun assignTexture(matId: String?, channel: String, texId: String?) {
        val m = material(matId); if (channel !in CHANNELS) throw ToolError("Channel must be one of ${CHANNELS.joinToString()}")
        checkpoint("Assign texture")
        if (texId == null || texId.isEmpty()) m.textures.remove(channel)
        else { if (scene.textures[texId] == null) throw ToolError("Texture not found: $texId"); m.textures[channel] = texId }
    }
    fun removeTexture(id: String) { checkpoint("Remove texture"); scene.textures.remove(id); for (m in scene.materials.values) m.textures.entries.removeAll { it.value == id } }
    fun texture(id: String?): TextureAsset = scene.textures[id ?: ""] ?: scene.textures.values.firstOrNull { it.name == id } ?: throw ToolError("Texture not found: '${id ?: "null"}'.")

    // ---------- UV ----------
    fun unwrap(id: String?, margin: Double) = meshEdit(id, "UV unwrap") { Uv.smartProject(it.mesh, margin) }
    fun packUv(id: String?, margin: Double) = meshEdit(id, "Pack UV islands") { Uv.packIslands(it.mesh, margin) }
    fun transformUvCorners(id: String?, corners: Set<Pair<Int, Int>>, offset: Vec2, rot: Double, scale: Vec2) = meshEdit(id, "Transform UV") { Uv.transformCorners(it.mesh, corners, offset, rot, scale) }
    fun pinUv(id: String?, corners: Set<Pair<Int, Int>>, pinned: Boolean) = meshEdit(id, if (pinned) "Pin UV" else "Unpin UV") { Uv.setPin(it.mesh, corners, pinned) }
    fun transformUv(id: String?, faces: Set<Int>, offset: Vec2, rot: Double, scale: Vec2) = meshEdit(id, "Transform UV") { Uv.transform(it.mesh, faces, offset, rot, scale) }

    // ---------- lights ----------
    fun addLight(type: String): Light {
        if (type !in listOf("directional", "point", "spot", "area")) throw ToolError("Light type must be directional, point, spot or area")
        checkpoint("Add light"); val l = Light(scene.newId("light"), scene.uniqueName(type.replaceFirstChar { it.uppercase() } + " Light", scene.lights.values.map { it.name }), type); scene.lights[l.id] = l; return l
    }
    fun deleteLight(id: String) { checkpoint("Delete light"); scene.lights.remove(id) }

    // ---------- vertex / edge / face editing ----------
    /** Vertices touched by the current selection of the given mode ("vertex", "edge" or "face"). */
    fun activeVerts(o: SceneObject, mode: String): Set<Int> = when (mode) {
        "vertex" -> vertSel.filter { it < o.mesh.p.size }.toSet()
        "edge" -> MeshEdit.vertsOfEdges(edgeSel).filter { it < o.mesh.p.size }.toSet()
        else -> faceSel.filter { it < o.mesh.f.size }.let { MeshEdit.vertsOfFaces(o.mesh, it) }
    }
    /** Converts the selection between modes: face -> vertices/edges, vertices -> fully selected faces/edges. */
    fun convertSelection(o: SceneObject, from: String, to: String) {
        if (from == to) return
        val vs = activeVerts(o, from); clearSelection()
        when (to) {
            "vertex" -> vertSel.addAll(vs)
            "edge" -> edgeSel.addAll(MeshEdit.edgesIn(o.mesh, vs).let { e -> if (from == "face") MeshEdit.edgesOfFaces(o.mesh, o.mesh.f.indices.filter { i -> o.mesh.f[i].v.all { it in vs } }) else e })
            else -> faceSel.addAll(MeshEdit.facesFullyIn(o.mesh, vs))
        }
        revision++
    }
    fun selectLoop(o: SceneObject, ring: Boolean) {
        val seeds = edgeSel.toList(); for (s in seeds) edgeSel.addAll(if (ring) MeshEdit.edgeRing(o.mesh, s) else MeshEdit.edgeLoop(o.mesh, s)); revision++
    }

    fun bevel(id: String?, edges: Set<Long>, width: Double, segments: Int, smooth: Double) = meshEdit(id, "Bevel") { o -> MeshEdit.bevel(o.mesh, edges, width, segments, smooth); clearSelection() }
    fun loopCut(id: String?, edge: Long, cuts: Int, slide: Double) = meshEdit(id, "Loop cut") { o -> val n = MeshEdit.loopCut(o.mesh, edge, cuts, slide); clearSelection(); edgeSel.addAll(n) }
    fun bisect(id: String?, point: Vec3, normal: Vec3, inner: Boolean, outer: Boolean, cap: Boolean = false): Int { if (cap && inner == outer) throw ToolError("Cap needs clear = inner or outer."); if (cap) { val c = editable(id).mesh.copy(); MeshEdit.bisect(c, point, normal, inner, outer); MeshCheck.cap(c, point, normal) }; var n = 0; surfaceEdit(id, "Bisect") { o -> n = MeshEdit.bisect(o.mesh, point, normal, inner, outer); if (cap) MeshCheck.cap(o.mesh, point, normal); clearSelection() }; return n }
    fun dissolve(id: String?, mode: String) = meshEdit(id, "Dissolve") { o ->
        when (mode) { "vertex" -> MeshEdit.dissolveVertices(o.mesh, vertSel.toSet()); "edge" -> MeshEdit.dissolveEdges(o.mesh, edgeSel.toSet()); else -> MeshEdit.dissolveFaces(o.mesh, faceSel.toSet()) }; clearSelection() }
    fun bridge(id: String?, edges: Set<Long>) = meshEdit(id, "Bridge edge loops") { o -> MeshEdit.bridge(o.mesh, edges); clearSelection() }
    fun fill(id: String?, verts: Set<Int>) = meshEdit(id, "Fill") { o -> val f = MeshEdit.fill(o.mesh, verts); clearSelection(); faceSel.add(f) }
    fun deleteVertices(id: String?, verts: Set<Int>) = meshEdit(id, "Delete vertices") { o ->
        if (o.mesh.f.isEmpty()) editKnots(o) { k -> verts.sortedDescending().forEach { if (it in k.indices) k.removeAt(it) } }
        o.mesh.deleteVertices(verts); clearSelection() }
    fun deleteEdges(id: String?, keys: Set<Long>) = meshEdit(id, "Delete edges") { o -> MeshEdit.deleteEdges(o.mesh, keys); clearSelection() }
    fun mergeVertices(id: String?, verts: Set<Int>, mode: String) = meshEdit(id, "Merge vertices") { o ->
        if (o.mesh.f.isEmpty() && verts.size > 1) editKnots(o) { k -> (verts - verts.min()).sortedDescending().forEach { if (it in k.indices) k.removeAt(it) } }
        MeshEdit.mergeVertices(o.mesh, verts, mode); clearSelection() }
    fun extrudeEdges(id: String?, keys: Set<Long>, dist: Double) = meshEdit(id, "Extrude edges") { o -> val n = MeshEdit.extrudeEdges(o.mesh, keys, dist); clearSelection(); edgeSel.addAll(n) }
    fun edgeSlide(id: String?, keys: Set<Long>, f: Double) = meshEdit(id, "Edge slide") { o -> MeshEdit.edgeSlide(o.mesh, keys, f) }
    fun vertexSlide(id: String?, v: Int, f: Double) = meshEdit(id, "Vertex slide") { o -> MeshEdit.vertexSlide(o.mesh, v, f) }
    fun loopTool(id: String?, kind: String, verts: Set<Int>) = meshEdit(id, "Loop tools: $kind") { o -> when (kind) { "circle" -> MeshEdit.loopCircle(o.mesh, verts); "flatten" -> MeshEdit.loopFlatten(o.mesh, verts); "space" -> MeshEdit.loopSpace(o.mesh, verts); else -> throw ToolError("Unknown loop tool $kind") } }
    fun symmetrize(id: String?, axis: Int, positive: Boolean) = surfaceEdit(id, "Symmetrize") { o -> MeshEdit.symmetrize(o.mesh, axis, positive); clearSelection() }
    fun cleanup(id: String?, dist: Double, fixNormals: Boolean): Map<String, Int> { var r: Map<String, Int> = emptyMap(); meshEdit(id, "Mesh cleanup") { o -> r = MeshEdit.cleanup(o.mesh, dist, fixNormals); clearSelection() }; return r }
    fun setWeightedNormals(id: String?, on: Boolean) = meshEdit(id, "Weighted normals") { o -> if (on) o.modifiers.add(Modifier(scene.newId("mod"), "weighted_normal", true, Modifiers.defaults("weighted_normal"))) else o.modifiers.removeAll { it.type == "weighted_normal" } }

    /** Live selection transforms (no checkpoint: call [checkpoint] once when the gesture starts). Deltas are in object-local space. */
    fun moveSelection(o: SceneObject, mode: String, delta: Vec3, radius: Double, falloff: String, mirrorAxis: Int) {
        val vs = activeVerts(o, mode); if (vs.isEmpty()) return; MeshEdit.moveVertices(o.mesh, vs, delta, radius, falloff, mirrorAxis); touch()
    }
    fun rotateSelection(o: SceneObject, mode: String, axisLocal: Vec3, deg: Double, radius: Double, falloff: String) {
        val vs = activeVerts(o, mode); if (vs.isEmpty()) return; MeshEdit.rotateVertices(o.mesh, vs, axisLocal, deg, selectionCenter(o, vs), radius, falloff); touch()
    }
    fun scaleSelection(o: SceneObject, mode: String, factor: Vec3, radius: Double, falloff: String) {
        val vs = activeVerts(o, mode); if (vs.isEmpty()) return; MeshEdit.scaleVertices(o.mesh, vs, factor, selectionCenter(o, vs), radius, falloff); touch()
    }
    fun selectionCenter(o: SceneObject, vs: Set<Int>): Vec3 = vs.fold(Vec3.ZERO) { a, i -> a + o.mesh.p[i] } / max(1, vs.size).toDouble()

    // ---------- object helpers ----------
    /** Mirrors the object across a local axis and bakes it into the mesh (no negative scale is left behind). */
    fun mirrorObject(id: String?, axis: Int) = meshEdit(id, "Mirror object") { o -> o.mesh.applyTransform(Transform(Vec3.ZERO, Vec3.ZERO, Vec3.ONE.withAxis(axis, -1.0))) }
    fun worldBounds(o: SceneObject): Pair<Vec3, Vec3>? {
        val b = o.mesh.bounds() ?: return null; val w = scene.worldMatrix(o); var mn = Vec3(1e18, 1e18, 1e18); var mx = Vec3(-1e18, -1e18, -1e18)
        for (x in listOf(b.first.x, b.second.x)) for (y in listOf(b.first.y, b.second.y)) for (z in listOf(b.first.z, b.second.z)) { val p = Mat.point(w, Vec3(x, y, z)); mn = Vec3(min(mn.x, p.x), min(mn.y, p.y), min(mn.z, p.z)); mx = Vec3(max(mx.x, p.x), max(mx.y, p.y), max(mx.z, p.z)) }
        return mn to mx
    }
    /** Aligns [id] to [target] on an axis. mode: min, center or max of the world bounding boxes. */
    fun alignTo(id: String?, targetId: String?, axis: Int, mode: String) {
        val o = editable(id); val t = obj(targetId); val a = worldBounds(o) ?: return; val b = worldBounds(t) ?: return
        fun pick(bb: Pair<Vec3, Vec3>) = when (mode) { "min" -> bb.first.axis(axis); "max" -> bb.second.axis(axis); else -> (bb.first.axis(axis) + bb.second.axis(axis)) / 2 }
        checkpoint("Align"); o.transform.position = o.transform.position.withAxis(axis, o.transform.position.axis(axis) + pick(b) - pick(a))
    }

    companion object { val CHANNELS = listOf("base", "roughness", "metallic", "normal", "ao") }
}
