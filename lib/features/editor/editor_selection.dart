import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../../core/utils/element_bounds.dart';
import '../../core/utils/transform_geometry.dart';
import '../../core/utils/transform_session.dart';
import '../../core/utils/snap_guides.dart';
import '../fx/fx_data.dart';
import '../../app/theme/colors.dart';

/// Handle sizes (radius, screen pixels). Visual only - touch areas are defined
/// in transform_geometry.dart and are unchanged.
const double kSideHandleRadius = 4;
const double kCornerHandleRadius = 5;
const double kRotateKnobRadius = 8.5;

/// Is the canvas point [p] on [e]? Uses the element's whole visible box (text
/// background included). [minSide] (canvas units) makes very small objects
/// easier to touch by growing the touch area to at least that size.
bool hitTest(EditorElement e, Offset p, {double minSide = 0}) {
  var r = elementLocalBounds(e);
  final d = p - Offset(e.x, e.y);
  final cr = math.cos(-e.rotation), sr = math.sin(-e.rotation);
  final lx = (d.dx * cr - d.dy * sr) / e.scale;
  final ly = (d.dx * sr + d.dy * cr) / e.scale;
  if (minSide > 0) {
    final k = minSide / e.scale;
    r = Rect.fromCenter(center: r.center, width: math.max(r.width, k), height: math.max(r.height, k));
  }
  return lx >= r.left && lx <= r.right && ly >= r.top && ly <= r.bottom;
}

/// Topmost visible element under [pt] (canvas coordinates), or null.
EditorElement? hitTopmost(Project p, Offset pt, {double minSide = 0}) {
  for (final e in p.elements.reversed) {
    // A drawing layer is hit only where its strokes are (its box is the area
    // the strokes cover), so it can be touched and dragged like any object.
    // A locked layer is completely non-interactive: touches pass through it.
    if (e.visible && !e.locked && hitTest(e, pt, minSide: minSide)) return e;
  }
  return null;
}

/// Draws the selection outline and the transform handles of [e] - the same for
/// EVERY element type (image, text, shape, icon, sticker ...).
///
/// [handles] false = outline only (locked layer, or a touch tool is open).
/// [hint] = size / angle label shown while a handle is dragged.
void paintSelection(Canvas c, EditorElement e, double scale,
    {bool handles = true, String? hint}) {
  paintTransformBox(
    c,
    elementTransformBox(e),
    scale,
    handles: handles,
    // Locked and unlocked layers look exactly the same; a locked layer's
    // handles are only inert (see EditorGestures).
    hint: hint,
    // Middle handles change Width/Height only, so they are drawn only where
    // that axis can change alone (image/shape: all four; text: Right Middle
    // for the wrap width; other types: none, only the size corner).
    sideHandles: sideHandlesForElement(e),
  );
}

/// The middle handles drawn (and touchable) for [e]: exactly those that can
/// change Width or Height alone for this element type.
List<TransformHandle> sideHandlesForElement(EditorElement e) {
  final r = ElementRendererRegistry.maybeOf(e.type);
  if (r == null) return const [];
  return [
    for (final h in TransformHandle.sides)
      if (r.supportsFreeResize(e, h.hx, h.hy)) h,
  ];
}

/// Draws the selection outline and handles of the photo background
/// (Ambient Mode): same look as for any other object.
void paintBgPhotoSelection(Canvas c, BgPhotoBox box, double scale,
    {bool handles = true, String? hint}) {
  paintTransformBox(
    c,
    TransformBox(box.center, Size(box.w, box.h), box.rot),
    scale,
    handles: handles,
    hint: hint,
    // Size-only corner + rotate; no middle (Width/Height) handles.
    sideHandles: const [],
  );
}

/// Selection Outline + ONE resize handle (bottom-right corner) + 4 side handles
/// + rotation handle below the box. The outline sits exactly on the object's
/// edge (no gap).
/// Handles are drawn in screen pixels so they keep the same size at any zoom.
void paintTransformBox(
  Canvas c,
  TransformBox box,
  double scale, {
  bool handles = true,
  bool locked = false,
  String? hint,
  bool sides = true,
  List<TransformHandle>? sideHandles,
}) {
  final color = locked ? AppColors.selectionLocked : AppColors.selectionBlue;
  final px = 1 / scale; // one screen pixel in canvas units
  final line = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 1.6 * px
    ..color = color;
  final halo = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 3.6 * px
    ..color = AppColors.white80;
  final fill = Paint()..color = Colors.white;
  final shadow = Paint()..color = AppColors.black20;

  c.save();
  c.scale(scale);
  c.translate(box.center.dx, box.center.dy);
  c.rotate(box.rotation);
  final r = Rect.fromCenter(center: Offset.zero, width: box.size.width, height: box.size.height);
  c.drawRect(r, halo);
  c.drawRect(r, line);

  if (handles) {
    // Compact, minimal handles (all sizes in screen pixels).
    final hLine = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.4 * px
      ..color = color;

    // rotation handle: thin stem + small round knob with a tiny circular arrow
    final rc = Offset(0, r.bottom + kRotateOffsetPx * px);
    final stemEnd = Offset(0, rc.dy - kRotateKnobRadius * px);
    c.drawLine(Offset(0, r.bottom), stemEnd, halo);
    c.drawLine(Offset(0, r.bottom), stemEnd, hLine);
    c.drawCircle(rc, (kRotateKnobRadius + 1) * px, shadow);
    c.drawCircle(rc, kRotateKnobRadius * px, fill);
    c.drawCircle(rc, kRotateKnobRadius * px, hLine);
    _paintRotateIcon(c, rc, px, color);

    // side handles: small circles (only when the side is long enough)
    for (final h in sideHandles ?? (sides ? TransformHandle.sides : const <TransformHandle>[])) {
      if (!handleVisible(box, h, scale)) continue;
      final pt = Offset(h.hx * r.width / 2, h.hy * r.height / 2);
      c.drawCircle(pt, (kSideHandleRadius + 1) * px, shadow);
      c.drawCircle(pt, kSideHandleRadius * px, fill);
      c.drawCircle(pt, kSideHandleRadius * px, hLine);
    }

    // the single corner resize handle (bottom-right): a slightly larger circle
    for (final h in TransformHandle.resizeCorners) {
      final pt = Offset(h.hx * r.width / 2, h.hy * r.height / 2);
      c.drawCircle(pt, (kCornerHandleRadius + 1) * px, shadow);
      c.drawCircle(pt, kCornerHandleRadius * px, fill);
      c.drawCircle(pt, kCornerHandleRadius * px, hLine);
    }
  }
  c.restore();

  if (hint != null && hint.isNotEmpty) _paintHint(c, box, scale, hint);
}

