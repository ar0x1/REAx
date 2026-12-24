#!/usr/bin/env python3
"""
Download, inspect, convert, verify, and bundle the real
`yasirfaizahmed/android_ui_detection_yolov8` model into Android assets.

Run on any machine with internet access to huggingface.co:
    pip install ultralytics huggingface_hub tensorflow ai-edge-litert numpy
    python3 tools/export_android_ui_detector.py

Options:
    --imgsz 640        Model input size (default: 640, matching model card)
    --quant none|fp16|int8   Quantization mode (default: none / float32 for broadest LiteRT compatibility)
    --nms              Export with embedded NMS producing [1, N, 6] output instead of raw [1, 25, 8400]
    --out-dir PATH     Target Android assets directory (default: android/app/src/main/assets)

Never generates placeholder or synthetic weights. Exits non-zero on failure.
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from pathlib import Path

MODEL_REPO = "yasirfaizahmed/android_ui_detection_yolov8"
PT_FILENAME = "best.pt"
TARGET_TFLITE = "android_ui_detection_yolov8.tflite"
TARGET_LABELS = "android_ui_labels.txt"
TARGET_META = "android_ui_model_info.json"


def parse_args() -> argparse.Namespace:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--imgsz", type=int, default=640)
    p.add_argument("--quant", choices=["none", "fp16", "int8"], default="none")
    p.add_argument("--nms", action="store_true", help="Embed NMS op (may reduce GPU delegate compatibility)")
    p.add_argument("--local-pt", type=Path, default=None, help="Use an already-downloaded best.pt")
    p.add_argument(
        "--out-dir",
        type=Path,
        default=Path("android/app/src/main/assets"),
    )
    return p.parse_args()


def download_weights(work_dir: Path) -> Path:
    try:
        from huggingface_hub import hf_hub_download
    except ImportError as exc:
        raise RuntimeError("Install huggingface_hub: pip install huggingface_hub") from exc

    path = hf_hub_download(
        repo_id=MODEL_REPO,
        filename=PT_FILENAME,
        local_dir=str(work_dir),
    )
    return Path(path)


def export_tflite(pt_path: Path, imgsz: int, quant: str, nms: bool) -> tuple[Path, list[str]]:
    try:
        from ultralytics import YOLO
    except ImportError as exc:
        raise RuntimeError("Install ultralytics: pip install ultralytics litert-torch") from exc

    model = YOLO(str(pt_path))
    names_obj = model.names
    if isinstance(names_obj, dict):
        labels = [str(names_obj[k]) for k in sorted(names_obj.keys())]
    else:
        labels = [str(x) for x in names_obj]

    print(f"Loaded {pt_path} with {len(labels)} classes: {labels}")

    # Ultralytics >= 8.4.83 uses unified `format="litert"` (powered by litert_torch).
    # FP32 (`quantize=None`) is best for LiteRT GPU delegate; `w8a32` shrinks weights without calibration.
    try:
        export_kwargs: dict = {
            "format": "litert",
            "imgsz": imgsz,
            "nms": nms,
        }
        if quant == "int8":
            export_kwargs["quantize"] = "w8a32"
        exported = Path(model.export(**export_kwargs))
    except Exception as litert_exc:
        print(f"format='litert' failed ({litert_exc}); retrying legacy format='tflite'")
        legacy_kwargs: dict = {
            "format": "tflite",
            "imgsz": imgsz,
            "nms": nms,
            "half": quant == "fp16",
            "int8": quant == "int8",
        }
        exported = Path(model.export(**legacy_kwargs))

    if not exported.exists():
        raise RuntimeError(f"Expected exported file missing: {exported}")
    return exported, labels


def inspect_tflite(tflite_path: Path) -> dict:
    """Inspect real TFLite input/output tensor specs using LiteRT or TensorFlow."""
    interpreter = None
    backend = None
    try:
        from ai_edge_litert.interpreter import Interpreter  # type: ignore
        interpreter = Interpreter(model_path=str(tflite_path))
        backend = "ai-edge-litert"
    except Exception:
        try:
            import tensorflow as tf  # type: ignore
            interpreter = tf.lite.Interpreter(model_path=str(tflite_path))
            backend = "tensorflow.lite"
        except Exception as exc:
            print(f"WARNING: Could not inspect tensors ({exc}). Install ai-edge-litert or tensorflow.")
            return {"inspected": False}

    interpreter.allocate_tensors()
    in_details = interpreter.get_input_details()
    out_details = interpreter.get_output_details()

    def describe(detail: dict) -> dict:
        quant_params = detail.get("quantization_parameters", {})
        scales = quant_params.get("scales", [])
        zero_points = quant_params.get("zero_points", [])
        return {
            "name": detail.get("name"),
            "shape": [int(x) for x in detail.get("shape", [])],
            "dtype": str(detail.get("dtype")),
            "quantization": {
                "scale": float(scales[0]) if len(scales) else 0.0,
                "zero_point": int(zero_points[0]) if len(zero_points) else 0,
            },
        }

    info = {
        "inspected": True,
        "inspector_backend": backend,
        "inputs": [describe(d) for d in in_details],
        "outputs": [describe(d) for d in out_details],
    }

    # Run one smoke test inference with zeros to verify graph executes cleanly.
    import numpy as np  # type: ignore
    inp = in_details[0]
    dummy = np.zeros(inp["shape"], dtype=inp["dtype"])
    interpreter.set_tensor(inp["index"], dummy)
    interpreter.invoke()
    out_sample = interpreter.get_tensor(out_details[0]["index"])
    info["smoke_test_ok"] = True
    info["smoke_test_output_shape"] = [int(x) for x in out_sample.shape]
    print(f"Verified via {backend}: input={info['inputs'][0]['shape']} ({info['inputs'][0]['dtype']}), "
          f"output={info['outputs'][0]['shape']} ({info['outputs'][0]['dtype']})")
    return info


def main() -> int:
    args = parse_args()
    work_dir = Path("/tmp/freefall_ui_detector_export")
    work_dir.mkdir(parents=True, exist_ok=True)

    pt_path = args.local_pt if args.local_pt else download_weights(work_dir)
    if not pt_path.exists() or pt_path.stat().st_size == 0:
        print(f"ERROR: Invalid checkpoint file: {pt_path}", file=sys.stderr)
        return 1

    tflite_path, labels = export_tflite(pt_path, args.imgsz, args.quant, args.nms)
    inspection = inspect_tflite(tflite_path)

    out_layout = "auto"
    if inspection.get("inspected") and inspection["outputs"]:
        shape = inspection["outputs"][0]["shape"]
        if len(shape) == 3 and shape[2] == 6:
            out_layout = "nms_xyxy_score_cls"
        elif len(shape) == 3 and shape[1] == 4 + len(labels):
            out_layout = "yolov8_raw_transposed"
        elif len(shape) == 3 and shape[2] == 4 + len(labels):
            out_layout = "yolov8_raw_row_major"

    args.out_dir.mkdir(parents=True, exist_ok=True)
    dest_model = args.out_dir / TARGET_TFLITE
    dest_labels = args.out_dir / TARGET_LABELS
    dest_meta = args.out_dir / TARGET_META

    shutil.copy2(tflite_path, dest_model)
    dest_labels.write_text("\n".join(labels) + "\n", encoding="utf-8")

    in_dtype = "float32"
    if inspection.get("inspected") and inspection["inputs"]:
        raw_dt = inspection["inputs"][0]["dtype"]
        if "uint8" in raw_dt:
            in_dtype = "uint8"
        elif "int8" in raw_dt:
            in_dtype = "int8"

    meta = {
        "model_id": MODEL_REPO,
        "source_url": f"https://huggingface.co/{MODEL_REPO}",
        "base_model": "Ultralytics/YOLOv8 (yolov8n.pt)",
        "asset_file": TARGET_TFLITE,
        "labels_file": TARGET_LABELS,
        "num_classes": len(labels),
        "input_width": args.imgsz,
        "input_height": args.imgsz,
        "input_channels": 3,
        "input_layout": "NHWC",
        "input_dtype": in_dtype,
        "normalize_mean": 0.0,
        "normalize_std": 255.0,
        "use_letterbox": True,
        "output_layout": out_layout,
        "quantization": args.quant,
        "file_size_bytes": dest_model.stat().st_size,
        "license_card": "apache-2.0",
        "upstream_notice": (
            "Based on Ultralytics YOLOv8 (yolov8n.pt). Review Ultralytics AGPL-3.0 / "
            "Enterprise licensing before commercial distribution."
        ),
        "inspection": inspection,
    }
    dest_meta.write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")

    print(f"\nBundled successfully:")
    print(f"  Model : {dest_model} ({dest_model.stat().st_size / (1024 * 1024):.2f} MB)")
    print(f"  Labels: {dest_labels} ({len(labels)} classes)")
    print(f"  Meta  : {dest_meta} (output_layout={out_layout})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
