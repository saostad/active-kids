"""Export Ultralytics YOLO26-Pose Nano to LiteRT (.tflite) with float32 I/O and verify tensor layout."""

from pathlib import Path
import shutil
import tempfile
import numpy as np


def main() -> None:
    from ultralytics import YOLO

    repo_root = Path(__file__).resolve().parent.parent
    dest_asset = repo_root / "app" / "src" / "main" / "assets" / "yolo26n_pose.tflite"
    dest_asset.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="yolo26_export_") as tmp:
        tmp_dir = Path(tmp)
        weights = tmp_dir / "yolo26n-pose.pt"
        model = YOLO(str(weights))
        exported_path = Path(model.export(format="tflite", imgsz=640, half=False))
        # Prefer float32/float16 tflite exported file
        if exported_path.is_dir():
            candidates = sorted(exported_path.glob("*float32.tflite")) or sorted(exported_path.glob("*.tflite"))
            if not candidates:
                raise FileNotFoundError(f"No .tflite found under {exported_path}")
            tflite_file = candidates[0]
        else:
            tflite_file = exported_path

        shutil.copy2(tflite_file, dest_asset)
        print(f"Copied {tflite_file} ({dest_asset.stat().st_size // 1024} KB) -> {dest_asset}")

        # Smoke-inspect exact input & output tensor shapes, dtypes, and coordinate ranges
        try:
            from ai_edge_litert.interpreter import Interpreter
        except ImportError:
            import tensorflow as tf
            Interpreter = tf.lite.Interpreter

        interp = Interpreter(model_path=str(dest_asset))
        interp.allocate_tensors()
        in_details = interp.get_input_details()
        out_details = interp.get_output_details()
        print("INPUT_DETAILS:", [(d["name"], d["shape"].tolist(), str(d["dtype"]), d.get("quantization")) for d in in_details])
        print("OUTPUT_DETAILS:", [(d["name"], d["shape"].tolist(), str(d["dtype"]), d.get("quantization")) for d in out_details])

        dummy = np.zeros(in_details[0]["shape"], dtype=in_details[0]["dtype"])
        interp.set_tensor(in_details[0]["index"], dummy)
        interp.invoke()
        out = interp.get_tensor(out_details[0]["index"])
        print("SMOKE_OUTPUT_SHAPE:", out.shape, "dtype:", out.dtype, "min/max:", float(out.min()), float(out.max()))


if __name__ == "__main__":
    main()
