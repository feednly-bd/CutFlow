import '../../core/interfaces/property_definition.dart';
import 'options/shape_blend.dart';
import 'options/shape_blur.dart';
import 'options/shape_crop.dart';
import 'options/shape_fill.dart';
import 'options/shape_opacity.dart';
import 'options/shape_position.dart';
import 'options/shape_radius.dart';
import 'options/shape_rotation.dart';
import 'options/shape_size.dart';
import 'options/shape_stroke.dart';
import 'options/shape_type.dart';
import '../images/options/image_adjustment.dart';
import '../../shared/texture/texture_option.dart';

/// The shape customisation panel: the list of option files that make it up.
/// To add a shape option, create a file in `options/` and list it here.
class ShapePanel {
  ShapePanel._();

  static const List<PropertyDefinition> options = [
    ShapeType(),
    ShapeCrop(),
    ShapePosition(),
    ShapeSize(),
    ShapeFill(),
    TextureOption(),
    ImageAdjustment(), // Color Filters: same panel as a picture
    ShapeStroke(),
    ShapeStrokeWidth(),
    ShapeStrokeOpacity(),
    ShapeOpacity(),
    ShapeBlur(),
    ShapeRadius(),
    ShapeRotation(),
    ShapeBlend(),
  ];
}
