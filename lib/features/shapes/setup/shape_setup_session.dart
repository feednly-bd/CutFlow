import 'dart:math' as math;
import 'dart:ui';
import 'package:flutter/foundation.dart';
import '../../../app/theme/colors.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/models/project_model.dart';
import '../../../core/utils/id_generator.dart';
import '../shape_model.dart';
import '../shape_renderer.dart';
import 'shape_resize_geometry.dart';

/// State of the "Custom Size & Position" setup screen.
///
/// Nothing in the project changes until the user taps Apply:
/// - NEW shape ([editId] == null): [preview] is added as a new layer on Apply.
/// - EXISTING shape ([editId] != null): Apply copies position + size of
///   [preview] back onto that layer (no second shape is created).
///
/// The box on screen is the shape's *displayed* size (`w * scale`), so a shape
/// that was pinch-scaled on the canvas opens at exactly the size the user sees.
class ShapeSetupSession extends ChangeNotifier {
  ShapeSetupSession._(this.preview, this.editId, this.maxSize);

  /// Setup for a shape that is about to be added.
  factory ShapeSetupSession.forNew(Project p, ShapeChoice s) {
    final side = p.cw * 0.3;
    final e = EditorElement(
      id: uid(),
      type: ElementType.shape,
      name: s.label,
      x: p.cw / 2,
      y: p.ch / 2,
      w: side,
      h: side,
      shape: s.kind,
      fill: AppColors.newShapeFill,
    );
    return ShapeSetupSession._(e, null, math.max(p.cw, p.ch) * 3);
  }

  /// Setup for a shape that is already on the canvas.
  ///
  /// A cropped shape is shown whole while it is being edited (so its box and
  /// handles are the real ones); the crop is put back on Apply.
  factory ShapeSetupSession.forEdit(Project p, EditorElement source) {
    final copy = EditorElement.fromJson(source.toJson());
    final s = ShapeSetupSession._(copy, source.id, math.max(p.cw, p.ch) * 3);
    if (shapeIsCropped(copy)) {
      s._crop = [copy.scL, copy.scT, copy.scR, copy.scB];
      // x / y is the centre of the visible part: go back to the full box centre.
      final off = rotateOffset(shapeCropOffset(copy) * copy.scale, copy.rotation);
      copy.x -= off.dx;
      copy.y -= off.dy;
      copy.scL = copy.scT = copy.scR = copy.scB = 0;
    }
    return s;
  }

  /// Shape Crop (L, T, R, B) of the edited shape, restored on Apply.
  List<double>? _crop;

  /// Writes the whole working copy back onto [target]: position, size, kind,
  /// radius, opacity and border settings, and puts the crop back.
  void copyTo(EditorElement target) {
    final c = _crop;
    target.w = preview.w;
    target.h = preview.h;
    // A layer still carrying its default name follows the new shape's name.
    if (target.name == shapeChoiceFor(target.shape).label) {
      target.name = shapeChoiceFor(preview.shape).label;
    }
    target.shape = preview.shape;
    target.radius = preview.radius;
    target.fillOp = preview.fillOp;
    target.fill = preview.fill;
    final fg = preview.gradients['fill'];
    if (fg == null) {
      target.gradients.remove('fill');
    } else {
      target.gradients['fill'] = fg.copy();
    }
    target.strokeW = preview.strokeW;
    target.strokeOp = preview.strokeOp;
    target.strokeColor = preview.strokeColor;
    final g = preview.gradients['stroke'];
    if (g == null) {
      target.gradients.remove('stroke');
    } else {
      target.gradients['stroke'] = g.copy();
    }
    var cx = preview.x, cy = preview.y;
    if (c != null) {
      target.scL = c[0];
      target.scT = c[1];
      target.scR = c[2];
      target.scB = c[3];
      final off = rotateOffset(shapeCropOffset(target) * target.scale, target.rotation);
      cx += off.dx;
      cy += off.dy;
    }
    target.x = cx;
    target.y = cy;
  }

  /// Switches the shape being set up to another kind (Shapes button in the
  /// setup panel). Size, position and every setting are kept.
  void changeShape(ShapeChoice choice) {
    if (preview.shape == choice.kind) return;
    if (preview.name == shapeChoiceFor(preview.shape).label) preview.name = choice.label;
    preview.shape = choice.kind;
    notifyListeners();
  }

  /// Lets the settings panel repaint the preview after it edited [preview].
  void touch() => notifyListeners();

  /// Working copy that is drawn while the user adjusts the box.
  final EditorElement preview;

  /// Layer being re-edited, or null when a new shape is being set up.
  final String? editId;

  /// Largest side (canvas pixels) the box may reach.
  final double maxSize;

  bool get isEditing => editId != null;

  Offset get center => Offset(preview.x, preview.y);
  Size get size => Size(preview.w * preview.scale, preview.h * preview.scale);
  double get rotation => preview.rotation;

  /// Sets centre and displayed size (canvas pixels).
  void setGeometry(Offset center, Size size) {
    preview.x = center.dx;
    preview.y = center.dy;
    preview.w = size.width / preview.scale;
    preview.h = size.height / preview.scale;
    notifyListeners();
  }

  /// Box in the shape's own (rotated) frame: centred on the origin.
  Rect get localRect => Rect.fromCenter(center: Offset.zero, width: size.width, height: size.height);
}
