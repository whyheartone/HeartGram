"""Generates 3D heart mesh (assets/models/heart.binobj) from the HeartGram icon contour.

    python Tools/icons/make_heart_binobj.py

Requires NumPy, Pillow, SciPy, scikit-image, and Shapely 2.1 or later.
"""
import os
import struct
from collections import Counter
import numpy as np
from PIL import Image
from shapely import constrained_delaunay_triangles
from shapely.geometry import Polygon, Point
from shapely.prepared import prep
from skimage import measure

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
ICON_PATH = os.path.join(ROOT, "TMessagesProj", "src", "main", "res", "drawable-xxxhdpi", "exteraless_icon_foreground.png")
OUT_PATH = os.path.join(ROOT, "TMessagesProj", "src", "main", "assets", "models", "heart.binobj")


def load_heart_polygon():
    img = Image.open(ICON_PATH).convert("RGBA")
    alpha = np.asarray(img.getchannel("A"), dtype=np.float64) / 255.0
    contours = measure.find_contours(alpha, 0.85)
    c = max(contours, key=len)
    # Image coordinates: row (y down), col (x right) -> flip Y up for OpenGL
    pts = [(float(x), float(-y)) for y, x in c]
    poly = Polygon(pts).buffer(0).simplify(0.45, preserve_topology=True)
    minx, miny, maxx, maxy = poly.bounds
    cx = (minx + maxx) * 0.5
    cy = (miny + maxy) * 0.5
    scale = 61.0 / max(maxx - minx, maxy - miny)
    coords = [((x - cx) * scale, (y - cy) * scale) for x, y in poly.exterior.coords]
    return Polygon(coords).buffer(0)


