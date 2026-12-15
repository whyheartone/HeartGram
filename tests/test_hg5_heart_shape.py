"""Protect the familiar silhouette of HeartGram's replacement solid support heart."""
import math
from pathlib import Path
import runpy
import struct
from collections import Counter

ROOT = Path(__file__).resolve().parents[1]
MODELS = ROOT / "TMessagesProj/src/main/assets/models"


def read_model(path):
    with path.open("rb") as model:
        def array():
            count, = struct.unpack(">i", model.read(4))
            return struct.unpack(f">{count}f", model.read(4 * count))

        points, _, normal_values = array(), array(), array()
        corners, = struct.unpack(">i", model.read(4))
        indices = [p for p, _, n in struct.iter_unpack(">iii", model.read(corners * 12))]
    return (list(zip(points[::3], points[1::3], points[2::3])),
            list(zip(normal_values[::3], normal_values[1::3], normal_values[2::3])),
            list(zip(indices[::3], indices[1::3], indices[2::3])))


def silhouette(model, yaw, size=120):
    """Same yaw, fov ~53.13°, camera distance 100 used by the Android renderer."""
    points, _, faces = model
    sine, cosine = math.sin(math.radians(yaw)), math.cos(math.radians(yaw))
    projected = [(size * (.5+(x*cosine+z*sine)/(100+x*sine-z*cosine)),
                  size * (.5+y/(100+x*sine-z*cosine))) for x, y, z in points]
    mask = set()
    for a, b, c in faces:
        ax, ay = projected[a]
        bx, by = projected[b]
        cx, cy = projected[c]
        abx, aby = bx-ax, by-ay
        bcx, bcy = cx-bx, cy-by
        cax, cay = ax-cx, ay-cy
        for y in range(math.ceil(min(ay,by,cy)-.5), math.floor(max(ay,by,cy)-.5)+1):
            py=y+.5
            for x in range(math.ceil(min(ax,bx,cx)-.5), math.floor(max(ax,bx,cx)-.5)+1):
                px=x+.5
                d1=abx*(py-ay)-aby*(px-ax)
                d2=bcx*(py-by)-bcy*(px-bx)
                d3=cax*(py-cy)-cay*(px-cx)
                if min(d1,d2,d3) >= 0 or max(d1,d2,d3) <= 0:
                    mask.add((x,y))
    return mask


def test_support_heart_preserves_legacy_contour_and_is_closed():
    original = read_model(MODELS / "heart.binobj")
    replacement = read_model(MODELS / "support_heart.binobj")
    positions, normals, faces = replacement
    assert len(positions) == len(normals)
    assert all(abs(sum(v*v for v in vector)-1) < 1e-5 for vector in normals)
    edges = Counter((a,b) for i,j,k in faces for a,b in ((i,j),(j,k),(k,i)))
    assert all(a != b and count == edges[b,a] == 1 for (a,b),count in edges.items())
    # Closed, with one shared mesh (spherical topology) instead of coincident shells.
    assert len(positions) - len(edges)//2 + len(faces) == 2
    for yaw in (-25,0,25):
        a,b = silhouette(original,yaw),silhouette(replacement,yaw)
        assert len(a & b) > len(a | b) * .96


def test_support_heart_asset_can_be_regenerated():
    tool = runpy.run_path(str(ROOT / "Tools/GenerateSupportHeart.py"))
    assert tool["build"]() == (MODELS / "support_heart.binobj").read_bytes()
