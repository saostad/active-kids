"""Pack each costume separately so a chapter only decodes the crew that can appear there."""
from pathlib import Path
import sys
from PIL import Image

NAMES = (
    "spikes bandage messy bun bowl bow bellhop chef "
    "power courier radio lamp climber guard weld pilot "
    "checkout produce bread ice pizza flowers fish freight"
).split()


def pack(directory, out):
    # Four rows of nine approach/reaction cells and two rows of six square falls.
    for costume, name in enumerate(NAMES):
        sheet = Image.new("RGBA", (1620, 1620))
        for frame in range(48):
            path = directory / f"c{costume}_{frame:02d}.png"
            width = 180 if frame < 36 else 270
            with Image.open(path) as image:
                if image.size != (width * 2, 540) or image.mode != "RGBA":
                    raise ValueError(f"{path}: expected a 2x RGBA frame")
                left, top, right, bottom = image.getbbox()
                if min(left, top, image.width - right, image.height - bottom) < 2:
                    raise ValueError(f"{path}: clipped silhouette")
                tile = image.resize((width, 270), Image.Resampling.LANCZOS)
            index = frame if frame < 36 else frame - 36
            row, col = divmod(index, sheet.width // width)
            sheet.paste(tile, (col * width, (row + (0 if frame < 36 else 4)) * 270))
        dest = out / f"zombie_{name}.webp"
        sheet.save(dest, quality=92, method=5)
        print(f"Wrote {dest}", flush=True)


if __name__ == "__main__":
    pack(Path(sys.argv[1]), Path(sys.argv[2]))
