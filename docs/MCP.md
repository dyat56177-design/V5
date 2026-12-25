# MCP in Forge3D Studio

```
 AI client (Claude, …) ──Streamable HTTP /mcp──▶  forge3d-mcp-server  ◀──WebSocket /bridge── Android app
                                                   (Node.js, TypeScript)                      (executes the tool on the real editor)
```

The app opens the WebSocket **outbound**, so it works behind mobile networks/NAT. The server validates every call with zod, rate-limits, and forwards it. The app checks its own permission switches and (optionally) asks you before each edit, then runs the real command and returns the result.

## Token transports (use whichever your AI client supports)

| Where the token goes | MCP URL | Notes |
|---|---|---|
| `Authorization: Bearer <token>` | `https://host/mcp` | Preferred. |
| `X-API-Key: <token>` | `https://host/mcp` | For clients with only custom headers. |
| **URL path** | `https://host/t/<token>/mcp` | **Fallback for clients that cannot send headers** (for example connectors that only accept a URL). |
| URL query | `https://host/mcp?token=<token>` | Second fallback. |

The same four options work for the app bridge (`/bridge`, `/t/<token>/bridge`, `/bridge?token=`). The server never writes tokens to its logs (they are replaced with `***`). Tokens in URLs can still end up in client-side logs, so always use HTTPS, generate a long random token and rotate it if the URL leaks.

A second, read-only token (`FORGE_READONLY_TOKEN`) exposes only inspect tools.

## Tools

inspect_scene, list_objects, select_object, create_collection, rename_object, delete_object, create_primitive, transform_object, duplicate_object, extrude_mesh, inset_mesh, bevel_mesh, loop_cut_mesh, bisect_mesh, symmetrize_mesh, cleanup_mesh, subdivide_mesh, mirror_mesh, boolean_mesh, join_objects, add_modifier, apply_modifier, create_material, modify_material, assign_material, change_object_color, import_texture, assign_texture, inspect_texture, modify_texture_settings, unwrap_uv, transform_uv, pack_uv_islands, save_project, inspect_project, export_project, undo, redo.

`bevel_mesh` accepts `edges`: `sharp` (with `angle`), `all`, `selected`, or explicit `[vertexA, vertexB]` pairs. It needs closed manifold geometry around the edges; open meshes are rejected with a clear error.
Face arguments accept indices or selectors: `all`, `selected`, `+x -x +y -y +z -z`. After `extrude_mesh`/`inset_mesh` the affected faces stay selected, so chain operations with `faces: "selected"`.

## Advanced tools (48, total 86)
Each call is one undo step and rolls back on failure. They need the "model" permission. Ids accept object id or name; points are [x,y,z], Y up. Results over 200,000 vertices per object are rejected.
`run_workflow` asks for approval once for the whole batch and refuses project, material, UV, undo and redo tools.
Deforms and smooth_mesh bake into the mesh. Deforms have no custom origin or falloff (center of bounds, `strength` blend).

