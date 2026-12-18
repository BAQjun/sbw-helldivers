from pathlib import Path
import base64
from collections import defaultdict
import gzip
import json
import math
import struct
import subprocess
import sys
import zlib

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/sbw_helldiver"
MESHES = ASSETS / "models/mesh"
TEXTURES = ASSETS / "textures/mesh"

def png(path, width, height, rgba):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    pixels = b"".join(b"\0" + rgba[i:i + 4 * width] for i in range(0, len(rgba), 4 * width))
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)) +
                     chunk(b"IDAT", zlib.compress(pixels)) + chunk(b"IEND", b""))

class Mesh:
    def __init__(self):
        self.parts = {}

    def face(self, points, material, uv):
        part = self.parts.setdefault(material, dict(material=material, p=[], uv=[], indices=[], faces=[]))
        start = len(part["p"])
        part["p"].extend([round(v, 6) for v in point] for point in points)
        part["uv"].extend(uv)
        face = list(range(start, start + len(points)))
        part["faces"].append(face)
        for i in range(1, len(face) - 1):
            part["indices"].extend((face[0], face[i], face[i + 1]))

class Model:
    def __init__(self, name):
        self.name = name
        self.meshes = []
        self.nodes = []
        self.clips = {}
        self.nozzles = []
        self.exhausts = []

    def node(self, name, mesh, origin=(0, 0, 0), parent=-1):
        index = len(self.nodes)
        self.nodes.append(dict(name=name, parent=parent, mesh=len(self.meshes), t=origin,
                               r=[0, 0, 0, 1], s=[1, 1, 1]))
        self.meshes.append(list(mesh.parts.values()))
        return index

    def channel(self, clip, node, path, times, values):
        self.clips.setdefault(clip, []).append(dict(node=node, path=path, times=times,
                                                    values=values, interpolation="LINEAR"))

    def write(self, texture_base=None):
        data = dict(meshes=self.meshes, nodes=self.nodes, clips=self.clips, nozzles=self.nozzles)
        if texture_base:
            data["textureBase"] = texture_base
        if self.exhausts:
            data["exhausts"] = self.exhausts
        if getattr(self, "feed_skin", None):
            data["feedSkin"] = self.feed_skin
        path = MESHES / (self.name + ".mesh.json.gz")
        path.write_bytes(gzip.compress(json.dumps(data, separators=(",", ":")).encode(), mtime=0))
        print(self.name, sum(len(p["faces"]) for mesh in self.meshes for p in mesh), "rendered faces")

def quaternion(axis, degrees):
    a = math.radians(degrees) / 2
    return [v * math.sin(a) for v in axis] + [math.cos(a)]

