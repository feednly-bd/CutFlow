import 'package:flutter/painting.dart';
import '../../core/models/editor_element_model.dart';

/// Every arrow / marking shape the Elements > Arrow tool can draw.
///
/// New values are only ever appended, so saved projects stay valid.
enum ArrowKind {
  thin,
  thick,
  straight,
  curved,
  doubleHeaded,
  circle,
  oval,
  rectangle,
  square,
  line,
  dashed,
  dotted,
  pointer,
  marker,
  highlight,
  direction,
  up,
  down,
  left,
  right,
}

extension ArrowKindInfo on ArrowKind {
  String get label {
    switch (this) {
      case ArrowKind.thin:
        return 'Thin Arrow';
      case ArrowKind.thick:
        return 'Thick Arrow';
      case ArrowKind.straight:
        return 'Straight Arrow';
      case ArrowKind.curved:
        return 'Curved Arrow';
      case ArrowKind.doubleHeaded:
        return 'Double-Headed';
      case ArrowKind.circle:
        return 'Circle';
      case ArrowKind.oval:
        return 'Oval';
      case ArrowKind.rectangle:
        return 'Rectangle';
      case ArrowKind.square:
        return 'Square';
      case ArrowKind.line:
        return 'Line';
      case ArrowKind.dashed:
        return 'Dashed Arrow';
      case ArrowKind.dotted:
        return 'Dotted Arrow';
      case ArrowKind.pointer:
        return 'Pointer';
      case ArrowKind.marker:
        return 'Marker';
      case ArrowKind.highlight:
        return 'Highlight';
      case ArrowKind.direction:
        return 'Direction';
      case ArrowKind.up:
        return 'Up Arrow';
      case ArrowKind.down:
        return 'Down Arrow';
      case ArrowKind.left:
        return 'Left Arrow';
      case ArrowKind.right:
        return 'Right Arrow';
    }
  }

  /// Drawn along the dragged line: the finger goes from the tail to the tip.
  /// (The other kinds fill the box the finger drags out.)
  bool get isLine => !isBox;

  /// Fills the rectangle spanned by the drag.
  bool get isBox {
    switch (this) {
      case ArrowKind.circle:
      case ArrowKind.oval:
      case ArrowKind.rectangle:
      case ArrowKind.square:
      case ArrowKind.up:
      case ArrowKind.down:
      case ArrowKind.left:
      case ArrowKind.right:
        return true;
      default:
        return false;
    }
  }

  /// Circle and Square always keep equal width and height.
  bool get keepsSquare => this == ArrowKind.circle || this == ArrowKind.square;

  /// Solid block arrows (they have no outline, so Thickness does not apply).
  bool get isBlock =>
      this == ArrowKind.up || this == ArrowKind.down || this == ArrowKind.left || this == ArrowKind.right;

  /// Outline shapes (circle, oval, rectangle, square).
  bool get isOutline => isBox && !isBlock;

  /// Free resize (width and height independently) is allowed.
  bool get freeResize => isBox && !keepsSquare;
}

/// What a layer of type [ElementType.arrow] stores in `ext['arrow']`.
class ArrowData {
  ArrowData._();

  static const String key = 'arrow';

  static ArrowKind kindOf(EditorElement e) {
    final m = e.ext[key];
    final name = m is Map ? m['kind'] : null;
    for (final k in ArrowKind.values) {
      if (k.name == name) return k;
    }
    return ArrowKind.straight;
  }

  static void setKind(EditorElement e, ArrowKind k) {
    e.ext[key] = {'kind': k.name};
  }

  /// Line thickness in canvas pixels (the layer's `strokeW`).
  static double thicknessOf(EditorElement e) => e.strokeW <= 0 ? 1 : e.strokeW;

  static Color colorOf(EditorElement e) => Color(e.color);
}