| Tool | Parameters | What it does |
|---|---|---|
| `create_bezier_curve` | points, handle, name, radius, sides, resolution, closed, wall | Editable Bezier curve drawn as a tube (cables, hoses, chair frames, handles). Points are in meters, Y up. |
| `edit_curve_points` | object_id, set, delete, insert | Move, delete or insert control points of a curve. Applied in that order; delete uses current indices. |
| `set_curve_handles` | object_id, index, type, out, in | Set one point handle type. out/in are offsets from the point (aligned uses out; free uses both). |
| `set_curve_radius` | object_id, radius, end_scale, radii | Variable thickness: tube radius, end taper, and one radius factor per control point. |
| `draw_curve` | points, tolerance, radius | Turn a freehand stroke (dense points) into a simplified editable curve. |
| `curve_to_mesh` | object_id | Bake a curve into an editable mesh. |
| `sweep_along_path` | object_id, profile_id, radius, convert | Sweep a cross-section (profile curve id) along this curve. convert=true bakes it. |
| `create_curve_profile` | name, shape, width, height, corner, sides, points | Closed cross-section curve for sweeps and lofts, in the XY plane. |
| `create_loft_surface` | name, section_ids, segments | Smooth surface through 2 to 16 curves, in order. Creates a new mesh. |
| `create_sweep_surface` | points, profile_id, name, radius, sides, resolution, closed, wall | Create a path and sweep it (with an optional profile curve) straight to a mesh. |
| `bridge_surfaces` | object_id, target_id | Join two meshes and connect their open borders. Each needs exactly one open loop. |
| `create_nurbs_surface` | name, u_count, v_count, width, depth, points, degree, resolution | Editable rational B-spline surface from a u_count x v_count control grid (row major, u fastest). |
| `edit_surface_control_points` | object_id, points | Move or re-weight NURBS control points. |
| `convert_surface_to_mesh` | object_id | Bake a NURBS or loft surface into a mesh. |
| `sculpt_mesh` | object_id, stroke, invert, brush, radius, strength | Move real vertices with a brush along a stroke. Stroke points are object-local, on or near the surface. Needs enough vertices (subdivide or voxel_remesh first). grab needs 2+ points. |
| `sculpt_brush_settings` | brush, radius, strength | Default brush, radius and strength for later sculpt_mesh calls. |
| `sculpt_symmetry` | x, y, z | Mirror axes for later sculpt_mesh calls. |
| `voxel_remesh` | object_id, resolution | Rebuild a closed mesh with even quads; overlapping parts are fused. Sharp edges get rounded. |
| `smooth_mesh` | object_id, iterations, factor | Laplacian smoothing (bakes enabled modifiers). |
| `relax_mesh` | object_id, iterations | Even out vertices without shrinking; open borders stay. |
| `bend_mesh` | object_id, angle, axis, strength | bend a mesh around its center. angle in degrees; strength blends the result. |
| `twist_mesh` | object_id, angle, axis, strength | twist a mesh around its center. angle in degrees; strength blends the result. |
| `taper_mesh` | object_id, amount, axis, strength | taper a mesh along an axis. strength blends the result. |
| `shear_mesh` | object_id, amount, axis, strength | shear a mesh along an axis. strength blends the result. |
| `stretch_mesh` | object_id, amount, axis, strength | stretch a mesh along an axis. strength blends the result. |
| `lattice_deform` | object_id, offsets | 2x2x2 lattice: 8 corner offsets, index bit0=+X, bit1=+Y, bit2=+Z. |
| `curve_deform` | object_id, curve_id, axis | Bend a mesh so the chosen axis (0=X,1=Y,2=Z) follows a curve. Needs vertices along that axis. |
| `bridge_edge_loops` | object_id, edges | Connect two edge loops with faces. |
| `grid_fill` | object_id, vertices | Fill one even-sized hole loop with a quad grid. |
| `edge_slide` | object_id, edges, factor | Slide edges along neighbouring faces. |
| `vertex_slide` | object_id, vertex, factor | Slide a vertex along an adjacent edge. |
| `inset_faces` | object_id, faces, thickness, depth | Inset face regions. |
| `extrude_region` | object_id, faces, distance | Extrude a face region along its normal. |
| `merge_vertices` | object_id, vertices, mode | Merge vertices or curve points. |
| `dissolve_edges` | object_id, edges | Remove edges and merge the faces beside them. |
| `recalculate_normals` | object_id | Make face normals consistent and outward. |
| `repair_mesh` | object_id, merge_distance | Weld, drop bad faces and loose vertices, fix normals; reports open/non-manifold edges before and after. |
| `generate_cable` | start, end, sag, name, radius, sides, resolution, closed, wall | Hanging cable between two points, as an editable curve. |
| `generate_pipe` | points, name, radius, sides, resolution, closed, wall | Hollow pipe along points, as an editable curve. |
| `generate_rail` | name, position, length, gauge, sleepers | Two rails with sleepers. |
| `generate_spring` | name, position, coil_radius, height, turns, radius | Editable coil spring. |
| `generate_bolt` | name, position, radius, length, pitch | Threaded bolt. |
| `generate_screw` | name, position, radius, length, pitch | Threaded screw. |
| `generate_mechanical_joint` | name, position, radius, length | Ball joint with two shafts. |
| `generate_chain` | name, position, links, radius, thickness | Interlocked chain links along X. |
| `generate_staircase` | name, position, steps, width, rise, run | Straight staircase. |
| `generate_panel_lines` | object_id, faces, margin, width, depth | Cut a recessed groove inside selected faces. |
| `run_workflow` | steps | Run up to 30 geometry tools as one undo step; if any fails nothing changes. "$1" refers to the object from step 1. Example: generate_cable, then curve_to_mesh with object_id "$1". Project, material and UV tools are not allowed. |

## Added tools

