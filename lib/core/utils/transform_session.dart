import 'dart:math' as math;
import 'dart:ui' show Offset, Size;
import '../interfaces/element_renderer.dart';
import '../models/editor_element_model.dart';
import '../models/project_model.dart';
import 'bg_photo_geometry.dart';
import 'constants.dart';
import 'element_bounds.dart';
import 'transform_geometry.dart';

/// Smallest / largest uniform scale (layer zoom) a picture or layer may get:
/// up to 2048x = 204800%.
const double kMinObjectScale = 0.01;
const double kMaxObjectScale = kMaxLayerZoom;

/// The selection box of [e]: its visible box (text background padding
/// included) with position, scale and rotation applied, in canvas units.
TransformBox elementTransformBox(EditorElement e) {
  final lb = elementLocalBounds(e);
  final c = math.cos(e.rotation), s = math.sin(e.rotation);
  final ox = lb.center.dx * e.scale, oy = lb.center.dy * e.scale;
  return TransformBox(
    Offset(e.x + ox * c - oy * s, e.y + ox * s + oy * c),
    Size(lb.width * e.scale, lb.height * e.scale),
    e.rotation,
  );
}

/// The selection box of the photo background (Ambient Mode), or null.
TransformBox? bgPhotoTransformBox(Project p) {
  final b = bgPhotoBox(p);
  if (b == null) return null;
  return TransformBox(b.center, Size(b.w, b.h), b.rot);
}

String _sizeHint(Size s) => '${s.width.round()} × ${s.height.round()}';
String _angleHint(double r) {
  return '${(r * 180 / math.pi).round()}°';
}

/// One handle drag on ONE element (any type). Created when the finger touches
/// a handle; [update] is called for every finger move with the canvas point.
///
/// Handle rules (the same everywhere, no Maintain Ratio involved):
/// - middle (side) handles: Width OR Height only, never the overall size.
///   They exist only where the element type can change that axis alone.
/// - bottom-right corner handle: overall size only (proportional scale),
///   never Width / Height independently.
/// - rotate handle: rotates around the centre of the selection box.
/// The side / corner opposite to the dragged handle stays where it is.
class ElementTransformSession {
  ElementTransformSession(this.e, this.handle)
      : start = EditorElement.fromJson(e.toJson()),
        startBox = elementTransformBox(e);

  final EditorElement e;
  final TransformHandle handle;

  /// The element as it was when the drag began.
  final EditorElement start;
  final TransformBox startBox;

  /// Text shown next to the selection while dragging (size or angle).
  String hint = '';

  void update(
    Offset p, {
    double minSide = 6,
    double maxSide = double.infinity,
  }) {
    // Start from the original size values every time (no drift).
    e
      ..w = start.w
      ..h = start.h
      ..fontSize = start.fontSize
      ..scale = start.scale
      ..rotation = start.rotation;

    if (handle.isRotate) {
      e.rotation = rotationFor(startBox, p);
      _pin(startBox.center, 0, 0);
      hint = _angleHint(e.rotation);
      return;
    }

    final renderer = ElementRendererRegistry.of(e.type);
    // Middle handle = Width/Height only; bottom-right corner = size only.
    final free = handle.isSide && renderer.supportsFreeResize(e, handle.hx, handle.hy);
    if (handle.isSide && !free) {
      // No such handle is drawn for this type; never fall back to scaling.
      hint = _sizeHint(elementTransformBox(e).size);
      return;
    }
    final nb = resizeBox(startBox, handle, p, keepRatio: !free, minSide: minSide, maxSide: maxSide);
    final sx = nb.size.width / math.max(startBox.size.width, 1e-6);
    final sy = nb.size.height / math.max(startBox.size.height, 1e-6);

    if (free) {
      renderer.applyFreeResize(
        e,
        start,
        FreeResize(
          hx: handle.hx,
          hy: handle.hy,
          sx: sx,
          sy: sy,
          localW: nb.size.width / start.scale,
          localH: nb.size.height / start.scale,
        ),
      );
    } else {
      e.scale = (start.scale * sx).clamp(kMinObjectScale, kMaxObjectScale).toDouble();
    }

    final opp = handle.opposite;
    _pin(startBox.pointOf(opp), opp.hx.toDouble(), opp.hy.toDouble());
    hint = _sizeHint(elementTransformBox(e).size);
  }

  /// Moves the element so the point of its box at fractions ([fx], [fy]) sits
  /// at [world] again (sizes of some types, e.g. text height, are only known
  /// after the change).
  void _pin(Offset world, double fx, double fy) {
    final now = elementTransformBox(e).pointAt(fx, fy);
    e.x += world.dx - now.dx;
    e.y += world.dy - now.dy;
  }
}

/// Same as [ElementTransformSession] for the photo background (Ambient Mode).
/// Only the bottom-right handle is drawn: it scales uniformly (size only)
/// and the rotate handle rotates. No middle handles (no Width/Height drag).
class BgPhotoTransformSession {
  BgPhotoTransformSession(this.p, this.handle)
      : startBox = bgPhotoTransformBox(p)!,
        _s0 = p.bgPhotoScale;

  final Project p;
  final TransformHandle handle;
  final TransformBox startBox;
  final double _s0;

  String hint = '';

  void update(Offset pt, {double minSide = 6, double maxSide = double.infinity}) {
    if (handle.isRotate) {
      p.bgPhotoRot = rotationFor(startBox, pt);
      hint = _angleHint(p.bgPhotoRot);
      return;
    }
    final nb = resizeBox(startBox, handle, pt, keepRatio: true, minSide: minSide, maxSide: maxSide);
    final k = nb.size.width / math.max(startBox.size.width, 1e-6);
    p.bgPhotoScale = (_s0 * k).clamp(kMinObjectScale, kMaxObjectScale).toDouble();

    // keep the opposite side / corner fixed
    final opp = handle.opposite;
    final now = bgPhotoTransformBox(p)!.pointOf(opp);
    final want = startBox.pointOf(opp);
    p.bgPhotoDx += want.dx - now.dx;
    p.bgPhotoDy += want.dy - now.dy;
    hint = _sizeHint(bgPhotoTransformBox(p)!.size);
  }
}
