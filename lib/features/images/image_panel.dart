import '../../core/interfaces/property_definition.dart';
import 'options/image_adjustment.dart';
import 'options/image_color.dart';
import 'options/image_crop.dart';
import 'options/image_erase_color.dart';
import 'options/image_eraser.dart';
import 'options/image_opacity.dart';
import 'options/image_rotation.dart';
import 'options/image_stroke.dart';
import '../../shared/texture/texture_option.dart';

/// The image customisation panel: the list of option files that make it up.
/// Position, size and blend use the shared common options.
/// Stroke / Eraser / Erase Color live in their own files (`image_stroke.dart`,
/// `image_eraser.dart`, `image_erase_color.dart`); the canvas touch part of the
/// last two is in `image_tools.dart`.
/// (`image_filter.dart` / `image_flip.dart` are helpers used by the panels above.)
class ImagePanel {
  ImagePanel._();

  static const List<PropertyDefinition> options = [
    ImageCrop(),
    ImageColor(),
    TextureOption(),
    ImageAdjustment(),
    ImageOpacity(),
    ImageRotation(),
    ImageStroke(),
    ImageEraser(),
    ImageEraseColor(),
  ];
}
