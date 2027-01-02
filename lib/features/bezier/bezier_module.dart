import 'package:flutter/widgets.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'bezier_edit_tool.dart';
import 'bezier_panel.dart';
import 'bezier_pen.dart';
import 'bezier_renderer.dart';

/// Bezier feature module (Elements tab > Bezier).
///
/// | File | Role |
/// |---|---|
/// | `bezier_path.dart` | anchors, handles, JSON (`ext['bezier']`), stroke-width setting |
/// | `bezier_geometry.dart` | curve maths, hit tests, anchor insert / smooth / delete, layer transform, re-centring |
/// | `bezier_paint.dart` | THE drawing code of the layer, and the editing overlay |
/// | `bezier_renderer.dart` | plugs the drawing into the layer system; Size option target |
/// | `bezier_pen.dart` | the pen: draft in progress + the finger tool that places anchors |
/// | `bezier_edit_tool.dart` | editing an existing path by touch; panel actions |
/// | `bezier_panel.dart` | all panels (pen, size, fill, stroke, thickness, path, anchor, handle) |
///
/// A path is a normal layer: it can be moved, rotated, resized, flipped,
/// copied, masked, given shadows and merged like any other layer.
class BezierModule extends EditorFeature {
  const BezierModule();

  @override
  String get id => 'bezier';

  @override
  ElementType? get elementType => ElementType.bezier;

  @override
  ElementRenderer? get renderer => const BezierRenderer();

  // Position, Rotate, Opacity, Blend are the shared common options; Shadow is
  // the layer-effects module's option for every layer type.
  @override
  List<PropertyDefinition> get options => const [
        _BezierOption('size', BezierPanel.sizeBody),
        _BezierOption('fill', BezierPanel.fillBody),
        _BezierOption('stroke', BezierPanel.strokeBody),
        _BezierOption('stroke_width', BezierPanel.thicknessBody),
        _BezierOption('path_editing', BezierPanel.pathBody),
        _BezierOption('anchor', BezierPanel.anchorBody),
        _BezierOption('control_handle', BezierPanel.handleBody),
      ];

  @override
  List<CanvasTool> get canvasTools => BezierTools.all;
}

class _BezierOption extends PropertyDefinition {
  const _BezierOption(this.toolId, this._build);

  @override
  final String toolId;
  final Widget Function(EditorHost, EditorElement) _build;

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => _build(host, element);
}

/// Canvas tools owned by the bezier feature.
class BezierTools {
  BezierTools._();

  static final List<CanvasTool> all = [
    BezierPenTool(), // Elements > Bezier: draw a new path
    BezierEditTool('path_editing', paintsOverlay: true), // draws the editing overlay for all three
    BezierEditTool('anchor'),
    BezierEditTool('control_handle'),
  ];
}
