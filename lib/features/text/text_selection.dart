import 'dart:math' as math;
import 'package:characters/characters.dart';
import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart';
import 'text_renderer.dart';
import '../../app/theme/colors.dart';

/// Letters that glue the NEXT letter onto themselves (virama / hasanta of the
/// Indic scripts, zero-width joiner): a conjunct such as Bengali "ksha" must never be cut in the middle.
bool _isJoiner(int unit) =>
    unit == 0x09CD || // Bengali virama
    unit == 0x094D || // Devanagari virama
    unit == 0x0A4D ||
    unit == 0x0ACD ||
    unit == 0x0B4D ||
    unit == 0x0BCD ||
    unit == 0x0C4D ||
    unit == 0x0CCD ||
    unit == 0x0D4D ||
    unit == 0x200D; // ZWJ

/// Indexes (UTF-16) where a selection may start / end: the borders between
/// "letters" as the user sees them (Bengali vowel signs and conjuncts stay
/// with their letter). Always starts with 0 and ends with `text.length`.
List<int> textClusterBounds(String text) {
  final b = <int>[0];
  var pos = 0;
  var joinNext = false;
  for (final ch in text.characters) {
    pos += ch.length;
    if (joinNext && b.length > 1) b.removeLast();
    b.add(pos);
    joinNext = _isJoiner(ch.codeUnitAt(ch.length - 1));
  }
  if (b.last != text.length) b.add(text.length);
  return b;
}

int _snapDown(List<int> b, int i) {
  var r = 0;
  for (final x in b) {
    if (x <= i) {
      r = x;
    } else {
      break;
    }
  }
  return r;
}

int _snapUp(List<int> b, int i) {
  for (final x in b) {
    if (x >= i) return x;
  }
  return b.last;
}

int _snapNearest(List<int> b, int i) {
  final d = _snapDown(b, i), u = _snapUp(b, i);
  return (i - d) <= (u - i) ? d : u;
}

/// The options that work on the SELECTED LETTERS of a text layer (a word picked
/// with a long press on the canvas). Open any of them, then long-press a word
/// of ANY text on the canvas and the option changes only those letters; tap a
/// text (no selection) and it changes the whole layer.
///
/// Background works the same way: with letters picked, the background (colour
/// + style) is added behind ONLY those letters; with no letters picked it is
/// the box of the whole text, as before.
///
/// Options not listed here (Align, Line Spacing, Stroke, Padding, Curve,
/// Position, Rotate, Blend, effects ...) always belong to the whole layer.
const Set<String> kTextLetterToolIds = {
  'color',
  'background',
  'texture',
  'opacity',
  'font',
  'style',
  'size',
  'spacing',
};

/// Which letters of which text layer are selected right now (after a long
/// press on the canvas). UI-only state: never saved, never exported.
///
/// Every option of [kTextLetterToolIds] reads it: with a selection it changes
/// only those letters, without one it changes the whole text as before.
class TextLetterSelection {
  TextLetterSelection._();
  static final TextLetterSelection instance = TextLetterSelection._();

  String? elementId;
  int start = 0;
  int end = 0;

  void clear() {
    elementId = null;
    start = 0;
    end = 0;
  }

  /// The selected stretch of [e], or null when [e] has no selection.
  TextRange? rangeFor(EditorElement e) {
    if (elementId != e.id || e.type != ElementType.text) return null;
    final len = e.text.length;
    final s = math.min(math.max(start, 0), len);
    final en = math.min(math.max(end, 0), len);
    if (en <= s) return null;
    return TextRange(start: s, end: en);
  }

  void _set(EditorElement e, int s, int en) {
    final b = textClusterBounds(e.text);
    final a = _snapDown(b, math.min(s, en));
    final z = _snapUp(b, math.max(s, en));
    if (z <= a) return;
    elementId = e.id;
    start = a;
    end = z;
  }

  // ---------------- geometry (canvas <-> text layer) ----------------

  static Offset canvasToLocal(EditorElement e, Offset p) {
    final dx = p.dx - e.x, dy = p.dy - e.y;
    final c = math.cos(-e.rotation), s = math.sin(-e.rotation);
    return Offset((dx * c - dy * s) / e.scale, (dx * s + dy * c) / e.scale);
  }

  static Offset localToCanvas(EditorElement e, Offset l) {
    final c = math.cos(e.rotation), s = math.sin(e.rotation);
    final x = l.dx * e.scale, y = l.dy * e.scale;
    return Offset(e.x + x * c - y * s, e.y + x * s + y * c);
  }

  /// Top-left of the laid-out text in the layer's local coordinates.
  static Offset textOrigin(EditorElement e, TextPainter tp) => Offset(-e.w / 2, -tp.height / 2);

  /// Caret index nearest to the canvas point [pt] ([lift] = extra local units
  /// the point is moved UP, so a finger below a handle points at its line).
  int _caretAt(EditorElement e, TextPainter tp, Offset pt, {double lift = 0}) {
    final local = canvasToLocal(e, pt) - textOrigin(e, tp) - Offset(0, lift);
    return tp.getPositionForOffset(local).offset;
  }

