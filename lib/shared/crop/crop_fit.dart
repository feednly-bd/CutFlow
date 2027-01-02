import '../../core/models/editor_element_model.dart';

/// Keeps the layer box matching the cropped image's aspect ratio.
/// Call after the global crop result was written to an image layer.
void fixAspect(EditorElement e) {
  final cw = e.imgW * (1 - e.cropL - e.cropR);
  final ch = e.imgH * (1 - e.cropT - e.cropB);
  if (cw > 0 && ch > 0) e.h = e.w * ch / cw;
}

/// Centre-crops the image to [ratio] (width / height). Not a crop UI: used
/// when a new picture has to fill an existing box (Replace).
void cropToRatio(EditorElement e, double ratio) {
  final ia = e.imgW / e.imgH;
  e.cropL = e.cropR = e.cropT = e.cropB = 0;
  if (ia > ratio) {
    final keep = ratio / ia;
    e.cropL = e.cropR = (1 - keep) / 2;
  } else {
    final keep = ia / ratio;
    e.cropT = e.cropB = (1 - keep) / 2;
  }
  fixAspect(e);
}
