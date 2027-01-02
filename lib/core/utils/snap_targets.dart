import 'dart:ui' show Rect;
import '../models/editor_element_model.dart';
import '../models/project_model.dart';
import 'bg_photo_geometry.dart';
import 'element_bounds.dart';
import 'snap_guides.dart';

/// Bounds (canvas coordinates) of everything a moved picture can line up with:
/// every other visible picture layer and, when [includeBg] is set, the photo
/// background in Ambient Mode.
List<Rect> imageSnapTargets(Project p, {String? skipId, bool includeBg = true}) {
  final out = <Rect>[];
  for (final o in p.elements) {
    if (!o.visible || o.id == skipId || o.type != ElementType.image) continue;
    final b = elementCanvasExtent(o);
    out.add(Rect.fromLTRB(o.x + b.left, o.y + b.top, o.x + b.right, o.y + b.bottom));
  }
  if (includeBg) {
    final bb = bgPhotoBox(p);
    if (bb != null) {
      final e = bb.extent;
      out.add(Rect.fromLTRB(bb.cx + e.left, bb.cy + e.top, bb.cx + e.right, bb.cy + e.bottom));
    }
  }
  return out;
}

/// Guides that the picture [e] touches at its CURRENT position (nothing moves):
/// shown by the Position / Relative Position panels after a nudge or an align.
SnapGuides guidesFor(Project p, EditorElement e) {
  if (e.type != ElementType.image) return SnapGuides.none;
  final b = elementCanvasExtent(e);
  final box = Rect.fromLTRB(e.x + b.left, e.y + b.top, e.x + b.right, e.y + b.bottom);
  return snapBox(box, Rect.fromLTWH(0, 0, p.cw, p.ch), imageSnapTargets(p, skipId: e.id), 0.5).guides;
}
