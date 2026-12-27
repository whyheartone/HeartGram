"""Generate the support-only closed heart in Telegram's BinaryObj format."""
import math
from pathlib import Path
import struct
import sys

MODELS = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main/assets/models"


def original_outline(samples):
    """Measure the radial envelope of the original projected triangle soup in XY."""
    with (MODELS / "heart.binobj").open("rb") as model:
        def read_array():
            n, = struct.unpack(">i", model.read(4))
            return struct.unpack(f">{n}f", model.read(n * 4))

        coords = read_array()
        read_array()  # UVs
        read_array()  # normals
        corners, = struct.unpack(">i", model.read(4))
        faces = [v for v, _, _ in struct.iter_unpack(">iii", model.read(corners * 12))]
    xy = tuple(zip(coords[::3], coords[1::3]))
    edges = set()
    for a, b, c in zip(faces[::3], faces[1::3], faces[2::3]):
        edges.update(tuple(sorted((u, v))) for u, v in ((a, b), (b, c), (c, a)) if u != v)
    segments = [(xy[u], xy[v]) for u, v in sorted(edges)]

    def radius(theta):
        x, y = math.sin(theta), math.cos(theta)
        result = 0.0
        for (ax, ay), (bx, by) in segments:
            aa, bb = ax*y-ay*x, bx*y-by*x
            if (aa > 0) != (bb > 0):
                t = aa / (aa-bb)
                result = max(result, (ax+t*(bx-ax))*x + (ay+t*(by-ay))*y)
        return result

    # Mirror-average the small asymmetry of the source.
    return [(radius(t) + radius(-t)) * .5
            for t in (math.tau*i/samples for i in range(samples))]


def build():
    samples = 256
    radii = original_outline(samples)
    base = sum(radii) / samples
    # Round the original point and cleft very slightly. Fade higher-frequency
    # shape details toward the interior so they cannot make radial ridges.
    harmonics = [(2/samples)*sum(r*math.cos(math.tau*k*j/samples) for j,r in enumerate(radii))
                 * math.exp(-.5*(.057*k)**2) for k in range(1, 25)]
    # Put more samples at the cleft, tip and widest ring. Derive the
    # normals from the surface, so highlight symmetry is independent of
    # the diagonal selected for each pair of triangles.
    width, rings = 128, 28
    depth = 14.1
    positions = [(0, 0, -depth)]
    normals = [(0, 0, -1)]
    powers = [max(1, k * .45) for k in range(1, len(harmonics)+1)]
    table = []
    for j in range(width):
        t = math.tau*j/width
        theta = t - .14*math.sin(2*t)
        table.append((math.sin(theta), math.cos(theta),
                      [a*math.cos(k*theta) for k,a in enumerate(harmonics, 1)],
                      [-k*a*math.sin(k*theta) for k,a in enumerate(harmonics, 1)]))
    for ring in range(1, rings):
        t = math.pi * (ring / rings - .5)
        angle = t - .09*math.sin(2*t)
        rho = math.cos(angle)
        depth_z = depth * math.sin(angle)
        weight = [rho ** p for p in powers]
        for sx, cy, terms, slopes in table:
            radius = rho * (base + sum(a*b for a,b in zip(weight, terms)))
            positions.append((sx*radius, cy*radius, depth_z))
            dr_theta = rho * sum(a*b for a,b in zip(weight, slopes))
            dr_angle = -math.sin(angle) * (base + sum((p+1)*a*b for p,a,b in zip(powers, weight, terms)))
            n = (depth*rho*(sx*radius - cy*dr_theta),
                 depth*rho*(cy*radius + sx*dr_theta), -radius*dr_angle)
            length = math.hypot(*n)
            normals.append(tuple(v / length for v in n))
    positions.append((0, 0, depth))
    normals.append((0, 0, 1))

    def index(r, j):
        return 1 + (r - 1) * width + j % width

    triangles = []
    for j in range(width):
        triangles.append((0, index(1, j), index(1, j + 1)))
        for r in range(1, rings - 1):
            a, b = index(r, j), index(r, j + 1)
            c, d = index(r + 1, j + 1), index(r + 1, j)
            triangles.extend(((a, c, b), (a, d, c)))
        triangles.append((index(rings - 1, j), len(positions) - 1, index(rings - 1, j + 1)))

    def section(points):
        values = [0.0 if abs(value) < 1e-12 else value for point in points for value in point]
        return struct.pack(f">i{len(values)}f", len(values), *values)

    mesh = bytearray(section(positions) + section([(0, 0)]) + section(normals))
    mesh.extend(struct.pack(">i", len(triangles) * 3))
    for face in triangles:
        for vertex in face:
            mesh.extend(struct.pack(">iii", vertex, 0, vertex))
    return mesh


if __name__ == "__main__":
    (Path(sys.argv[1]) if len(sys.argv) > 1 else MODELS / "support_heart.binobj").write_bytes(build())
