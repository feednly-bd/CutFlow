import '../../core/models/editor_element_model.dart';
import 'paint_value.dart';

/// Which paintable property of an element a colour / gradient edits.
/// Every slot stores its solid colour in the old int field (compatible with
/// existing projects) and an optional gradient in `EditorElement.gradients`.
enum PaintSlot { shapeFill, stroke, textColor, textBg, arrow, drawTint, imageTint }

extension PaintSlotAccess on PaintSlot {
  String get key {
    switch (this) {
      case PaintSlot.shapeFill:
        return 'fill';
      case PaintSlot.stroke:
        return 'stroke';
      case PaintSlot.textColor:
        return 'text';
      case PaintSlot.textBg:
        return 'bg';
      case PaintSlot.arrow:
        return 'arrow';
      case PaintSlot.drawTint:
        return 'draw';
      case PaintSlot.imageTint:
        return 'tint';
    }
  }

  int solidOf(EditorElement e) {
    switch (this) {
      case PaintSlot.shapeFill:
        return e.fill;
      case PaintSlot.stroke:
        return e.strokeColor;
      case PaintSlot.textColor:
        return e.color;
      case PaintSlot.textBg:
        return e.bgColor;
      case PaintSlot.arrow:
      case PaintSlot.drawTint:
        return e.color;
      case PaintSlot.imageTint:
        return e.tintColor;
    }
  }

  void setSolid(EditorElement e, int v) {
    switch (this) {
      case PaintSlot.shapeFill:
        e.fill = v;
        break;
      case PaintSlot.stroke:
        e.strokeColor = v;
        break;
      case PaintSlot.textColor:
        e.color = v;
        break;
      case PaintSlot.textBg:
        e.bgColor = v;
        break;
      case PaintSlot.arrow:
      case PaintSlot.drawTint:
        // Arrows and drawings are always opaque in the solid colour; the
        // transparency of the drawn shape comes from the shape itself.
        e.color = 0xFF000000 | (v & 0xFFFFFF);
        break;
      case PaintSlot.imageTint:
        e.tintColor = 0xFF000000 | (v & 0xFFFFFF);
        break;
    }
  }

  PaintValue read(EditorElement e) {
    final g = e.gradients[key];
    return g != null ? PaintValue.gradient(g.copy()) : PaintValue.solid(solidOf(e));
  }

  /// Writes [v] into [e]. A gradient also stores its first stop as the solid
  /// colour (fallback / quick preview); a solid removes the gradient.
  void write(EditorElement e, PaintValue v) {
    final g = v.gradient;
    if (g != null) {
      e.gradients[key] = g.copy();
      setSolid(e, 0xFF000000 | (g.stops.first.color & 0xFFFFFF));
    } else {
      e.gradients.remove(key);
      setSolid(e, v.solid ?? solidOf(e));
    }
  }
}
