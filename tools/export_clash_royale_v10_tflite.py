#!/usr/bin/env python3
"""Export the published Clash Royale v10 detector and emit its exact LiteRT contract.

The upstream checkpoint is YOLOv8s trained on the 568x896 arena crop with
imgsz=800. This script deliberately inspects the exported TFLite tensors and
writes a manifest; Android must consume that manifest rather than guessing
class count, tensor layout, or input dimensions.
"""
from __future__ import annotations

import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path

from huggingface_hub import hf_hub_download
from ultralytics import YOLO

MODEL_REPO = "SudhishNeel/clash-royale-detector"
DATASET_REPO = "SudhishNeel/clash-royale-detection"
MODEL_FILE = "v10/best.pt"
EXPECTED_CLASSES = 187
ARENA_WIDTH = 568
ARENA_HEIGHT = 896
IMAGE_SIZE = 800


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output-dir", type=Path, default=Path("build/clash-royale-v10"))
    parser.add_argument("--device", default="cpu")
    args = parser.parse_args()
    out = args.output_dir.resolve()
    out.mkdir(parents=True, exist_ok=True)

    checkpoint = Path(hf_hub_download(repo_id=MODEL_REPO, filename=MODEL_FILE))
    classes_file = Path(hf_hub_download(repo_id=DATASET_REPO, repo_type="dataset", filename="classes.txt"))
    classes = [line.strip() for line in classes_file.read_text(encoding="utf-8").splitlines() if line.strip()]
    if len(classes) < EXPECTED_CLASSES:
        raise SystemExit(f"Expected at least {EXPECTED_CLASSES} dataset classes, found {len(classes)}")
    if len(set(classes)) != len(classes):
        raise SystemExit("Upstream classes.txt contains duplicate class names")

    model = YOLO(str(checkpoint))
    names = model.names
    ordered_names = [names[i] for i in range(len(names))] if isinstance(names, dict) else list(names)
    if len(ordered_names) != EXPECTED_CLASSES:
        raise SystemExit(f"Expected {EXPECTED_CLASSES} checkpoint classes, found {len(ordered_names)}")
    # Dataset class ids are append-only. The v10 checkpoint predates the later
    # 208-class additions, so its 187 names must match the prefix of classes.txt.
    if ordered_names != classes[:EXPECTED_CLASSES]:
        raise SystemExit("Checkpoint class order does not match the first 187 dataset classes; refusing export")
    classes = ordered_names

    # Publish exact IDs for the user's starter deck; Android must not rely on
    # hand-maintained numeric IDs when the upstream class manifest changes.
    starter_deck = ["Giant", "Prince", "Bomber", "Mega Minion", "Lumberjack", "Zap", "Fireball", "Rage"]
    def normalize_class_name(value: str) -> str:
        # Upstream datasets are not fully consistent about spaces and separators.
        return "".join(character for character in value.casefold() if character.isalnum())

    normalized_ids = {normalize_class_name(name): index for index, name in enumerate(classes)}
    starter_deck_class_ids = {}
    for card_name in starter_deck:
        class_id = normalized_ids.get(normalize_class_name(card_name))
        if class_id is None:
            raise SystemExit(f"Starter deck card {card_name!r} is missing from the checkpoint class manifest")
        starter_deck_class_ids[card_name] = class_id

    exported = Path(model.export(format="tflite", imgsz=IMAGE_SIZE, batch=1, device=args.device, nms=False))
    if not exported.is_file():
        raise SystemExit(f"Ultralytics did not produce a TFLite file at {exported}")
    destination = out / "clash-royale-v10-fp32.tflite"
    shutil.copy2(exported, destination)

    # Ultralytics' export helper may auto-install optional converter packages,
    # including tflite-support, which downgrades protobuf below TensorFlow 2.19's
    # generated-code runtime requirement. Restore compatible pins after export.
    subprocess.run(
        [sys.executable, "-m", "pip", "install", "--quiet", "protobuf==5.29.5", "sympy==1.13.1"],
        check=True,
    )
    try:
        try:
            from tensorflow.lite import Interpreter
        except ImportError:
            # TensorFlow 2.19 no longer re-exports Interpreter from tensorflow.lite.
            from tensorflow.lite.python.interpreter import Interpreter
    except Exception as exc:
        raise SystemExit(f"TensorFlow could not load for TFLite inspection: {type(exc).__name__}: {exc}") from exc

    interpreter = Interpreter(model_path=str(destination))
    interpreter.allocate_tensors()
    inputs = interpreter.get_input_details()
    outputs = interpreter.get_output_details()
    if len(inputs) != 1 or len(outputs) != 1:
        raise SystemExit(f"Expected one input and one output; got {len(inputs)} inputs, {len(outputs)} outputs")
    inp, output = inputs[0], outputs[0]
    input_shape = [int(x) for x in inp["shape"]]
    output_shape = [int(x) for x in output["shape"]]
    if inp["dtype"].__name__ != "float32" or output["dtype"].__name__ != "float32":
        raise SystemExit(f"Expected float32 tensors; got {inp['dtype']} -> {output['dtype']}")
    if input_shape not in ([1, IMAGE_SIZE, IMAGE_SIZE, 3], [1, 3, IMAGE_SIZE, IMAGE_SIZE]):
        raise SystemExit(f"Unexpected model input shape: {input_shape}")
    if len(output_shape) != 3 or output_shape[0] != 1:
        raise SystemExit(f"Unexpected YOLO output shape: {output_shape}")

    # YOLOv8 without embedded NMS has 4 box values followed by one score per class.
    channel_axis = 1 if output_shape[1] == 4 + EXPECTED_CLASSES else 2
    feature_count = output_shape[channel_axis]
    if feature_count != 4 + EXPECTED_CLASSES:
        raise SystemExit(
            f"Output feature axis is {feature_count}; expected {4 + EXPECTED_CLASSES}. "
            "Do not connect this export to the Android decoder."
        )

    manifest = {
        "source_model": f"{MODEL_REPO}/{MODEL_FILE}",
        "dataset_classes": f"{DATASET_REPO}/classes.txt",
        "class_count": len(classes),
        "class_names": classes,
        "starter_deck_class_ids": starter_deck_class_ids,
        "arena_crop": {"width": ARENA_WIDTH, "height": ARENA_HEIGHT, "color": "RGB"},
        "export": {"format": "tflite", "imgsz": IMAGE_SIZE, "batch": 1, "nms": False},
        "input": {
            "shape": input_shape,
            "layout": "NCHW" if input_shape[1] == 3 else "NHWC",
            "dtype": "FLOAT32",
            "color": "RGB",
            "normalization": "0..1",
        },
        "output": {
            "shape": output_shape,
            "layout": "CHANNELS_FIRST" if channel_axis == 1 else "FEATURES_LAST",
            "dtype": "FLOAT32",
            "features_per_prediction": feature_count,
            "box_format": "xywh",
            "has_objectness": False,
        },
        "model_file": destination.name,
        "model_sha256": __import__("hashlib").sha256(destination.read_bytes()).hexdigest(),
    }
    (out / "model-contract.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (out / "classes.txt").write_text("\n".join(classes) + "\n", encoding="utf-8")
    print(json.dumps({k: manifest[k] for k in ("class_count", "input", "output", "model_file", "model_sha256")}, indent=2))


if __name__ == "__main__":
    main()
