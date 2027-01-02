import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/property_slider.dart';

/// Padding of a text layer: where the text sits inside its box and how its
/// lines break.
///
/// * Left / Right padding change the LINE LENGTH. The outer width of the layer
///   stays fixed, so more padding = shorter lines = the text breaks onto more
///   lines (it moves down); less padding = longer lines again.
/// * Top / Bottom padding move the text down / up inside the box.
///
/// The same four values are the padding of the background box (Background
/// option); here they work with or without a background and are part of the
/// layer's box (selection frame, Position, alignment, Mask, effects).
class TextPadding extends PropertyDefinition {
  const TextPadding();

  @override
  String get toolId => 'padding';

  static const double max = kMaxTextPad;

  /// Narrowest line (text width) a padding change may leave. Same minimum as
  /// the resize handles use.
  static const double minInner = 20;
  static const String _linkKey = 'textPadLink'; // (old projects only)

  /// Outer width of the layer: text width plus the padding that counts.
  static double outerWidth(EditorElement e) => e.w + (textPadActive(e) ? e.padL + e.padR : 0.0);

  /// Sets any of the four paddings (null = leave that side alone).
  ///
  /// Left / Right keep the OUTER width of the layer fixed: the width the text
  /// is laid out in shrinks or grows by the same amount, so the lines re-wrap.
  /// A hugging (auto-fit) layer becomes a fixed-width one the first time its
  /// horizontal padding changes, otherwise it would just grow instead of wrap.
  static void apply(EditorElement e, {double? l, double? r, double? t, double? b}) {
    final wasActive = textPadActive(e);
    final oldH = wasActive ? e.padL + e.padR : 0.0;
    final total = e.w + oldH; // outer width, kept while padding changes
    if (!wasActive) {
      e.padL = e.padR = e.padT = e.padB = 0;
      e.ext['textPad'] = true;
    }

    final room = math.max(0.0, total - minInner); // most Left + Right may take
    double side(double? v, double current) => (v ?? current).clamp(0.0, max).toDouble();
    var nl = side(l, e.padL), nr = side(r, e.padR);
    if (nl + nr > room) {
      if (l != null && r == null) {
        nl = math.max(0.0, room - nr);
      } else if (r != null && l == null) {
        nr = math.max(0.0, room - nl);
      } else {
        nl = math.min(nl, room / 2);
        nr = math.min(nr, room / 2);
      }
      if (nl + nr > room) nr = math.max(0.0, room - nl);
    }

    e.padL = nl;
    e.padR = nr;
    if (t != null) e.padT = side(t, e.padT);
    if (b != null) e.padB = side(b, e.padB);

    if (nl + nr != oldH) {
      e.autoFit = false; // a fixed width: the text re-wraps inside it
      e.w = math.max(minInner, total - (nl + nr));
    }
  }

  /// Back to the default: the outer width stays, the text re-wraps to fit it.
  static void reset(EditorElement e) {
    final total = outerWidth(e);
    e.padL = e.padR = e.padT = e.padB = kDefaultTextBgPad;
    e.ext.remove('textPad');
    e.ext.remove(_linkKey);
    final inner = total - (textPadActive(e) ? kDefaultTextBgPad * 2 : 0.0);
    if (inner != e.w) {
      e.autoFit = false;
      e.w = math.max(minInner, inner);
    }
  }

  /// A layer whose paddings are all 0 and that has no background box is a plain
  /// layer again (the padding no longer counts as "active").
  static void _tidy(EditorElement e) {
    if (e.padL == 0 && e.padR == 0 && e.padT == 0 && e.padB == 0 && e.bgColor == 0 && !e.gradients.containsKey('bg')) {
      e.ext.remove('textPad');
    }
  }

  /// The Padding option: ONE slider for the right and ONE for the left side.
  /// More padding = shorter lines (the text breaks onto more lines), less padding =
  /// longer lines again; the outer width of the layer stays fixed.
  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement e) {
    final active = textPadActive(e);
    // Not active yet: the layer has no padding, so everything shows 0.
    final l = active ? e.padL : 0.0, r = active ? e.padR : 0.0;
    final total = e.w + l + r;
    final room = math.max(0.0, total - minInner);

    Widget side(String label, double value, double maxV, void Function(double) set) {
      final top = math.max(1.0, math.min(max, maxV));
      return PropertySlider(
        host: host,
        stepButtons: true,
        exactInput: true,
        label: label,
        value: value.clamp(0.0, top).toDouble(),
        min: 0,
        max: top,
        onSet: (v) {
          set(v.roundToDouble());
          _tidy(e);
        },
        fmt: (v) => '${v.round()}',
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        side('Right Padding', r, room - l, (v) => apply(e, r: v)),
        side('Left Padding', l, room - r, (v) => apply(e, l: v)),
      ],
    );
  }
}