- `snap_nearest`: snap an object onto the closest vertex, edge or face of another.
- `mark_crease`: sharp edges under subdivision.
- `set_dimensions` and `measure` accept `unit` (m, cm, mm); one scene unit is one metre.
- `select_edge_ring`: Select the ring of an edge across quads.
- `bevel_vertex`: Cut off a corner vertex.
- `spin`: Revolve edges around a local axis.
- `skin_edges`: New object with a strut along every edge.
- `profile_cut`: Cut a custom closed outline: points extruded by direction are subtracted.
- `snap_surface`: Move an object so a vertex touches the nearest edge or face of another.
- `knife_cut`: Cut faces along a line seen from the view direction. through also cuts the back.
- `create_curve_extrusion`: Extrude a line of points; closed makes a capped solid.
- `dissolve_geometry`: Dissolve vertices, edges or faces.
- `sculpt_mask`: Protect vertices from sculpting; value 0 unmasks.
- `boolean_preview`: Report what a boolean would produce without changing the scene.
- `remove_modifier`: Remove a modifier.
- `reorder_modifier`: Move a modifier up (negative) or down.
- `configure_modifier`: Change modifier parameters or enable/disable it.
- `sculpt_brush`: Sculpt along points given in object space.
- `sculpt_smooth`: Smooth along points given in object space.
- `plane_cut`: same as `bisect_mesh`
- `cap_cut_surface`: same as `fill_holes`
- `extrude_face`: same as `extrude_mesh`
- `inset_face`: same as `inset_faces`
- `loop_cut`: same as `loop_cut_mesh`
- `create_pipe`: same as `generate_pipe`
- `create_screw`: same as `generate_bolt`
- `create_loft`: same as `create_loft_surface`
- `create_sweep`: same as `create_sweep_surface`
- `validate_mesh`: same as `inspect_mesh`
- `get_topology_report`: same as `inspect_mesh`
- `boolean_difference`, `boolean_union`, `boolean_intersect`: preset `boolean_mesh`
- `extrude_individual`: Inset (fraction) and/or extrude each face separately.
- `bridge_faces`: Join two faces with the same corner count into a tunnel or handle.
- `create_rounded_box`: Box with rounded edges and corners.
- `create_arch`: Half-ring arch.
- `paint_faces`: Flat colour (#rrggbb) on faces, or the whole object.
- `create_rock`: Low-poly rock.
- `create_tree`: Low-poly pine tree with coloured trunk and leaves.
- `create_terrain`: Low-poly terrain surface.
- `linear_pattern`: Copies at a fixed step.
- `circle_pattern`: Copies around the world Y axis; count includes the original.
- `mirror_copy`: Mirrored copy across a world plane.
- `optimize_mesh`: fewer triangles on flat regions; run after cutting.
- `hole_circle`: bolt-circle pattern of holes.
- `drill_hole`: Round hole from the top of an object (local Y). depth 0 = through. bevel rounds the rim: 1 segment is a chamfer, more is round.
- `cut_pocket`: Rectangular recess from the top, with an optional bevelled or rounded rim.
- `boolean_batch`: Apply several closed cutters to one mesh as a single undo step; nothing changes if any cutter fails.
- `edge_split`: Detach faces along edges.
- `face_offset`: Move faces along their normals.
- `mark_seam`: Save (or with clear, remove) UV seams on edges; unfold_uv always uses them.
- `unfold_uv`: Unwrap by laying faces flat, cut at seams [vertexA, vertexB] (default: selected edges) and above sharp_angle degrees. Curved surfaces may overlap.
- `poke_faces`: Split faces into triangles around their centre. Uses the selection if faces is omitted.
- `duplicate_faces`: Copy faces as separate geometry.
- `fill_holes`: Close every open boundary loop with a face.
- `connect_vertices`: Cut a face between two of its non-adjacent vertices.
- `adjust_selection`: Grow, shrink or invert the face selection.
- `slice_object`: Split an object into two objects with a plane; closed meshes are capped.
- `cross_section`: New object holding the outline surface where a plane crosses the mesh.
- `radial_cut`: Cut with evenly spaced planes around an axis through the origin.
- `radial_array`: Repeat the mesh around an axis through the object origin.
- `create_gear`: Gear with straight-sided teeth and a centre bore.
- `set_dimensions`: Set exact size along the local axes.
- `measure`: World size, area and volume; with other_id, the distance between two vertices.
- `snap_transform`: Round position to a grid and rotation to an angle step.
- `snap_vertex`: Move the object so one vertex meets a vertex of another object.
- `drop_to_floor`: Rest the object on y = 0.
- `inspect_mesh`: Read-only topology report: counts, open/non-manifold edges, winding, degenerate and duplicate geometry.

Recipe for a mechanical part: create the body, `bevel_mesh`, then `boolean_batch`, then `inspect_mesh`, then `create_material`. Bevel after Boolean is refused if it would break the mesh.
