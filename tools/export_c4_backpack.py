"""Export the C4 backpack, charge and remote from their authored Blockbench meshes."""
import argparse
import base64
import gzip
import json
import struct
import zlib
from pathlib import Path


SOURCES = {"c4_backpack": "C4炸弹背包", "c4_charge": "单枚C4", "c4_remote": "C4遥控器"}


def export(source: Path, root: Path, model_name: str):
    model = json.loads(source.read_text(encoding="utf-8-sig"))
    textures = model["textures"]
    groups = {group["uuid"]: group["name"] for group in model.get("groups", [])}
    cases = {
        uuid: name.removesuffix("_scale")
        for group in model["outliner"]
        if isinstance(group, dict) and (name := groups.get(group["uuid"], "")).startswith("ammo_box_")
        for uuid in group["children"]
    }
    batches = {}
    vertices = {}
    case_nodes = set()
    for element in model["elements"]:
        if not element.get("export", True):
            continue
        if element["type"] != "mesh" or any(element["rotation"]) or any(element["origin"]):
            raise ValueError(f"Expected a baked mesh for {element['name']}")
        name = cases.get(element["uuid"], "frame")
        if model_name == "c4_charge" and element["name"] == "红色拨片":
            name = "charge_armed_light"
        if name.startswith("ammo_box_"):
            case_nodes.add(name)
        for face in element["faces"].values():
            material = face["texture"]
            texture = textures[material]
            key = (name, material)
            primitive = batches.setdefault(name, {}).setdefault(material, {
                "material": material, "p": [], "uv": [], "faces": [], "indices": [],
            })
            cache = vertices.setdefault(key, {})
            face_indices = []
            for vertex in face["vertices"]:
                position = tuple(value / 16 for value in element["vertices"][vertex])
                u, v = face["uv"][vertex]
                uv = (u / texture["uv_width"], v / texture["uv_height"])
                index = cache.get((position, uv))
                if index is None:
                    index = len(primitive["p"])
                    cache[position, uv] = index
                    primitive["p"].append(position)
                    primitive["uv"].append(uv)
                face_indices.append(index)
            if len(face_indices) not in (3, 4):
                raise ValueError(f"Expected triangles or quads for {element['name']}")
            primitive["faces"].append(face_indices)
            for index in range(1, len(face_indices) - 1):
                primitive["indices"].extend((face_indices[0], face_indices[index], face_indices[index + 1]))

    if model_name == "c4_backpack" and case_nodes != {f"ammo_box_{i:02}" for i in range(1, 7)}:
        raise ValueError("Expected six separate backpack charges")
    nodes = []
    meshes = []
    for name, primitives in sorted(batches.items()):
        nodes.append({"name": name, "parent": -1, "mesh": len(meshes),
                      "t": [0, 0, 0], "r": [0, 0, 0, 1], "s": [1, 1, 1]})
        meshes.append(list(primitives.values()))

    assets = root / "src/main/resources/assets/sbw_helldiver"
    runtime = json.dumps({"nodes": nodes, "meshes": meshes, "clips": {}, "nozzles": []}, separators=(",", ":"))
    (assets / f"models/mesh/{model_name}.mesh.json.gz").write_bytes(gzip.compress(runtime.encode(), mtime=0))
    for index, texture in enumerate(textures):
        png = base64.b64decode(texture["source"].split(",", 1)[1])
        (assets / f"textures/mesh/{model_name}_{index}.png").write_bytes(png)
    if model_name == "c4_charge":
        # Only the switch mesh is drawn in the emissive pass.
        def chunk(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

        png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0))
        png += chunk(b"IDAT", zlib.compress(bytes((0, 255, 34, 22, 255)))) + chunk(b"IEND", b"")
        (assets / "textures/mesh/c4_charge_0_glow.png").write_bytes(png)
    triangle_count = sum(len(primitive["indices"]) // 3 for mesh in meshes for primitive in mesh)
    print(f"{model_name}: {len(nodes)} nodes, {triangle_count} triangles")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    for model_name, stem in SOURCES.items():
        export(args.source / f"{stem}.bbmodel", args.root, model_name)
