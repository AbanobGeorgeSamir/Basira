# Recognition model assets

The checked-in model is shared by the web app and Android app:

```
web/models/egp_yolov8_int8.onnx
mobile/app/src/main/assets/models/egp_yolov8_int8.onnx
```

The weights are copied byte-for-byte from the MyEyes-native model used as the
reference for the Egyptian front/back reader.

The model covers 12 Egyptian-pound classes: both faces of 5, 10, 20, 50, 100
and 200 EGP.

## Model contract

- YOLOv8 detection export, INT8 quantised or float32.
- Input: `1 x 3 x 416 x 416`, RGB, values 0..1, letterbox with grey 114 padding.
- Output: `1 x 16 x N` or `1 x N x 16`, where the first 4 rows are `cx, cy, w, h`
  and the next 12 rows are class scores.
- Classes: `10, 5, 50, 10, 100, 20, 200, 200, 50, 20, 5, 100` EGP (front and back).

Basira accepts a standalone result only at 92% confidence or above and when its
detection box has banknote-like geometry. Lower-confidence readings can support
a matching currency-specific OCR result. The web app also loads ONNX Runtime Web
from its configured CDN; when the runtime cannot load, the OCR route remains
available when online.

## If the file is missing

The app stays usable. The YOLO model switches off, and the other six models in
the Basira Vision engine (ORB vault, layout embedding, metal coin, colour
signature, spatial texture, text OCR) still run.