void _paintRotateIcon(Canvas c, Offset center, double px, Color color) {
  final rad = 3.6 * px;
  const a0 = -math.pi * 0.15, sweep = math.pi * 1.5;
  final stroke = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 1.3 * px
    ..strokeCap = StrokeCap.round
    ..color = color;
  c.drawArc(Rect.fromCircle(center: center, radius: rad), a0, sweep, false, stroke);
  // arrow head at the end of the arc (clockwise direction)
  final a1 = a0 + sweep;
  final end = center + Offset(math.cos(a1), math.sin(a1)) * rad;
  final tan = Offset(-math.sin(a1), math.cos(a1));
  final nor = Offset(math.cos(a1), math.sin(a1));
  final head = Path()
    ..moveTo(end.dx + tan.dx * 2.8 * px, end.dy + tan.dy * 2.8 * px)
    ..lineTo(end.dx + nor.dx * 2.4 * px, end.dy + nor.dy * 2.4 * px)
    ..lineTo(end.dx - nor.dx * 2.4 * px, end.dy - nor.dy * 2.4 * px)
    ..close();
  c.drawPath(head, Paint()..color = color);
}

/// Small black label ("320 × 180" or "45°") above the selection (the rotation
/// handle is below it), in screen pixels (not rotated with the object).
void _paintHint(Canvas c, TransformBox box, double scale, String text) {
  var top = double.infinity, cx = 0.0;
  for (final h in TransformHandle.corners) {
    final p = box.pointOf(h);
    cx += p.dx / 4;
    if (p.dy < top) top = p.dy;
  }
  final tp = TextPainter(
    text: TextSpan(
      text: text,
      style: const TextStyle(color: Colors.white, fontSize: 12, fontWeight: FontWeight.w600),
    ),
    textDirection: TextDirection.ltr,
  )..layout();
  final pos = Offset(cx * scale, top * scale - 30);
  final rect = Rect.fromCenter(center: pos, width: tp.width + 18, height: tp.height + 8);
  c.drawRRect(RRect.fromRectAndRadius(rect, const Radius.circular(12)), Paint()..color = Colors.black87);
  tp.paint(c, Offset(rect.left + 9, rect.top + 4));
}

/// Alignment & positioning guides: thin lines across the whole canvas, shown
/// while a picture is being moved and lines up with the canvas edges / centre
/// or with another picture.
void paintGuides(Canvas c, SnapGuides g, double cw, double ch, double scale) {
  if (g.isEmpty) return;
  final line = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 1.5 / scale
    ..color = AppColors.snapGuide;
  c.save();
  c.scale(scale);
  for (final x in g.vertical) {
    c.drawLine(Offset(x, 0), Offset(x, ch), line);
  }
  for (final y in g.horizontal) {
    c.drawLine(Offset(0, y), Offset(cw, y), line);
  }
  c.restore();
}

/// The four Perspective corners of [e] in canvas coordinates (TL, TR, BR, BL),
/// wherever the free corner pin / sliders have put them.
List<Offset> perspectiveCornerPoints(EditorElement e) {
  final box = elementLocalBounds(e);
  final c = math.cos(e.rotation), sn = math.sin(e.rotation);
  return [
    for (final local in PerspectiveFx.of(e).cornersFor(box))
      Offset(
        e.x + (local.dx * c - local.dy * sn) * e.scale,
        e.y + (local.dx * sn + local.dy * c) * e.scale,
      ),
  ];
}

/// Perspective corner handles on the canvas: quad outline + four white
/// circles (reference design), constant size on screen at any zoom.
void paintPerspectiveHandles(Canvas c, EditorElement e, double scale) {
  final pts = perspectiveCornerPoints(e);
  final px = 1 / scale;
  c.save();
  c.scale(scale);
  final path = Path()..moveTo(pts[0].dx, pts[0].dy);
  for (final p in pts.skip(1)) {
    path.lineTo(p.dx, p.dy);
  }
  path.close();
  c.drawPath(
    path,
    Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.4 * px
      ..color = AppColors.selectionBlue,
  );
  for (final p in pts) {
    c.drawCircle(p, 11 * px, Paint()..color = Colors.white);
    c.drawCircle(
      p,
      11 * px,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.4 * px
        ..color = AppColors.selectionBlue,
    );
  }
  c.restore();
}
