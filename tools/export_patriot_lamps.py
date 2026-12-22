"""Split the baked Patriot hull into ordinary and emissive faces after mesh export."""
import gzip
import json

from PIL import Image
from export_frv_delivery import MESHES, TEXTURES, Mesh, png


def main():
    path = MESHES / "patriot.mesh.json.gz"
    data = json.loads(gzip.decompress(path.read_bytes()))
    nodes = {n["name"]: n for n in data["nodes"]}
    hull = nodes["hull"]
    key = "patriot_lamps_armed_light"
    if key not in nodes:
        shell, lights = Mesh(), Mesh()
        source, = data["meshes"][hull["mesh"]]
        for face in source["faces"]:
            points = [source["p"][i] for i in face]
            uv = [source["uv"][i] for i in face]
            # Original m_emissives surfaces, in the closed-cockpit export's
            # coordinate system. The two front lenses are baked into dark bezels.
            front = all(.50 < abs(x) < .66 and 3.36 < y < 3.43 and .6176 < z < .618
                        for x, y, z in points)
            rear = all(.17 < abs(x) < .33 and 2.48 < y < 2.58 and -1.275 < z < -1.269
                       for x, y, z in points) and all(591 < u*2048 < 625 for u, _ in uv)
            (lights if front or rear else shell).face(points, source["material"], uv)
        lamp = lights.parts[0]
        assert len(lamp["indices"]) == 108*3, "Check lamp locations after model changes"
        assert len(lamp["indices"])+len(shell.parts[0]["indices"]) == len(source["indices"])
        data["meshes"][hull["mesh"]] = [shell.parts[0]]
        data["nodes"].append(dict(hull, name=key, mesh=len(data["meshes"])))
        data["meshes"].append([lamp])
        path.write_bytes(gzip.compress(json.dumps(data, separators=(",", ":")).encode(), mtime=0))

    # Generate a separate material channel. Leave the original albedo intact.
    atlas = Image.open(TEXTURES / "patriot_0.png").convert("RGB")
    assert atlas.size == (2048, 2048)
    pixels = bytearray(2048*2048*4)
    for x0, y0, x1, y1, rgb in [
        (1785, 336, 1999, 430, (255, 243, 201)),
        (1785, 450, 1999, 544, (255, 243, 201)),
        (590, 2022, 626, 2042, (255, 135, 38)),
    ]:
        for y in range(y0, y1):
            for x in range(x0, x1):
                _, g, _ = atlas.getpixel((x, y))
                intensity = max(0, min(1, (g-65)/161))
                if intensity:
                    i = 4*(2048*y+x)
                    pixels[i:i+4] = bytes([round(v*intensity) for v in rgb]+[255])
    png(TEXTURES / "patriot_0_glow.png", 2048, 2048, pixels)


if __name__ == "__main__":
    main()
