import 'dart:math' as math;
import 'dart:ui' show Size;
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/services/render_service.dart' show elementSize;
import '../../core/utils/constants.dart';

/// Something the Resize panel can size. The panel and its maths are the same
/// for every target; only "what is the size now" and "how is a size stored"
/// differ. Sizes are DISPLAYED canvas pixels (what the user sees).
abstract class ResizeTarget {
  const ResizeTarget();

  Size get size;

  /// true  = width and height can differ (Maintain Ratio may be turned off).
  /// false = the object only has one scale factor, so its ratio is always kept.
  bool get independentAxes;

  void apply(Size displayed);
}

/// Image and shape layers: `w` / `h` are stored separately, `scale` is a factor
/// on top. A cropped shape is measured by the part that stays visible.
class ElementResizeTarget extends ResizeTarget {
  const ElementResizeTarget(this.e);
  final EditorElement e;

  double get _fx => e.type == ElementType.shape ? math.max(0.01, 1 - e.scL - e.scR) : 1.0;
  double get _fy => e.type == ElementType.shape ? math.max(0.01, 1 - e.scT - e.scB) : 1.0;
  double get _k => e.scale > 0 ? e.scale : 1.0;

  @override
  Size get size => Size(e.w * _k * _fx, e.h * _k * _fy);

  @override
  bool get independentAxes => true;

  @override
  void apply(Size s) {
    e.w = math.max(0.01, s.width / (_k * _fx));
    e.h = math.max(0.01, s.height / (_k * _fy));
  }
}

/// Text layers: the box comes from the text layout, so only the layer scale
/// can change (ratio always kept).
class TextResizeTarget extends ResizeTarget {
  const TextResizeTarget(this.e);
  final EditorElement e;

  @override
  Size get size {
    final s = elementSize(e);
    return Size(s.width * e.scale, s.height * e.scale);
  }

  @override
  bool get independentAxes => false;

  @override
  void apply(Size s) {
    final base = elementSize(e).width;
    if (base <= 0) return;
    e.scale = (s.width / base).clamp(0.001, kMaxLayerZoom).toDouble();
  }
}

/// The photo background in Ambient Mode (one scale factor, ratio always kept).
class BgPhotoResizeTarget extends ResizeTarget {
  const BgPhotoResizeTarget(this.p);
  final Project p;

  @override
  Size get size => Size(p.bgPhotoW * p.bgPhotoScale, p.bgPhotoH * p.bgPhotoScale);

  @override
  bool get independentAxes => false;

  @override
  void apply(Size s) {
    if (p.bgPhotoW <= 0) return;
    p.bgPhotoScale = (s.width / p.bgPhotoW).clamp(0.01, kMaxLayerZoom).toDouble();
  }
}
