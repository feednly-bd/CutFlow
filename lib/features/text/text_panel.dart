import '../../core/interfaces/property_definition.dart';
import 'options/text_alignment.dart';
import 'options/text_background.dart';
import 'options/text_color.dart';
import 'options/text_curve.dart';
import 'options/text_font.dart';
import 'options/text_padding.dart';
import 'options/text_size.dart';
import 'options/text_spacing.dart';
import 'options/text_stroke.dart';
import '../../shared/texture/texture_option.dart';
import 'options/text_style.dart';

/// The text customisation panel: the list of option files that make it up.
/// Position, opacity, rotation and blend use the shared common options.
class TextPanel {
  TextPanel._();

  static const List<PropertyDefinition> options = [
    TextSize(),
    TextPadding(),
    TextColor(),
    TextureOption(),
    TextFont(),
    TextStyleOption(),
    TextAlignment(),
    TextSpacing(),
    TextLineSpacing(),
    TextStroke(),
    TextBackground(),
    TextCurveOption(),
  ];
}