  /// The letter under the canvas point [pt] (its index), or null for no text.
  int? _letterAt(EditorElement e, TextPainter tp, Offset pt) {
    final len = e.text.length;
    if (len == 0) return null;
    final textPt = canvasToLocal(e, pt) - textOrigin(e, tp);
    final pos = tp.getPositionForOffset(textPt).offset;
    for (final cand in [pos, pos - 1]) {
      if (cand < 0 || cand >= len) continue;
      final boxes = tp.getBoxesForSelection(TextSelection(baseOffset: cand, extentOffset: cand + 1));
      for (final b in boxes) {
        if (b.toRect().inflate(2).contains(textPt)) return cand;
      }
    }
    return math.min(math.max(pos, 0), len - 1);
  }

  // ---------------- selecting ----------------

  /// Long press: selects the word under [pt]. false = nothing to select.
  bool selectWordAt(EditorElement e, Offset pt) {
    if (e.text.isEmpty) return false;
    final tp = buildText(e);
    final i = _letterAt(e, tp, pt);
    if (i == null) return false;
    var s = i, en = i + 1;
    final w = tp.getWordBoundary(TextPosition(offset: i));
    if (w.isValid && w.end > w.start) {
      final word = e.text.substring(w.start, w.end);
      if (word.trim().isNotEmpty) {
        s = w.start;
        en = w.end;
      }
    }
    _set(e, s, en);
    return rangeFor(e) != null;
  }

  /// After a long press the finger may keep moving: the selection grows from
  /// the first word ([anchorStart, anchorEnd)) to the letter under [pt].
  void extendFromAnchor(EditorElement e, int anchorStart, int anchorEnd, Offset pt) {
    final tp = buildText(e);
    final b = textClusterBounds(e.text);
    final pos = _snapNearest(b, _caretAt(e, tp, pt));
    _set(e, math.min(anchorStart, pos), math.max(anchorEnd, pos));
  }

  // ---------------- handles ----------------

  static const double _handleDropPx = 13; // knob centre below the text line
  static const double _handleTouchPx = 26;

  /// Canvas position of the knob of handle [which] (0 = start, 1 = end).
  Offset? _knob(EditorElement e, TextPainter tp, TextRange r, int which, double vs) {
    final boxes = tp.getBoxesForSelection(TextSelection(baseOffset: r.start, extentOffset: r.end));
    if (boxes.isEmpty) return null;
    final o = textOrigin(e, tp);
    final local = which == 0
        ? Offset(boxes.first.left, boxes.first.bottom) + o
        : Offset(boxes.last.right, boxes.last.bottom) + o;
    final drop = _handleDropPx / (vs * e.scale);
    return localToCanvas(e, local + Offset(0, drop));
  }

  /// 0 / 1 when the canvas point [pt] touches the start / end handle of the
  /// selection of [e], else -1.
  int hitHandle(EditorElement e, Offset pt, double vs) {
    final r = rangeFor(e);
    if (r == null) return -1;
    final tp = buildText(e);
    final reach = _handleTouchPx / vs;
    var best = -1;
    var bestD = double.infinity;
    for (var w = 0; w < 2; w++) {
      final k = _knob(e, tp, r, w, vs);
      if (k == null) continue;
      final d = (k - pt).distance;
      if (d <= reach && d < bestD) {
        best = w;
        bestD = d;
      }
    }
    return best;
  }

  /// Drags handle [which] to the canvas point [pt]. true = the selection changed.
  bool dragHandle(EditorElement e, int which, Offset pt, double vs) {
    final r = rangeFor(e);
    if (r == null) return false;
    final tp = buildText(e);
    final b = textClusterBounds(e.text);
    final lift = _handleDropPx / (vs * e.scale);
    final pos = _snapNearest(b, _caretAt(e, tp, pt, lift: lift));
    if (which == 0 && pos < r.end && pos != r.start) {
      start = pos;
      return true;
    }
    if (which == 1 && pos > r.start && pos != r.end) {
      end = pos;
      return true;
    }
    return false;
  }
}

/// Draws the highlight and the two drag handles of the selected letters on the
/// editor canvas ([vs] = screen pixels per canvas unit). Never part of Export.
void paintTextSelection(Canvas c, EditorElement e, double vs) {
  final r = TextLetterSelection.instance.rangeFor(e);
  if (r == null) return;
  final tp = buildText(e);
  final boxes = tp.getBoxesForSelection(TextSelection(baseOffset: r.start, extentOffset: r.end));
  if (boxes.isEmpty) return;
  final o = TextLetterSelection.textOrigin(e, tp);
  final px = 1 / (vs * e.scale); // one screen pixel in the layer's units

  c.save();
  c.scale(vs);
  c.translate(e.x, e.y);
  c.rotate(e.rotation);
  c.scale(e.scale);

  final fill = Paint()..color = AppColors.selectionFill;
  for (final b in boxes) {
    c.drawRect(b.toRect().shift(o), fill);
  }

  final line = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 2 * px
    ..color = AppColors.selectionBlue;
  final knob = Paint()..color = AppColors.selectionBlue;
  final ring = Paint()..color = AppColors.white;
  void handle(Offset base) {
    final centre = base + Offset(0, 13 * px);
    c.drawLine(base, centre, line);
    c.drawCircle(centre, 9 * px, ring);
    c.drawCircle(centre, 7 * px, knob);
  }

  handle(Offset(boxes.first.left, boxes.first.bottom) + o);
  handle(Offset(boxes.last.right, boxes.last.bottom) + o);
  c.restore();
}
