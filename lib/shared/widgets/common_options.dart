import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/constants.dart';
import 'option_tile.dart';
import 'position_panels.dart';
import '../resize/resize_panel.dart';
import '../resize/resize_target.dart';
import 'property_slider.dart';

/// Options that behave identically for every element type:
/// position, size (Resize panel), opacity, rotation and blend mode.
///
/// Feature option files (e.g. `shape_opacity.dart`) wrap these so each
/// feature still has a predictable file per option without duplicated code.
class CommonOptions {
  CommonOptions._();

  /// Position: Left / H-centre / Right / Top / V-centre / Bottom, with ✓ / ✕.
  static Widget position(EditorHost host, EditorElement e) =>
      PositionPanel(key: ValueKey('pos-${e.id}'), host: host, element: e);

  /// Relative Position: "move by" slider + four direction buttons, with ✓ / ✕.
  static Widget relativePosition(EditorHost host, EditorElement e) =>
      RelativePositionPanel(key: ValueKey('relpos-${e.id}'), host: host, element: e);

  /// Size: the shared Resize panel (Maintain Ratio + Width + Height sliders).
  /// Used for images, shapes and text, so they all resize the same way.
  static Widget scale(EditorHost host, EditorElement e) => ResizePanel(
        key: ValueKey('resize-${e.id}'),
        host: host,
        target: e.type == ElementType.text ? TextResizeTarget(e) : ElementResizeTarget(e),
      );

  static Widget opacity(EditorHost host, EditorElement e) =>
      PropertySlider(host: host, label: 'Opacity', value: e.opacity, min: 0, max: 1, onSet: (v) => e.opacity = v);

  static Widget rotation(EditorHost host, EditorElement e) => PropertySlider(
        host: host,
        label: 'Rotation',
        value: e.rotation * 180 / math.pi,
        min: -180,
        max: 180,
        onSet: (v) => e.rotation = v * math.pi / 180,
        fmt: (v) => '${v.round()}°',
      );

  static Widget blend(EditorHost host, EditorElement e) => OptionChipRow(chips: [
        for (final b in blendModes.keys)
          Padding(
            padding: const EdgeInsets.only(right: 8),
            child: ChoiceChip(
              label: Text(b),
              selected: e.blend == b,
              onSelected: (_) {
                host.checkpoint();
                e.blend = b;
                host.changed();
              },
            ),
          ),
      ]);

  /// Fallback options used when a feature does not define its own.
  /// `rel_size` is the image toolbar's name for the size tool.
  static const List<PropertyDefinition> all = [
    _Common('position', _position),
    _Common('rel_position', _relPosition),
    _Common('size', _scale),
    _Common('rel_size', _scale),
    _Common('opacity', _opacity),
    _Common('rotate', _rotation),
    _Common('blend', _blend),
  ];

  static Widget? _position(BuildContext c, EditorHost h, EditorElement e) => position(h, e);
  static Widget? _relPosition(BuildContext c, EditorHost h, EditorElement e) => relativePosition(h, e);
  static Widget? _scale(BuildContext c, EditorHost h, EditorElement e) => scale(h, e);
  static Widget? _opacity(BuildContext c, EditorHost h, EditorElement e) => opacity(h, e);
  static Widget? _rotation(BuildContext c, EditorHost h, EditorElement e) => rotation(h, e);
  static Widget? _blend(BuildContext c, EditorHost h, EditorElement e) => blend(h, e);
}

class _Common extends PropertyDefinition {
  const _Common(this.toolId, this._builder);

  @override
  final String toolId;
  final Widget? Function(BuildContext, EditorHost, EditorElement) _builder;

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      _builder(context, host, element);
}
