import 'dart:ui';
import '../../core/interfaces/element_extension.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import 'mask_brush.dart';
import 'mask_data.dart';
import 'mask_geometry.dart';
import 'mask_session.dart';
import '../../app/theme/colors.dart';

/// Plugs the Mask into the render pipeline: wherever a layer is drawn (canvas,
/// layer thumbnails, Merge, Export) the mask is applied the same way.
///
/// The layer is drawn normally into a group, then the mask (alpha = how much
/// stays visible) is multiplied in with `dstIn`. The layer's own pixels are
/// never touched.
class MaskExtension extends ElementExtension {
  const MaskExtension();

  @override
  String get id => MaskData.key;

  @override
  Iterable<String> files(EditorElement e) {
    final d = MaskData.of(e);
    if (d == null || d.file.isEmpty) return const [];
    return [d.file];
  }

  @override
  bool? visibilityOverride(EditorElement e) => MaskEditState.open ? MaskEditState.visibility[e.id] : null;

  @override
  bool paintElement(
    Canvas canvas,
    EditorElement e, {
    required String assetsDir,
    required bool original,
    required VoidCallback paint,
  }) {
    if (original) return false; // "compare with original" shows the unmasked layer

    final data = MaskData.of(e);
    final strokes = MaskSessions.strokesFor(e.id);
    final preview = MaskEditState.previewId == e.id;
    if (!preview) {
      if (data == null && strokes.isEmpty) return false;
      if (data != null && !data.on) return false; // switched off: draw the plain layer
    }
    final d = data ?? MaskData();

    Image? image;
    if (d.file.isNotEmpty) {
      image = ImageStore.get('$assetsDir/${d.file}');
      // Not loaded yet (e.g. right after Undo): draw the plain layer for now.
      if (image == null) return false;
    }

    final box = maskBox(e);

    if (preview) {
      // Mask Preview: the mask itself, black = hidden, white = revealed.
      canvas.drawRect(box, Paint()..color = AppColors.black);
      paintMaskLayer(canvas, box,
          image: image, base: d.base, strokes: strokes, invert: d.inv, blend: BlendMode.srcOver);
      return true;
    }

    // Room for what the layer draws outside its box (outline, shadow, blur).
    final bounds = box.inflate(e.strokeW + e.shadowBlur * 2 + e.blur * 3 + ElementExtensionRegistry.marginFor(e) + 64);
    canvas.saveLayer(bounds, Paint());
    paint();
    canvas.saveLayer(bounds, Paint()..blendMode = BlendMode.dstIn);
    // Outside the box nothing is masked; inside it the mask replaces this white.
    canvas.drawRect(bounds, Paint()..color = AppColors.white);
    paintMaskLayer(canvas, box,
        image: image, base: d.base, strokes: strokes, invert: d.inv, blend: BlendMode.src);
    canvas.restore();
    canvas.restore();
    return true;
  }
}
