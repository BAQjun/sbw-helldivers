from pathlib import Path
import base64
import gzip
import json
import math

ROOT = Path(__file__).resolve().parents[1]
SOURCE = next((ROOT / "art/models").rglob("*弹盾牌.bbmodel"))
ASSETS = ROOT / "src/main/resources/assets/sbw_helldiver"
model = json.loads(SOURCE.read_text(encoding="utf-8"))
elements = {part["uuid"]: part for part in model["elements"]}
groups = {group["uuid"]: group for group in model["groups"]}
nodes, meshes, channels = [], [], []
collapsed, extended = (next(a for a in model["animations"] if a["name"] == name)
                       for name in ("collapsed", "extended"))

def pose(clip, group, channel):
    frames = clip["animators"][group]["keyframes"]
    frame = next(f for f in frames if f["channel"] == channel)["data_points"][0]
    return [float(frame[key]) for key in "xyz"]

def points(vertices, origin):
    return tuple((p - o) / 16 for p, o in zip(vertices, origin))

texture, = model["textures"]
for branch in model["outliner"]:
    group = groups[branch["uuid"]]
    part, = (elements[node] for node in branch["children"])
    origin = group["origin"]
    assert not any(part["origin"] + part["rotation"] + group["rotation"])
    nodes.append(dict(name=group["name"], parent=-1, mesh=len(meshes),
                      t=points(origin, [0, 0, 0]), r=[0, 0, 0, 1], s=[1, 1, 1]))
    positions, uvs, faces, indices, cache = [], [], [], [], {}
    for face in part["faces"].values():
        assert face["texture"] == 0
        face_indices = []
        for vertex in face["vertices"]:
            position = points(part["vertices"][vertex], origin)
            u, v = face["uv"][vertex]
            uv = (u / texture["uv_width"], v / texture["uv_height"])
            key = (position, uv)
            if key not in cache:
                cache[key] = len(positions)
                positions.append(position)
                uvs.append(uv)
            face_indices.append(cache[key])
        assert len(face_indices) in (3, 4)
        faces.append(face_indices)
        for i in range(1, len(face_indices) - 1):
            indices.extend((face_indices[0], face_indices[i], face_indices[i+1]))
    meshes.append([dict(material=0, p=positions, uv=uvs, faces=faces, indices=indices)])
    key = group["uuid"]
    translations = [tuple((a+b)/16 for a,b in zip(origin, pose(clip, key, "position")))
                    for clip in (collapsed, extended)]
    rotations = []
    for clip in (collapsed, extended):
        x, y, z = pose(clip, key, "rotation")
        assert y == z == 0
        angle = math.radians(x) / 2
        rotations.append([math.sin(angle), 0, 0, math.cos(angle)])
    for path, values in (("translation", translations), ("rotation", rotations)):
        if values[0] != values[1]:
            channels.append(dict(node=len(nodes)-1, path=path, times=[0, 1],
                                 values=values, interpolation="LINEAR"))
runtime = dict(nodes=nodes, meshes=meshes, clips={"extend": channels}, nozzles=[])
encoded = gzip.compress(json.dumps(runtime, separators=(",", ":")).encode(), mtime=0)
image = base64.b64decode(texture["source"].split(",", 1)[1])
(ASSETS / "models/mesh/ballistic_shield.mesh.json.gz").write_bytes(encoded)
(ASSETS / "textures/mesh/ballistic_shield_0.png").write_bytes(image)
print(f"{sum(len(mesh[0]['indices'])//3 for mesh in meshes)} shield triangles")