def pelican(path, release):
    source = json.loads(path.read_bytes())
    model = Model("pelican_delivery")
    groups = {g["name"]: g["origin"] for g in source["groups"]}
    textures = source["textures"]
    for i, t in enumerate(textures):
        (TEXTURES / f"pelican_delivery_{i}.png").write_bytes(base64.b64decode(t["source"].split(",", 1)[1]))
    native = json.loads(release.read_bytes())["entries"]
    travel = max(abs(k["position"][0]) for k in native if "position" in k)
    nacelles = {f"{side}_engine_vector": f"attach_fx_{side}_engine" for side in ("l", "r")}
    turret_parents = {
        "gun_yaw": None,
        "gun_pitch": "gun_yaw",
        "gun_muzzle": "gun_pitch",
        "gun_piston_upper": "gun_yaw",
        "gun_piston_lower": "gun_pitch",
    }
    elements = {obj["name"]: obj for obj in source["elements"]}
    ordered = [elements[name] for name in turret_parents]
    ordered.extend(obj for obj in source["elements"] if obj["name"] not in turret_parents)
    turret_indices = {}
    for obj in ordered:
        name = obj["name"]
        moving = name.endswith(("_slider", "_arm"))
        origin = groups[name] if moving or name in nacelles or name in turret_parents else (0, 0, 16)
        mesh = Mesh()
        for face in obj["faces"].values():
            ids = face["vertices"]
            if len(ids) not in (3, 4):
                raise ValueError(f"Unexpected polygon in {name}: {len(ids)}")
            t = face["texture"]
            if t is None or t < 0:
                continue
            tex = textures[t]
            mesh.face([[ (v - o) / 16 for v, o in zip(obj["vertices"][i], origin)] for i in ids],
                      t, [[face["uv"][i][0] / tex["uv_width"], face["uv"][i][1] / tex["uv_height"]] for i in ids])
        parent = turret_parents.get(name)
        parent_origin = groups[parent] if parent else (0, 0, 16)
        local = [(a - b) / 16 for a, b in zip(origin, parent_origin)]
        index = model.node(name, mesh, local, turret_indices.get(parent, -1))
        if name in turret_parents:
            turret_indices[name] = index
        if name in nacelles:
            socket = [(v - o) / 16 for v, o in zip(groups[nacelles[name]], origin)]
            socket[1] -= .24
            model.exhausts.append(dict(node=index, origin=socket, axis=[0, -1, 0]))
        if moving:
            side = 1 if "_r_" in name else -1
            # Original clip's initial movement provides entrance timing, with the authored pivots
            # furnishing the local direction for the left and right clamp assemblies.
            times = [0, .22, .55, .95, 1.45, 2.0, 3.0]
            if name.endswith("_slider"):
                model.channel("release", index, "translation", times,
                              [[local[0] + side * travel * .5 * t, local[1], local[2]]
                               for t in [0, .02, .18, .64, .93, 1, 1]])
            else:
                model.channel("release", index, "translation", times,
                              [[local[0] + side * .604 * t, local[1], local[2]]
                               for t in [0, .02, .18, .64, .93, 1, 1]])
                model.channel("release", index, "rotation", times,
                              [quaternion((0, 0, 1), side * angle) for angle in [0, 1, 8, 27, 40, 43, 43]])
    if len(model.exhausts) != 2:
        raise ValueError("Expected two movable Pelican engines")
    model.write()

def close_wheel_rim(element, pivot):
    """Seal the hub surfaces that were hidden by the tire and its backing plate."""
    vertices = element["vertices"].copy()
    faces = element["faces"].copy()
    # Blockbench splits some vertex IDs at UV seams. Match edges by position.
    positions = {key: tuple(round(value, 4) for value in point) for key, point in vertices.items()}
    representatives = {point: key for key, point in positions.items()}
    edges = defaultdict(list)
    for face in faces.values():
        points = [positions[key] for key in face["vertices"]]
        for a, b in zip(points, points[1:] + points[:1]):
            if a != b:
                edges[tuple(sorted((a, b)))].append((a, b))

    boundary = [edge[0] for edge in edges.values() if len(edge) == 1]
    successors = dict(boundary)
    if len(successors) != len(boundary) or set(successors) != set(successors.values()):
        raise ValueError("Unexpected branched FRV rim opening")
    loops = []
    while successors:
        start = current = next(iter(successors))
        loop = []
        while True:
            loop.append(current)
            current = successors.pop(current)
            if current == start:
                break
        loops.append(loop)

    outboard = pivot[0] - element["origin"][0]
    loops.sort(key=lambda loop: abs(loop[0][0] - outboard))
    if [len(loop) for loop in loops] != [32, 16, 32]:
        raise ValueError("Expected a rear opening and two concentric front rim openings")
    back, center, outer = loops
    # The cap winds opposite the adjoining metal surfaces.
    outer.reverse()

    def center_of(loop):
        return tuple(sum(values) / len(loop) for values in zip(*loop))

    def angle(point, axis):
        return math.atan2(point[2] - axis[2], point[1] - axis[1])

    outer_axis, center_axis = center_of(outer), center_of(center)
    first_angle = angle(center[0], center_axis)
    start = min(range(len(outer)), key=lambda i: abs(math.remainder(angle(outer[i], outer_axis) - first_angle, math.tau)))
    outer = outer[start:] + outer[:start]

    # This swatch is the dark metal already used on the rim's opening edges.
    cap_uv = [199, 7]

    def add_face(*keys):
        faces[f"rim_cap_{len(faces)}"] = {
            "uv": {key: cap_uv for key in keys}, "texture": 0, "vertices": keys,
        }

    for i, point in enumerate(center):
        a, b, c = (representatives[outer[j % len(outer)]] for j in range(2 * i, 2 * i + 3))
        u, v = representatives[point], representatives[center[(i + 1) % len(center)]]
        add_face(a, b, u)
        add_face(b, c, v)
        add_face(b, v, u)

    center_key = "rim_rear_center"
    vertices[center_key] = center_of(back)
    for i, point in enumerate(back):
        add_face(representatives[back[(i + 1) % len(back)]], representatives[point], center_key)
    return {**element, "vertices": vertices, "faces": faces}


