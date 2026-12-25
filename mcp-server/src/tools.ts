import { z } from 'zod'
import { ADVANCED_TOOLS } from './tools-advanced.js'

const finite = z.number().finite()
const vec3 = z.array(finite).length(3)
const vec2 = z.array(finite).length(2)
const id = z.string().min(1).max(200).describe('Object id (e.g. obj_3) or exact object name')
const hex = z.string().regex(/^#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/, 'Use #RRGGBB')
const color = z.union([hex, z.array(z.number().min(0).max(1)).length(3)]).describe('"#RRGGBB" or [r,g,b] in 0..1')
const unit = z.number().min(0).max(1)
const faces = z.union([
  z.array(z.number().int().min(0)).max(200000),
  z.enum(['all', 'selected', 'none', '+x', '-x', '+y', '-y', '+z', '-z'])
]).describe("Face indices, or a selector: 'all', 'selected', or the faces whose normal points along '+x','-x','+y','-y','+z','-z'")

export interface ToolDef { name: string; description: string; shape: z.ZodRawShape; readOnly?: boolean }

const PRIMS = ['cube', 'uv_sphere', 'icosphere', 'cylinder', 'cone', 'plane', 'torus', 'circle', 'wedge', 'capsule', 'custom_lathe', 'star_prism'] as const
const edgeRef = z.tuple([z.number().int().min(0), z.number().int().min(0)]).describe('An edge as [vertexIndexA, vertexIndexB]')

const CORE_TOOLS: ToolDef[] = [
  // ---- scene ----
  { name: 'inspect_scene', readOnly: true, description: 'Full snapshot of the scene: objects (transforms, mesh size, materials, modifiers), materials, textures, collections, lights, selection.', shape: {} },
  { name: 'list_objects', readOnly: true, description: 'Compact list of object ids, names and kinds.', shape: {} },
  { name: 'select_object', description: 'Select an object (and optionally faces). Pass no object_id to deselect.', shape: { object_id: id.optional(), faces: faces.optional() } },
  { name: 'create_collection', description: 'Create an outliner collection.', shape: { name: z.string().min(1).max(100), parent_id: z.string().max(100).optional() } },
  { name: 'rename_object', description: 'Rename an object.', shape: { object_id: id, name: z.string().min(1).max(100) } },
  { name: 'delete_object', description: 'Delete an object and its children.', shape: { object_id: id } },
  // ---- modeling ----
  { name: 'create_primitive', description: 'Create a mesh primitive. Sizes are in meters (Y is up). Not every parameter applies to every shape: cube(width,height,depth|size), uv_sphere(radius,segments,rings), icosphere(radius,subdivisions 0-5), cylinder/cone(radius,height,segments), plane(width,depth,segments), torus(major_radius,minor_radius,segments,rings), circle(radius,segments), wedge(width,height,depth), capsule(radius,height,segments,rings), custom_lathe(profile: [[radius,y],...] top to bottom, radius 0 at an end makes a pole; segments), star_prism(points, outer_radius, inner_radius, height).',
    shape: { type: z.enum(PRIMS), name: z.string().min(1).max(100).optional(), position: vec3.optional(), size: z.number().positive().max(1000).optional(), width: z.number().positive().max(1000).optional(),
      height: z.number().positive().max(1000).optional(), depth: z.number().positive().max(1000).optional(), radius: z.number().positive().max(1000).optional(), major_radius: z.number().positive().max(1000).optional(),
      minor_radius: z.number().positive().max(1000).optional(), profile: z.array(z.tuple([z.number().min(0).max(1000), z.number().min(-1000).max(1000)])).min(2).max(128).optional(), points: z.number().int().min(3).max(64).optional(), outer_radius: z.number().positive().max(1000).optional(), inner_radius: z.number().positive().max(1000).optional(), segments: z.number().int().min(3).max(256).optional(), rings: z.number().int().min(2).max(128).optional(), subdivisions: z.number().int().min(0).max(5).optional() } },
  { name: 'transform_object', description: 'Set (or with relative=true, add to) position, rotation (Euler XYZ degrees) and scale.', shape: { object_id: id, position: vec3.optional(), rotation: vec3.optional(), scale: vec3.optional(), relative: z.boolean().optional() } },
  { name: 'duplicate_object', description: 'Duplicate an object (mesh, materials, modifiers).', shape: { object_id: id, offset: vec3.optional() } },
  { name: 'extrude_mesh', description: 'Extrude faces along their normal. Faces default to the current face selection. The extruded faces stay selected, so call inset_mesh/extrude_mesh again with faces="selected" to chain operations.', shape: { object_id: id, faces: faces.optional(), distance: z.number().min(-100).max(100) } },
  { name: 'inset_mesh', description: 'Inset face regions (mitered). Optional depth moves the inset along the normal. Inset faces stay selected.', shape: { object_id: id, faces: faces.optional(), thickness: z.number().min(0).max(100), depth: z.number().min(-100).max(100).optional() } },
  { name: 'bevel_mesh', description: "Bevel edges. edges: 'sharp' (edges whose faces meet at more than angle degrees, default 30), 'all', 'selected', or a list of [vertexA, vertexB] pairs. Needs closed manifold geometry around the edges. segments>1 makes a rounded profile; smooth blends flat (0) to circular (1).", shape: { object_id: id, edges: z.union([z.enum(['sharp', 'all', 'selected']), z.array(edgeRef).max(100000)]).optional(), angle: z.number().min(0).max(180).optional(), width: z.number().min(0.0001).max(100), segments: z.number().int().min(1).max(16).optional(), smooth: z.number().min(0).max(1).optional() } },
  { name: 'loop_cut_mesh', description: 'Insert edge loops across the quad ring that contains the given edge. slide (-1..1) shifts the cuts along the ring.', shape: { object_id: id, edge: edgeRef, cuts: z.number().int().min(1).max(32).optional(), slide: z.number().min(-1).max(1).optional() } },
  { name: 'bisect_mesh', description: 'Cut the mesh with a plane (also the knife operation). clear removes the inner (negative normal side), outer, or neither side.', shape: { object_id: id, point: vec3.optional(), normal: vec3, clear: z.enum(['none', 'inner', 'outer']).optional(), cap: z.boolean().optional().describe('Close the cut face; requires clear inner or outer') } },
  { name: 'inspect_mesh', description: 'Read-only topology report: counts, open/non-manifold edges, winding, degenerate and duplicate geometry.', shape: { object_id: id } },
  { name: 'symmetrize_mesh', description: 'Make the mesh symmetric along a local axis by keeping one half and mirroring it.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional(), direction: z.enum(['positive', 'negative']).optional() } },
  { name: 'cleanup_mesh', description: 'Remove loose vertices, zero-area and duplicate faces, weld close vertices and optionally fix normals.', shape: { object_id: id, merge_distance: z.number().min(0).max(1).optional(), fix_normals: z.boolean().optional() } },
  { name: 'subdivide_mesh', description: 'Subdivide the whole mesh. smooth=true uses Catmull-Clark (rounds the shape); false keeps the shape and only adds geometry.', shape: { object_id: id, levels: z.number().int().min(1).max(4).optional(), smooth: z.boolean().optional() } },
  { name: 'mirror_mesh', description: 'Mirror the mesh across a local axis plane through the origin, duplicating geometry and welding the seam.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional(), merge: z.boolean().optional() } },
  { name: 'poke_faces', description: 'Split faces into triangles around their centre. Uses the selection if faces is omitted.', shape: { object_id: id, faces: z.array(z.number().int()).optional() } },
  { name: 'duplicate_faces', description: 'Copy faces as separate geometry.', shape: { object_id: id, faces: z.array(z.number().int()).optional() } },
  { name: 'fill_holes', description: 'Close every open boundary loop with a face.', shape: { object_id: id } },
  { name: 'connect_vertices', description: 'Cut a face between two of its non-adjacent vertices.', shape: { object_id: id, vertices: z.array(z.number().int()).length(2) } },
  { name: 'adjust_selection', description: 'Grow, shrink or invert the face selection.', shape: { object_id: id, mode: z.enum(['grow', 'shrink', 'invert', 'island', 'similar_normal', 'similar_area', 'similar_material']) } },
  { name: 'slice_object', description: 'Split an object into two objects with a plane; closed meshes are capped.', shape: { object_id: id, point: vec3.optional(), normal: vec3 } },
  { name: 'cross_section', description: 'New object holding the outline surface where a plane crosses the mesh.', shape: { object_id: id, point: vec3.optional(), normal: vec3 } },
  { name: 'radial_cut', description: 'Cut with evenly spaced planes around an axis through the origin.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional(), count: z.number().int().optional() } },
  { name: 'radial_array', description: 'Repeat the mesh around an axis through the object origin.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional(), count: z.number().int().optional() } },
  { name: 'create_gear', description: 'Gear with straight-sided teeth and a centre bore.', shape: { teeth: z.number().optional(), radius: z.number().optional(), tooth_depth: z.number().optional(), bore: z.number().optional(), height: z.number().optional() } },
  { name: 'set_dimensions', description: 'Set exact size along the local axes.', shape: { unit: z.enum(['m', 'cm', 'mm']).optional(), object_id: id, x: z.number().optional(), y: z.number().optional(), z: z.number().optional() } },
  { name: 'measure', description: 'World size, area and volume; with other_id, the distance between two vertices.', shape: { unit: z.enum(['m', 'cm', 'mm']).optional(), object_id: id, vertex: z.number().int().optional(), other_id: z.string().optional(), other_vertex: z.number().int().optional() } },
  { name: 'snap_transform', description: 'Round position to a grid and rotation to an angle step.', shape: { object_id: id, grid: z.number().optional(), angle: z.number().optional() } },
  { name: 'snap_vertex', description: 'Move the object so one vertex meets a vertex of another object.', shape: { object_id: id, vertex: z.number().int(), target_id: z.string(), target_vertex: z.number().int() } },
  { name: 'drop_to_floor', description: 'Rest the object on y = 0.', shape: { object_id: id } },
  { name: 'unfold_uv', description: 'Unwrap by laying faces flat, cut at seams [vertexA, vertexB] (default: selected edges) and above sharp_angle degrees. Curved surfaces may overlap.', shape: { object_id: id, seams: z.array(z.array(z.number().int()).length(2)).optional(), sharp_angle: z.number().optional() } },
  { name: 'edge_split', description: 'Detach faces along edges.', shape: { object_id: id, edges: z.array(z.array(z.number().int()).length(2)).min(1) } },
  { name: 'face_offset', description: 'Move faces along their normals.', shape: { object_id: id, faces: z.array(z.number().int()).optional(), distance: z.number() } },
  { name: 'mark_seam', description: 'Save (or with clear, remove) UV seams on edges; unfold_uv always uses them.', shape: { object_id: id, edges: z.array(z.array(z.number().int()).length(2)).min(1), clear: z.boolean().optional() } },
  { name: 'drill_hole', description: 'Round hole from the top of an object (local Y). depth 0 = through. bevel rounds the rim: 1 segment is a chamfer, more is round.', shape: { object_id: id, x: z.number().optional(), z: z.number().optional(), radius: z.number().optional(), depth: z.number().optional(), bevel: z.number().optional(), bevel_segments: z.number().optional(), segments: z.number().optional() } },
  { name: 'cut_pocket', description: 'Rectangular recess from the top, with an optional bevelled or rounded rim.', shape: { object_id: id, x: z.number().optional(), z: z.number().optional(), width: z.number().optional(), length: z.number().optional(), depth: z.number().optional(), bevel: z.number().optional(), bevel_segments: z.number().optional() } },
  { name: 'hole_circle', description: 'Bolt-circle pattern of holes from the top; depth 0 = through.', shape: { object_id: id, count: z.number().optional(), circle_radius: z.number().optional(), radius: z.number().optional(), x: z.number().optional(), z: z.number().optional(), depth: z.number().optional(), bevel: z.number().optional(), bevel_segments: z.number().optional() } },
  { name: 'optimize_mesh', description: 'Merge flat regions of a closed mesh to cut the triangle count. Run after all boolean cuts.', shape: { object_id: id } },
  { name: 'paint_faces', description: 'Flat colour (#rrggbb) on faces, or the whole object.', shape: { object_id: id, faces: z.array(z.number().int()).optional(), color: z.string() } },
  { name: 'create_rock', description: 'Low-poly rock.', shape: { seed: z.number().optional(), radius: z.number().optional(), roughness: z.number().optional() } },
  { name: 'create_tree', description: 'Low-poly pine tree with coloured trunk and leaves.', shape: { tiers: z.number().optional(), height: z.number().optional(), sides: z.number().optional() } },
  { name: 'create_terrain', description: 'Low-poly terrain surface.', shape: { seed: z.number().optional(), size: z.number().optional(), cells: z.number().optional(), height: z.number().optional() } },
  { name: 'linear_pattern', description: 'Copies at a fixed step.', shape: { object_id: id, count: z.number().int().optional(), step: vec3 } },
  { name: 'circle_pattern', description: 'Copies around the world Y axis; count includes the original.', shape: { object_id: id, count: z.number().int().optional() } },
  { name: 'mirror_copy', description: 'Mirrored copy across a world plane.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional() } },
  { name: 'extrude_individual', description: 'Inset (fraction) and/or extrude each face separately.', shape: { object_id: id, faces: z.array(z.number().int()).optional(), inset: z.number().optional(), height: z.number().optional() } },
  { name: 'bridge_faces', description: 'Join two faces with the same corner count into a tunnel or handle.', shape: { object_id: id, faces: z.array(z.number().int()).optional() } },
  { name: 'create_rounded_box', description: 'Box with rounded edges and corners.', shape: { width: z.number().optional(), height: z.number().optional(), depth: z.number().optional(), radius: z.number().optional(), segments: z.number().optional() } },
  { name: 'create_arch', description: 'Half-ring arch.', shape: { inner_radius: z.number().optional(), outer_radius: z.number().optional(), depth: z.number().optional(), segments: z.number().optional() } },
  { name: 'boolean_batch', description: 'Apply several closed cutters to one mesh as a single undo step; nothing changes if any cutter fails.', shape: { object_id: id, operand_ids: z.array(z.string()).min(1), operation: z.enum(['union', 'difference', 'intersect']).optional(), delete_operands: z.boolean().optional() } },
  { name: 'boolean_mesh', description: 'Boolean between two closed meshes. The result replaces object_id; the operand is deleted unless delete_operand=false.', shape: { object_id: id, operand_id: id, operation: z.enum(['union', 'difference', 'intersect']).optional(), delete_operand: z.boolean().optional() } },
  { name: 'join_objects', description: 'Join several mesh objects into the first one.', shape: { object_ids: z.array(id).min(2).max(100) } },
  { name: 'add_modifier', description: 'Add a non-destructive modifier. Types and params: mirror{axis 0-2,merge,threshold}, subsurf{levels,smooth}, solidify{thickness,offset}, array{count,offset_x,offset_y,offset_z}, boolean{operation,operand}, decimate{ratio}, smooth{iterations,factor}, bevel{width,segments,angle,smooth}, weighted_normal{mode area|angle,power,threshold}, triangulate{}, wireframe{thickness}, screw{angle,height,steps} (curves only), remesh{resolution 4-96}.',
    shape: { object_id: id, type: z.enum(['mirror', 'subsurf', 'solidify', 'array', 'boolean', 'decimate', 'smooth', 'bevel', 'weighted_normal', 'triangulate', 'wireframe', 'screw', 'remesh']), params: z.record(z.string(), z.union([z.number(), z.string(), z.boolean()])).optional() } },
  { name: 'apply_modifier', description: 'Bake a modifier (and the enabled modifiers above it) into the mesh.', shape: { object_id: id, modifier_id: z.string().min(1).max(100) } },
  // ---- materials ----
  { name: 'create_material', description: 'Create a PBR material, optionally assigning it to an object.', shape: { name: z.string().min(1).max(100).optional(), base_color: color.optional(), metallic: unit.optional(), roughness: unit.optional(), specular: unit.optional(),
      opacity: unit.optional(), emission_color: color.optional(), emission_strength: z.number().min(0).max(100).optional(), assign_to: id.optional() } },
  { name: 'modify_material', description: 'Change material parameters.', shape: { material_id: z.string().min(1).max(200), name: z.string().min(1).max(100).optional(), base_color: color.optional(), metallic: unit.optional(), roughness: unit.optional(),
      specular: unit.optional(), opacity: unit.optional(), emission_color: color.optional(), emission_strength: z.number().min(0).max(100).optional() } },
  { name: 'assign_material', description: 'Assign a material to a whole object, or to specific faces (creates a material slot).', shape: { object_id: id, material_id: z.string().min(1).max(200), faces: faces.optional() } },
  { name: 'change_object_color', description: 'Quickly recolor an object. Creates a private material if the current one is shared.', shape: { object_id: id, color: color } },
  // ---- textures ----
  { name: 'import_texture', description: 'Import a PNG/JPG/WebP image into the texture library from base64 data or a URL.', shape: { name: z.string().min(1).max(100).optional(), data_base64: z.string().max(30 * 1024 * 1024).optional(), url: z.string().url().max(2000).optional() } },
  { name: 'assign_texture', description: 'Assign a library texture to a material channel (omit texture_id to clear).', shape: { material_id: z.string().min(1).max(200), channel: z.enum(['base', 'roughness', 'metallic', 'normal', 'ao']), texture_id: z.string().max(200).optional() } },
  { name: 'inspect_texture', readOnly: true, description: 'Resolution and mapping settings of a texture.', shape: { texture_id: z.string().min(1).max(200) } },
  { name: 'modify_texture_settings', description: 'Change texture scale, rotation (degrees), offset, tiling and filtering.', shape: { texture_id: z.string().min(1).max(200), scale: vec2.optional(), rotation: finite.optional(), offset: vec2.optional(), tiling: vec2.optional(), filter: z.enum(['nearest', 'linear', 'trilinear']).optional() } },
  // ---- uv ----
  { name: 'unwrap_uv', description: 'Smart UV project: groups faces into islands and packs them into the 0..1 square.', shape: { object_id: id, margin: z.number().min(0).max(0.2).optional() } },
  { name: 'transform_uv', description: 'Move/rotate/scale the UVs of faces around their center. scale may be a number or [u,v].', shape: { object_id: id, faces: faces.optional(), offset: vec2.optional(), rotation: finite.optional(), scale: z.union([z.number().positive(), vec2]).optional() } },
  { name: 'pack_uv_islands', description: 'Repack the existing UV islands without re-projecting.', shape: { object_id: id, margin: z.number().min(0).max(0.2).optional() } },
  // ---- project ----
  { name: 'save_project', description: 'Save the project on the device.', shape: { name: z.string().min(1).max(100).optional() } },
  { name: 'inspect_project', readOnly: true, description: 'Project name, location, size and unsaved-changes state.', shape: {} },
  { name: 'export_project', description: 'Export the scene to GLB, GLTF or OBJ on the device.', shape: { format: z.enum(['glb', 'gltf', 'obj']), name: z.string().min(1).max(100).optional() } },
  { name: 'undo', description: 'Undo the last edit.', shape: {} },
  { name: 'redo', description: 'Redo the last undone edit.', shape: {} }
]

CORE_TOOLS.push({ name: 'knife_cut', description: 'Cut faces along a line seen from the view direction. through also cuts the back.', shape: { object_id: id, points: z.array(z.array(z.number()).length(3)).min(2).max(200), view: vec3, through: z.boolean().optional() } })
CORE_TOOLS.push({ name: 'create_curve_extrusion', description: 'Extrude a line of points; closed makes a capped solid.', shape: { points: z.array(z.array(z.number()).length(3)).min(2).max(200), offset: vec3, closed: z.boolean().optional() } })
CORE_TOOLS.push({ name: 'dissolve_geometry', description: 'Dissolve vertices, edges or faces.', shape: { object_id: id, mode: z.enum(['vertices', 'edges', 'faces']), vertices: z.array(z.number().int()).optional(), edges: z.array(z.array(z.number().int()).length(2)).optional(), faces: z.array(z.number().int()).optional() } })
CORE_TOOLS.push({ name: 'sculpt_mask', description: 'Protect vertices from sculpting; value 0 unmasks.', shape: { object_id: id, vertices: z.array(z.number().int()), value: z.number().optional() } })
CORE_TOOLS.push({ name: 'select_edge_ring', description: 'Select the ring of an edge across quads.', shape: { object_id: id, edge: z.array(z.number().int()).length(2).optional() } })
CORE_TOOLS.push({ name: 'bevel_vertex', description: 'Cut off a corner vertex.', shape: { object_id: id, vertex: z.number().int(), width: z.number().optional() } })
CORE_TOOLS.push({ name: 'spin', description: 'Revolve edges around a local axis.', shape: { object_id: id, edges: z.array(z.array(z.number().int()).length(2)).optional(), axis: z.enum(['x', 'y', 'z']).optional(), angle: z.number().optional(), steps: z.number().optional() } })
CORE_TOOLS.push({ name: 'skin_edges', description: 'New object with a strut along every edge.', shape: { object_id: id, radius: z.number().optional() } })
CORE_TOOLS.push({ name: 'profile_cut', description: 'Cut a custom closed outline: points extruded by direction are subtracted.', shape: { object_id: id, points: z.array(z.array(z.number()).length(3)).min(3).max(200), direction: vec3 } })
CORE_TOOLS.push({ name: 'snap_surface', description: 'Move an object so a vertex touches the nearest edge or face of another.', shape: { object_id: id, vertex: z.number().int(), target_id: z.string(), mode: z.enum(['edge', 'face']).optional() } })
CORE_TOOLS.push({ name: 'mark_crease', description: 'Keep edges sharp under subdivision; clear removes the mark.', shape: { object_id: id, edges: z.array(z.array(z.number().int()).length(2)).min(1), clear: z.boolean().optional() } })
CORE_TOOLS.push({ name: 'snap_nearest', description: 'Move an object the shortest way onto a vertex, edge or face of another visible object.', shape: { object_id: id, mode: z.enum(['vertex', 'edge', 'face']).optional() } })
CORE_TOOLS.push({ name: 'boolean_preview', description: 'Report what a boolean would produce without changing the scene.', shape: { object_id: id, operand_id: z.string(), operation: z.enum(['union', 'difference', 'intersect']).optional() } })
CORE_TOOLS.push({ name: 'remove_modifier', description: 'Remove a modifier.', shape: { object_id: id, modifier_id: z.string().min(1).max(100) } })
CORE_TOOLS.push({ name: 'reorder_modifier', description: 'Move a modifier up (negative) or down.', shape: { object_id: id, modifier_id: z.string().min(1).max(100), delta: z.number().int().optional() } })
CORE_TOOLS.push({ name: 'configure_modifier', description: 'Change modifier parameters or enable/disable it.', shape: { object_id: id, modifier_id: z.string().min(1).max(100), params: z.record(z.string(), z.any()).optional(), enabled: z.boolean().optional() } })
CORE_TOOLS.push({ name: 'sculpt_brush', description: 'Sculpt along points given in object space.', shape: { object_id: id, brush: z.string().optional(), points: z.array(z.array(z.number()).length(3)).min(1).max(500), radius: z.number().optional(), strength: z.number().optional() } })
CORE_TOOLS.push({ name: 'sculpt_smooth', description: 'Smooth along points given in object space.', shape: { object_id: id, points: z.array(z.array(z.number()).length(3)).min(1).max(500), radius: z.number().optional(), strength: z.number().optional() } })
for (const [alias, target] of [['plane_cut', 'bisect_mesh'], ['cap_cut_surface', 'fill_holes'], ['extrude_face', 'extrude_mesh'], ['inset_face', 'inset_faces'], ['loop_cut', 'loop_cut_mesh'], ['create_pipe', 'generate_pipe'], ['create_screw', 'generate_bolt'], ['create_loft', 'create_loft_surface'], ['create_sweep', 'create_sweep_surface'], ['validate_mesh', 'inspect_mesh'], ['get_topology_report', 'inspect_mesh'], ['boolean_difference', 'boolean_mesh'], ['boolean_union', 'boolean_mesh'], ['boolean_intersect', 'boolean_mesh']]) {
  const base = [...CORE_TOOLS, ...ADVANCED_TOOLS].find((t) => t.name === target)!
  CORE_TOOLS.push({ ...base, name: alias!, description: `Same as ${target}. ${base.description}` })
}
export const TOOLS: ToolDef[] = [...CORE_TOOLS, ...ADVANCED_TOOLS]
