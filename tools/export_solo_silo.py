from pathlib import Path
import argparse
import base64
import collections
import gzip
import json
import math
import shutil

MODELS = {"solo_silo": "导弹井", "silo_designator": "手持控制器", "solo_silo_missile": "导弹"}
MOVING = {"lid_hinge", "td_arm", "td_cradle"}
OMIT = {"target_designator", "missile_attach"}


def export(source, root, name):
    model = json.loads(source.read_text(encoding="utf-8-sig"))
    groups = {group["uuid"]: group for group in model["groups"]}
    assignments = {}
    pivots = {}

    def assign(entries, node):
        for entry in entries:
            if isinstance(entry, str):
                assignments[entry] = node
            else:
                group = groups[entry["uuid"]]
                child = group["name"]
                pivots[child] = group["origin"]
                assign(entry["children"], child if child in MOVING | OMIT else node)

    assign(model["outliner"], "body")
    batches = collections.defaultdict(dict)
    caches = collections.defaultdict(dict)
    textures = model["textures"]
    for element in model["elements"]:
        if not element.get("export", True):
            continue
        node = assignments[element["uuid"]] if name == "solo_silo" else "body"
        if name == "solo_silo" and node in OMIT:
            continue
        is_scope_tube = False
        if name == "silo_designator":
            vertices = element["vertices"]
            if element["name"] in {"目镜", "物镜"}:
                node = "scope_glass"
            elif min(position[1] for position in vertices.values()) > 1.86:
                node = "scope_shell"
            is_scope_tube = element["name"] == "镜筒"
        front_x = min(position[0] for position in element["vertices"].values()) if is_scope_tube else None
        assert element["type"] == "mesh" and not any(element.get("rotation", [])) and not any(element.get("origin", [])), element["name"]
        for face in element["faces"].values():
            face_node = node
            if front_x is not None and all(abs(element["vertices"][key][0] - front_x) < .001 for key in face["vertices"]):
                face_node = "scope_front_rim"
            pivot = pivots["lid_hinge"] if face_node == "lid_hinge" else (0, 0, 0)
            material = face["texture"]
            texture = textures[material]
            primitive = batches[face_node].setdefault(material, {"material": material, "p": [], "uv": [], "faces": [], "indices": []})
            cache = caches[face_node, material]
            indices = []
            for key in face["vertices"]:
                position = tuple((v - p) / 16 for v, p in zip(element["vertices"][key], pivot))
                u, v = face["uv"][key]
                uv = (u / texture["uv_width"], v / texture["uv_height"])
                index = cache.get((position, uv))
                if index is None:
                    index = len(primitive["p"])
                    cache[position, uv] = index
                    primitive["p"].append(position)
                    primitive["uv"].append(uv)
                indices.append(index)
            assert len(indices) in (3, 4), element["name"]
            primitive["faces"].append(indices)
            for index in range(1, len(indices) - 1):
                primitive["indices"].extend((indices[0], indices[index], indices[index + 1]))

    meshes, nodes = [], []
    for node, primitives in batches.items():
        pivot = [v / 16 for v in pivots[node]] if node == "lid_hinge" else (0, 0, 0)
        nodes.append({"name": node, "parent": -1, "mesh": len(meshes),
                      "t": pivot, "r": [0, 0, 0, 1], "s": [1, 1, 1]})
        meshes.append(list(primitives.values()))

    clips = {}
    if name == "solo_silo":
        lid = next(i for i, node in enumerate(nodes) if node["name"] == "lid_hinge")
        angles = [-117, -108, -73, -20, 0]
        values = [[math.sin(math.radians(a) / 2), 0, 0, math.cos(math.radians(a) / 2)] for a in angles]
        clips["lid"] = [{"node": lid, "path": "rotation", "interpolation": "LINEAR",
                         "times": [0, .16, .44, .72, 1], "values": values}]
    assets = root / "src/main/resources/assets/sbw_helldiver"
    runtime = json.dumps({"nodes": nodes, "meshes": meshes, "clips": clips, "nozzles": []}, separators=(",", ":"))
    (assets / f"models/mesh/{name}.mesh.json.gz").write_bytes(gzip.compress(runtime.encode(), mtime=0))
    for index in sorted({mesh["material"] for primitives in meshes for mesh in primitives}):
        png = base64.b64decode(textures[index]["source"].split(",", 1)[1])
        (assets / f"textures/mesh/{name}_{index}.png").write_bytes(png)

    source_dir = root / "art/models/导弹井"
    source_dir.mkdir(exist_ok=True, parents=True)
    if source.resolve() != (source_dir / source.name).resolve():
        shutil.copy2(source, source_dir / source.name)
    print(name, sum(len(mesh["indices"]) // 3 for primitives in meshes for mesh in primitives), "triangles")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Export the authored silo, launch missile and held designator.")
    parser.add_argument("source", type=Path)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    for model, stem in MODELS.items():
        export(args.source / f"{stem}.bbmodel", args.root, model)