def build_heart_mesh(poly):
    # Resample boundary smoothly for clean rim
    boundary = poly.exterior
    length = boundary.length
    n_rim = 160
    rim_pts = []
    for i in range(n_rim):
        p = boundary.interpolate(i * length / n_rim)
        rim_pts.append((p.x, p.y))
    poly_clean = Polygon(rim_pts).buffer(0)
    prep_poly = prep(poly_clean)

    minx, miny, maxx, maxy = poly_clean.bounds
    # Interior grid points
    step = 1.35
    gx = np.arange(minx + step * 0.5, maxx, step)
    gy = np.arange(miny + step * 0.5, maxy, step)
    interior_pts = []
    for y in gy:
        for x in gx:
            pt = Point(x, y)
            if prep_poly.contains(pt) and boundary.distance(pt) > step * 0.42:
                interior_pts.append((float(x), float(y)))

    points = rim_pts + interior_pts

    # Triangulate the exact rim first, then refine each face with the interior grid.
    from scipy.spatial import Delaunay
    rim_indices = {point: index for index, point in enumerate(rim_pts)}
    interior = [(n_rim + index, Point(point)) for index, point in enumerate(interior_pts)]
    triangles = []
    for region in constrained_delaunay_triangles(poly_clean).geoms:
        indices = [rim_indices[point] for point in list(region.exterior.coords)[:-1]]
        bounds = region.bounds
        indices.extend(index for index, point in interior
                       if bounds[0] < point.x < bounds[2] and bounds[1] < point.y < bounds[3]
                       and region.contains(point))
        local_faces = [(0, 1, 2)] if len(indices) == 3 else Delaunay([points[i] for i in indices]).simplices
        for local_a, local_b, local_c in local_faces:
            a, b, c = indices[local_a], indices[local_b], indices[local_c]
            triangle = Polygon([points[a], points[b], points[c]])
            triangles.append((a, b, c) if triangle.exterior.is_ccw else (a, c, b))

    def face_edges(face):
        return zip(face, (*face[1:], face[0]))

    # Split internal chords with two rim vertices so each side of the heart has
    # its own raised vertices along the chord. Only the outside rim is shared.
    rim_edges = Counter(tuple(sorted((a, b))) for face in triangles
                        for a, b in face_edges(face) if max(a, b) < n_rim)
    midpoints = {}
    for (a, b), count in rim_edges.items():
        if count == 2:
            midpoints[a, b] = len(points)
            points.append(tuple((x + y) / 2 for x, y in zip(points[a], points[b])))

    valid_tris = []
    for face in triangles:
        ring = []
        for a, b in face_edges(face):
            ring.append(a)
            midpoint = midpoints.get(tuple(sorted((a, b))))
            if midpoint is not None:
                ring.append(midpoint)
        if len(ring) == 3:
            valid_tris.append(face)
        else:
            center = Polygon([points[i] for i in ring]).centroid
            valid_tris.extend((a, b, len(points)) for a, b in face_edges(ring))
            points.append((center.x, center.y))

    used = sorted({i for face in valid_tris for i in face})
    remap = {old: new for new, old in enumerate(used)}
    valid_tris = [tuple(remap[i] for i in face) for face in valid_tris]
    n_rim = sum(i < n_rim for i in used)
    pts_2d = np.asarray(points, dtype=np.float64)[used]
    n_pts = len(pts_2d)

    # Smooth dome profile, falling to zero at the original 2D silhouette.
    dists = np.array([0.0] * n_rim + [poly_clean.exterior.distance(Point(x, y)) for x, y in pts_2d[n_rim:]])
    t = np.clip(dists / max(float(np.max(dists)), 1.0), 0.0, 1.0)
    z_vals = 9.2 * np.sqrt(1.0 - np.power(1.0 - t, 2.25))

    # Build front (+Z) and back (-Z) vertices sharing the rim at Z = 0
    # Total vertices: n_rim (shared rim) + 2 * (n_pts - n_rim) (front & back interiors)
    n_int = n_pts - n_rim
    verts = np.zeros((n_rim + 2 * n_int, 3), dtype=np.float64)
    # Rim
    verts[:n_rim, 0] = pts_2d[:n_rim, 0]
    verts[:n_rim, 1] = pts_2d[:n_rim, 1]
    verts[:n_rim, 2] = 0.0
    # Front interior
    verts[n_rim:n_rim + n_int, 0] = pts_2d[n_rim:, 0]
    verts[n_rim:n_rim + n_int, 1] = pts_2d[n_rim:, 1]
    verts[n_rim:n_rim + n_int, 2] = z_vals[n_rim:]
    # Back interior
    verts[n_rim + n_int:, 0] = pts_2d[n_rim:, 0]
    verts[n_rim + n_int:, 1] = pts_2d[n_rim:, 1]
    verts[n_rim + n_int:, 2] = -z_vals[n_rim:]

    def back_idx(idx):
        return idx if idx < n_rim else idx + n_int

    faces = []
    for a, b, c in valid_tris:
        faces.append((a, b, c))
        # Reverse winding for back face (-Z normal)
        faces.append((back_idx(a), back_idx(c), back_idx(b)))

    # Smooth vertex normals (area-weighted)
    normals = np.zeros_like(verts)
    for ia, ib, ic in faces:
        va, vb, vc = verts[ia], verts[ib], verts[ic]
        fn = np.cross(vb - va, vc - va)
        normals[ia] += fn
        normals[ib] += fn
        normals[ic] += fn
    norms_len = np.linalg.norm(normals, axis=1, keepdims=True)
    norms_len = np.where(norms_len < 1e-8, 1.0, norms_len)
    normals = normals / norms_len

    # UV coordinates in [0, 1]
    uv_w = maxx - minx
    uv_h = maxy - miny
    uvs = np.zeros((len(verts), 2), dtype=np.float64)
    uvs[:, 0] = np.clip((verts[:, 0] - minx) / uv_w, 0.0, 1.0)
    uvs[:, 1] = np.clip((verts[:, 1] - miny) / uv_h, 0.0, 1.0)

    return verts, uvs, normals, faces


def write_binobj(path, verts, uvs, normals, faces):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        flat_v = verts.astype(">f4").ravel()
        f.write(struct.pack(">i", len(flat_v)))
        f.write(flat_v.tobytes())

        flat_uv = uvs.astype(">f4").ravel()
        f.write(struct.pack(">i", len(flat_uv)))
        f.write(flat_uv.tobytes())

        flat_n = normals.astype(">f4").ravel()
        f.write(struct.pack(">i", len(flat_n)))
        f.write(flat_n.tobytes())

        # ObjLoader reads numFaces vertices (3 indices per vertex: pos, tex, norm)
        flat_idx = []
        for a, b, c in faces:
            flat_idx.extend([a, a, a, b, b, b, c, c, c])
        num_face_verts = len(faces) * 3
        f.write(struct.pack(">i", num_face_verts))
        f.write(np.array(flat_idx, dtype=">i4").tobytes())


if __name__ == "__main__":
    poly = load_heart_polygon()
    verts, uvs, normals, faces = build_heart_mesh(poly)
    write_binobj(OUT_PATH, verts, uvs, normals, faces)
    print(f"Wrote {OUT_PATH}: verts={len(verts)}, tris={len(faces)}, size={os.path.getsize(OUT_PATH)} bytes")
    print(f"Bounds X=[{verts[:,0].min():.2f}, {verts[:,0].max():.2f}] Y=[{verts[:,1].min():.2f}, {verts[:,1].max():.2f}] Z=[{verts[:,2].min():.2f}, {verts[:,2].max():.2f}]")
