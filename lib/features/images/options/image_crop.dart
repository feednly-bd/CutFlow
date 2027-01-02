import 'dart:math' as math;
import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import '../../../app/theme/app_theme.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/image_service.dart';
import '../../../shared/crop/crop_fit.dart';
import '../../../shared/crop/freeform_crop_page.dart';
import '../../../shared/icons/icons.dart';

/// Opens the GLOBAL freeform crop editor (`shared/crop/`) for image layer [e]
/// and writes the confirmed result back: `cropL/T/R/B`, flips and quarter
/// turns, as ONE undo step. The source file is never re-encoded.
Future<void> openImageCrop(BuildContext context, EditorHost host, EditorElement e) async {
  final path = '${host.assets}/${e.file}';
  final ui.Image? img = ImageStore.get(path) ?? await ImageStore.load(path);
  if (!context.mounted) return;
  if (img == null) {
    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Could not load the image')));
    return;
  }
  // Corner Radius lives INSIDE the crop editor, as a percentage of the largest
  // rounding the box allows (the layer still stores pixels in `radius`).
  double maxRadius() => math.max(1.0, math.min(e.w, e.h) / 2);
  final startPct = (e.radius / maxRadius() * 100).clamp(0.0, 100.0).toDouble();
  final r = await showFreeformCrop(
    context,
    image: img,
    cropL: e.cropL,
    cropT: e.cropT,
    cropR: e.cropR,
    cropB: e.cropB,
    flipH: e.flipH,
    flipV: e.flipV,
    theme: AppTheme.dark(),
    cornerRadiusPct: startPct,
  );
  if (r == null) return;
  host.checkpoint();
  e.cropL = r.left;
  e.cropT = r.top;
  e.cropR = r.right;
  e.cropB = r.bottom;
  e.flipH = r.flipH;
  e.flipV = r.flipV;
  if (r.turns != 0) e.rotation += r.turns * math.pi / 2;
  fixAspect(e); // layer box follows the cropped picture's ratio
  final pct = r.radiusPct;
  if (pct != null && (pct - startPct).abs() > 0.01) e.radius = pct / 100 * maxRadius();
  host.changed();
}

/// Crop of an image layer. Tapping the Crop option opens the global freeform
/// 8-point editor DIRECTLY (see `editor_screen.dart`, which calls
/// [openImageCrop] and shows no bottom panel). Rotate, flip, Reset and Corner
/// Radius are all inside that editor. This definition only exists so the
/// toolbar knows the option is ready; if a panel is ever built for it, it just
/// holds the same button.
class ImageCrop extends PropertyDefinition {
  const ImageCrop();

  @override
  String get toolId => 'crop';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    return SizedBox(
      width: double.infinity,
      child: FilledButton.tonalIcon(
        onPressed: () => openImageCrop(context, host, element),
        icon: const AppIcon(AppIcons.crop),
        label: const Text('Freeform Crop (8-point)'),
      ),
    );
  }
}