def frv(path, rim_source_path=None, supply=False, rack_clip=None, flamer=False):
    source = json.loads(path.read_bytes())
    groups = {g["uuid"]: g for g in source["groups"]}
    elements = {e["uuid"]: e for e in source["elements"]}
    textures = source["textures"]
    model = Model("frv_flamer" if flamer else "frv_supply" if supply else "frv")
    meshes, origins, ids = {}, {}, {}

    def runtime(point):
        x, y, z = point
        return (-x / 16, y / 16, -z / 16)

    def node(name, absolute, parent=None):
        meshes[name] = Mesh()
        origins[name] = absolute
        parent_origin = (0, 0, 0) if parent is None else origins[parent]
        local = tuple(a - b for a, b in zip(absolute, parent_origin))
        ids[name] = model.node(name, meshes[name], local, -1 if parent is None else ids[parent])

    node("chassis", (0, 0, 0))
    lamp_node = "frv_lamps_armed_light"
    node(lamp_node, (0, 0, 0), "chassis")
    # Body atlas UVs for the two baked auxiliary strips and four round lens caps.
    lamp_regions = [(8, 660, 166, 57), (180, 660, 166, 57)]
    lamp_regions += [(531 + 115 * i, 638, 104, 89) for i in range(4)]
    white_swatch, red_swatch = (487, 7), (519, 7)
    dynamic = {
        "steering_wheel": "chassis",
        "horizontal_axis": "chassis",
        "vertical_axis": "horizontal_axis",
        "feed_tray": "vertical_axis",
        "bolt_lever": "vertical_axis",
        "attach_mag": "vertical_axis",
        "frv_ammo_belt": "attach_mag",
        **{group["name"]: "frv_ammo_belt" for group in groups.values()
           if group["name"].startswith("frv_belt_link_")},
    }
    if supply:
        dynamic = dict.fromkeys(["steering_wheel","supply_1","supply_2","frame_top","frame_bottom","gauge_scale","roof_traverse"],"chassis")
        dynamic["roof_elevation_01"] = "roof_traverse"
        dynamic["roof_elevation_02"] = "roof_elevation_01"
        dynamic["roof_sensor"] = "roof_elevation_02"
    if flamer:
        dynamic = {"steering_wheel": "chassis", "horizontal_axis": "chassis", "vertical_axis": "horizontal_axis"}
    wheel_rotations = []
    for side in ("l", "r"):
        for end, axle in (("f", "front"), ("b", "rear")):
            for suffix in ("lower_wishbone", "upper_wishbone", "powercoupling", "upper_shocks", "lower_shocks", "spring"):
                dynamic[f"{side}_{end}_{suffix}"] = "chassis"
            translation = f"{side}_{axle}_translation"
            steering = f"{side}_{axle}_steering"
            dynamic[translation] = "chassis"
            if end == "f":
                dynamic[steering] = translation
            rotation = f"{side}_{axle}_rotation"
            dynamic[rotation] = steering if end == "f" else translation
            wheel_rotations.append(rotation)
    groups_by_name = {g["name"]: g for g in groups.values()}
    for name, parent in dynamic.items():
        node(name, runtime(groups_by_name[name]["origin"]), parent)
    wheel_rims = {}

    skin_path = path.with_name("FRV-HMG-skin.json")
    skin_source = json.loads(skin_path.read_bytes()) if skin_path.exists() else {}
    skin_vertices, skin_faces = [], []
    model.feed_skin = {"vertices": skin_vertices, "faces": skin_faces} if skin_source else None

    def emit(element, owner, mesh):
        if any(element.get("rotation", (0, 0, 0))):
            raise ValueError(f"Unexpected element rotation: {element['name']}")
        origin = origins[owner]
        # Blockbench mesh vertices are relative to the element origin.
        element_origin = element.get("origin", (0, 0, 0))
        skin = skin_source.get(element["uuid"], {})
        blended = set(skin.get("faces", []))
        vertex_cache = {}
        for face_key, face in element["faces"].items():
            vertex_ids = face["vertices"]
            if len(vertex_ids) not in (3, 4):
                raise ValueError(f"Unexpected polygon: {element['name']}")
            material = face["texture"]
            if material is None or material < 0:
                continue
            texture = textures[material]
            points = []
            for i in vertex_ids:
                world_point = tuple(v + offset for v, offset in zip(element["vertices"][i], element_origin))
                points.append(tuple(v - pivot for v, pivot in zip(runtime(world_point), origin)))
            uv = [[face["uv"][i][0] / texture["uv_width"], face["uv"][i][1] / texture["uv_height"]]
                  for i in vertex_ids]
            if face_key in blended:
                indices = []
                for key, texcoord in zip(vertex_ids, uv):
                    cache_key = (key, tuple(texcoord))
                    if cache_key not in vertex_cache:
                        weights = skin["vertices"][key]
                        # Propagate any later author edits to the bind-space offsets.
                        edited = [a + b for a, b in zip(element["vertices"][key], element_origin)]
                        delta = [v - sum(w * p[i] for _, w, p in weights) for i, v in enumerate(edited)]
                        influences = []
                        for joint, weight, bind in weights:
                            point = runtime([v + d for v, d in zip(bind, delta)])
                            local = [v - o for v, o in zip(point, origins[joint])]
                            influences.append([ids[joint], weight, *local])
                        vertex_cache[cache_key] = len(skin_vertices)
                        rest = [v - o for v, o in zip(runtime(edited), origins["attach_mag"])]
                        skin_vertices.append([*texcoord, influences, *rest])
                    indices.append(vertex_cache[cache_key])
                skin_faces.append([ids[owner], material, *indices])
                continue
            mesh.face(points, material, uv)
            if owner == "chassis" and material == 0:
                pixels = [face["uv"][i] for i in vertex_ids]
                swatch = all(tuple(pixel) == white_swatch for pixel in pixels) or \
                         all(tuple(pixel) == red_swatch for pixel in pixels)
                baked_lens = any(all(x <= u <= x + w and y <= v <= y + h for u, v in pixels)
                                 for x, y, w, h in lamp_regions)
                if swatch or baked_lens:
                    meshes[lamp_node].face(points, material, uv)

    visited = set()

    def walk(entry, owner):
        if isinstance(entry, str):
            if entry in visited:
                raise ValueError(f"Duplicate outliner element: {entry}")
            visited.add(entry)
            element = elements[entry]
            if not supply and not flamer and owner in wheel_rotations and element["name"] == "车轮 · 轮毂总成":
                wheel_rims[owner] = close_wheel_rim(element, groups_by_name[owner]["origin"])
            emit(element, owner, meshes[owner])
            return
        group = groups[entry["uuid"]]
        if any(group.get("rotation", (0, 0, 0))):
            raise ValueError(f"Unexpected group rotation: {group['name']}")
        if group["name"] in dynamic:
            owner = group["name"]
        for child in entry["children"]:
            walk(child, owner)

    for entry in source["outliner"]:
        walk(entry, "chassis")
    if visited != elements.keys():
        raise ValueError("Some FRV elements are absent from the outliner")
    if flamer:
        import shutil
        model.meshes = [list(mesh.parts.values()) for mesh in meshes.values()]
        for i, texture in enumerate(textures):
            (TEXTURES / f"frv_flamer_{i}.png").write_bytes(base64.b64decode(texture["source"].split(",", 1)[1]))
        shutil.copyfile(TEXTURES/"frv_0_glow.png", TEXTURES/"frv_flamer_0_glow.png")
        model.write()
        return
    if supply:
        import copy, shutil
        # Folded transport pose from ammo_rack_mounted_turret/deploy, before release.
        for joint, angle in (("roof_elevation_01", -16.0), ("roof_elevation_02", 16.17)):
            a = math.radians(angle) / 2
            model.channel("transport", ids[joint], "rotation", [0, 1], [[math.sin(a), 0, 0, math.cos(a)]] * 2)
        # Native rack translation channels. Retarget the advancing box to the edited slot spacing.
        entries = json.loads(rack_clip.read_bytes())["entries"]
        for bone, name in [(2, "frame_top"), (3, "frame_bottom"), (6, "supply_1"), (8, "supply_2")]:
            axis = 2 if bone == 8 else 1
            keys = [(e["header"]["time"], e["position"][axis]) for e in entries
                    if e["header"]["bone"] == bone and "position" in e]
            values = []
            for _, value in keys:
                point = list(origins[name])
                if bone == 6:
                    spacing = origins["supply_2"][2] - origins[name][2]
                    point[2] += spacing * (value - keys[-1][1]) / (keys[0][1] - keys[-1][1])
                elif bone == 8:
                    point[1] += value - keys[-1][1]
                else:
                    point[2] += value - keys[0][1]
                values.append(point)
            model.channel("restock", ids[name], "translation", [t for t, _ in keys], values)
        node("gauge_red", origins["gauge_scale"], "chassis")
        meshes["gauge_red"] = copy.deepcopy(meshes["gauge_scale"])
        for part in meshes["gauge_red"].parts.values():
            part["uv"] = [[848/1024,16/1024] for _ in part["uv"]]
        model.meshes = [list(mesh.parts.values()) for mesh in meshes.values()]
        for i, texture in enumerate(textures[:5]):
            (TEXTURES / f"frv_supply_{i}.png").write_bytes(base64.b64decode(texture["source"].split(",", 1)[1]))
        shutil.copyfile(TEXTURES/"frv_0_glow.png", TEXTURES/"frv_supply_0_glow.png")
        model.write()
        return
    bare_rims = Model("frv_bare_rims")
    for wheel in wheel_rotations:
        mesh = Mesh()
        emit(wheel_rims[wheel], wheel, mesh)
        bare_rims.node(wheel, mesh, origins[wheel])
    bare_rims.write(texture_base="frv")
    if rim_source_path is not None:
        rim_groups = [groups_by_name[wheel] for wheel in wheel_rotations]
        rim_source = {
            "meta": source["meta"], "name": "FRV 爆胎轮毂", "resolution": source["resolution"],
            "elements": list(wheel_rims.values()), "groups": rim_groups,
            "outliner": [{"uuid": group["uuid"], "isOpen": False,
                          "children": [wheel_rims[group["name"]]["uuid"]]} for group in rim_groups],
            "textures": textures[:1], "animations": [],
        }
        rim_source_path.write_text(json.dumps(rim_source, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    for animation in source.get("animations", []):
        clip = animation["name"]
        if clip not in ("reload", "feed"):
            continue
        for uuid, animator in animation["animators"].items():
            name = groups[uuid]["name"]
            for channel in ("position", "rotation"):
                frames = sorted(
                    (frame for frame in animator["keyframes"] if frame["channel"] == channel),
                    key=lambda frame: frame["time"],
                )
                if not frames:
                    continue
                points = [tuple(float(frame["data_points"][0][axis]) for axis in "xyz")
                          for frame in frames]
                if channel == "position":
                    values = [[a + b for a, b in zip(model.nodes[ids[name]]["t"], runtime(point))]
                              for point in points]
                else:
                    # Conjugate the Blockbench ZYX rotation by the game Y half-turn.
                    values = []
                    for x, y, z in points:
                        sx, sy, sz = (math.sin(math.radians(v) / 2) for v in (-x, y, -z))
                        cx, cy, cz = (math.cos(math.radians(v) / 2) for v in (-x, y, -z))
                        values.append([sx*cy*cz - cx*sy*sz, cx*sy*cz + sx*cy*sz,
                                       cx*cy*sz - sx*sy*cz, cx*cy*cz + sx*sy*sz])
                target = "translation" if channel == "position" else "rotation"
                model.channel(clip, ids[name], target, [frame["time"] for frame in frames], values)

    model.meshes = [list(mesh.parts.values()) for mesh in meshes.values()]
    for i, texture in enumerate(textures):
        (TEXTURES / f"frv_{i}.png").write_bytes(base64.b64decode(texture["source"].split(",", 1)[1]))
    width, height = textures[0]["width"], textures[0]["height"]
    if (width, height) != (1024, 1024) or not meshes[lamp_node].parts:
        raise ValueError("FRV lamp UVs no longer match the body atlas")
    body = subprocess.check_output(["ffmpeg", "-v", "error", "-i", str(TEXTURES / "frv_0.png"),
                                    "-frames:v", "1", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"])
    glow = bytearray(width * height * 4)
    for x, y, w, h in lamp_regions:
        for row in range(y, y + h):
            for column in range(x, x + w):
                pixel = row * width + column
                r, g, b = body[pixel * 3:pixel * 3 + 3]
                # The warm lens pixels are baked into the same footprint as the dark bezels.
                if r >= 165 and g >= 155 and b >= 130:
                    glow[pixel * 4:pixel * 4 + 4] = bytes((min(255, r + 37), min(255, g + 31), min(255, b + 24), 255))
    for (x, y), color in ((white_swatch, (250, 244, 216, 255)), (red_swatch, (242, 46, 21, 255))):
        for row in range(y - 1, y + 2):
            for column in range(x - 1, x + 2):
                pixel = (row * width + column) * 4
                glow[pixel:pixel + 4] = bytes(color)
    png(TEXTURES / "frv_0_glow.png", width, height, glow)
    model.write()

def icon(path, identifier="fast_recon_vehicle"):
    src=subprocess.check_output(["ffmpeg","-v","error","-i",str(path),"-vf","scale=64:64:flags=neighbor",
                                 "-frames:v","1","-f","rawvideo","-pix_fmt","rgba","-"])
    reference=ASSETS/"textures/item/mini_missile_silo_stratagem.png"
    std=subprocess.check_output(["ffmpeg","-v","error","-i",str(reference),"-vf","scale=64:64:flags=neighbor",
                                 "-frames:v","1","-f","rawvideo","-pix_fmt","rgba","-"])
    item, hud = bytearray(), bytearray()
    blue=(76,188,214)
    for i in range(0,len(src),4):
        r,g,b,a=src[i:i+4]
        amount=(r+g)/255
        rgb=tuple(round((rgb0*max(0,1-min(1,amount))+rgb1*r/255+rgb2*g/255)/max(1,amount))
                  for rgb0,rgb1,rgb2 in zip((11,23,36),blue,(239,237,219)))
        y, x = divmod(i // 4, 64)
        # The extracted glyph has no card frame. Reuse the matching blue stratagem's outer rim.
        if min(x, y, 63 - x, 63 - y) < 3:
            item.extend(std[i:i+4])
        else:
            item.extend((*rgb,a))
        hud.extend((255,255,255,max(r,g)*a//255))
    png(ASSETS/f"textures/item/{identifier}_stratagem.png",64,64,item)
    png(ASSETS/f"textures/gui/stratagem/{identifier}.png",64,64,hud)

if __name__ == "__main__":
    if sys.argv[1:2] == ["--flamer"]:
        frv(Path(sys.argv[2]), flamer=True)
        icon(Path(sys.argv[3]), "frv_flamer")
        sys.exit(0)
    if sys.argv[1:2] == ["--supply"]:
        frv(Path(sys.argv[2]), supply=True, rack_clip=Path(sys.argv[4]))
        icon(Path(sys.argv[3]),"frv_supply")
        sys.exit(0)
    if len(sys.argv) in (3, 4) and sys.argv[1] == "--frv-only":
        frv(Path(sys.argv[2]), Path(sys.argv[3]) if len(sys.argv) == 4 else None)
        sys.exit(0)
    if len(sys.argv) == 4 and sys.argv[1] == "--pelican-only":
        pelican(Path(sys.argv[2]), Path(sys.argv[3]))
        sys.exit(0)
    if len(sys.argv) != 3:
        sys.exit("Usage: export_frv_delivery.py <art-project> <extracted-frv-icon.png>")
    delivery = Path(sys.argv[1]) / "outputs/当前交付"
    model = delivery / "模型/鹈鹕/鹈鹕_FRV吊运型.bbmodel"
    release = delivery / ("参考资料/鹈鹕/原始解包/content/fac_helldivers/vehicles/"
                          "shuttle_transport/animation/clamps/frv_releases.animation.json")
    pelican(model, release)
    frv(delivery / "模型/FRV/FRV_快速侦察载具.bbmodel")
    icon(Path(sys.argv[2]))
