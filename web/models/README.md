# Recognition model assets

The web app runs the same neural model as the Android app:

```
web/models/egp_yolov8_int8.onnx
```

The Android app expects the same file at `mobile/app/src/main/assets/models/egp_yolov8_int8.onnx`.

## What the model must be

- YOLOv8 detection export, INT8 quantised or float32.
- Input: `1 x 3 x 416 x 416`, RGB, values 0..1, letterbox with grey 114 padding.
- Output: `1 x 16 x N` or `1 x N x 16`, where the first 4 rows are `cx, cy, w, h`
  and the next 12 rows are class scores.
- Classes: `10, 5, 50, 10, 100, 20, 200, 200, 50, 20, 5, 100` EGP (front and back).

## If the file is missing

The app stays fully usable. The YOLO model switches off, and the other six models
in the Basira Vision engine (ORB vault, layout embedding, metal coin, colour
signature, spatial texture, text OCR) still run.
