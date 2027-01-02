import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' show Rect;
import '../../core/interfaces/element_extension.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/element_bounds.dart';

/// Pure maths for layer thumbnails and Merge (no UI, unit-tested).

/// Box a layer covers on the canvas (position, scale and rotation applied),
/// in canvas coordinates, including what its outline / shadow / blur adds.
/// [extra] widens it further (anti-aliasing margin for Merge).
Rect layerPaintBounds(EditorElement e, {double extra = 0}) {
  final margin = e.strokeW + e.shadowBlur * 2 + e.blur * 3 + ElementExtensionRegistry.marginFor(e) + extra;
  final r = elementLocalBounds(e).inflate(margin);
  final c = math.cos(e.rotation), s = math.sin(e.rotation);
  var minX = double.infinity, minY = double.infinity;
  var maxX = -double.infinity, maxY = -double.infinity;
  for (final p in [r.topLeft, r.topRight, r.bottomLeft, r.bottomRight]) {
    final dx = p.dx * e.scale, dy = p.dy * e.scale;
    final x = dx * c - dy * s;
    final y = dx * s + dy * c;
    minX = math.min(minX, x);
    maxX = math.max(maxX, x);
    minY = math.min(minY, y);
    maxY = math.max(maxY, y);
  }
  return Rect.fromLTRB(minX + e.x, minY + e.y, maxX + e.x, maxY + e.y);
}

/// Smallest box holding every layer in [list], or null for an empty list.
Rect? unionPaintBounds(Iterable<EditorElement> list, {double extra = 0}) {
  Rect? out;
  for (final e in list) {
    final b = layerPaintBounds(e, extra: extra);
    out = out == null ? b : out.expandToInclude(b);
  }
  return out;
}

/// The part of [bounds] that lies inside the canvas (0,0 - [cw],[ch]), or null
/// when nothing of it does. Merge keeps ONLY this part: whatever sticks out
/// past the canvas edge is dropped.
Rect? clipToCanvas(Rect bounds, double cw, double ch) {
  final r = bounds.intersect(Rect.fromLTWH(0, 0, cw, ch));
  if (r.width <= 0 || r.height <= 0) return null;
  return r;
}

/// Pixel box (left, top, right, bottom - right / bottom exclusive) of everything
/// that is not fully transparent in a straight RGBA picture of [w] x [h]
/// pixels, or null when the picture is completely empty.
({int left, int top, int right, int bottom})? opaqueBounds(Uint8List rgba, int w, int h) {
  var minX = w, minY = h, maxX = -1, maxY = -1;
  for (var y = 0; y < h; y++) {
    final row = y * w * 4;
    for (var x = 0; x < w; x++) {
      if (rgba[row + x * 4 + 3] == 0) continue;
      if (x < minX) minX = x;
      if (x > maxX) maxX = x;
      if (y < minY) minY = y;
      maxY = y;
    }
  }
  if (maxX < 0) return null;
  return (left: minX, top: minY, right: maxX + 1, bottom: maxY + 1);
}

/// Pixels per canvas unit for the merged picture: sharper than the canvas
/// (up to [maxZoom]x) but never wider than [maxSide] pixels.
double mergePixelScale(Rect bounds, {double maxSide = 2560, double maxZoom = 3}) {
  final longest = math.max(bounds.width, bounds.height);
  if (longest <= 0) return 1;
  return math.min(maxZoom, maxSide / longest);
}

/// Scale that fits a [content] box inside a [box] of the given size
/// (aspect ratio kept).
double fitScale(double contentW, double contentH, double boxW, double boxH) {
  final w = math.max(contentW, 1e-6), h = math.max(contentH, 1e-6);
  return math.min(boxW / w, boxH / h);
}

/// Why the layers in [ids] cannot be merged, or null when they can.
///
/// Merge keeps the picture exactly as it is, so the selection must be visible,
/// unlocked, and sit next to each other in the stack (a layer left between them
/// would otherwise change which things are in front of which). Blend modes and
/// opacity do NOT block a merge.
String? mergeBlockReason(List<EditorElement> all, Set<String> ids) {
  final picked = <int>[];
  for (var i = 0; i < all.length; i++) {
    if (ids.contains(all[i].id)) picked.add(i);
  }
  if (picked.length < 2) return 'Select at least two layers to merge';
  for (final i in picked) {
    if (!all[i].visible) return 'Hidden layers cannot be merged — show them first';
    if (all[i].locked) return 'Locked layers cannot be merged — unlock them first';
  }
  for (var i = picked.first + 1; i < picked.last; i++) {
    if (!ids.contains(all[i].id) && all[i].visible) {
      return 'There are other layers between the selected layers — bring them next to each other first';
    }
  }
  return null;
}

/// A layer is "plain" when it is Normal blended at full opacity.
bool isPlainLayer(EditorElement e) => e.blend == 'Normal' && e.opacity >= 1;

/// The layers Merge bakes into ONE picture: every picked layer, bottom -> top,
/// Blend modes and opacity included (they are applied between the merged
/// layers exactly as on the canvas, then the result is a plain Normal picture).
/// Returns an empty list when fewer than two layers are picked.
List<List<EditorElement>> mergeRuns(List<EditorElement> all, Set<String> ids) {
  final run = [for (final e in all) if (ids.contains(e.id)) e];
  return run.length >= 2 ? [run] : <List<EditorElement>>[];
}
