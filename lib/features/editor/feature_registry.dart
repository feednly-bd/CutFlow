import 'dart:ui' show Canvas;
import 'package:flutter/widgets.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/element_extension.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/texture/texture_extension.dart';
import '../../shared/widgets/common_options.dart';
import '../arrow/arrow_module.dart';
import '../bezier/bezier_module.dart';
import '../draw/draw_module.dart';
import '../fx/fx_module.dart';
import '../filters/filter_module.dart';
import '../images/image_module.dart';
import '../mask/mask_module.dart';
import '../noise/noise_module.dart';
import '../reflection/reflection_module.dart';
import '../shapes/shape_module.dart';
import '../text/text_module.dart';

/// Connects the Editor to the independent feature modules.
///
/// To add a feature: implement `EditorFeature` and register it in
/// [registerAll]. The Editor never imports a feature's internals.
class FeatureRegistry {
  FeatureRegistry._();

  static final List<EditorFeature> _features = [];

  /// Registers every built-in feature (call once at start-up).
  static void registerAll() {
    register(const ReflectionModule()); // first = outermost: the copy includes Mask and effects
    ElementExtensionRegistry.register(const TextureExtension()); // texture pictures of any layer
    register(const ShapeModule());
    register(const TextModule());
    register(const ImageModule());
    register(const FilterModule());
    register(const MaskModule());
    register(const DrawModule());
    register(const ArrowModule()); // Elements > Arrow: arrows and shapes drawn with the finger
    register(const BezierModule()); // Elements > Bezier: pen paths, editable anchors and handles
    register(const FxModule()); // after Mask: the mask is applied on top of the effects
    register(const NoiseModule()); // last = innermost: the grain is part of the layer, so shadows / 3D / mask use it
  }

  static void register(EditorFeature feature) {
    _features.removeWhere((f) => f.id == feature.id);
    _features.add(feature);
    final type = feature.elementType;
    final renderer = feature.renderer;
    if (type != null && renderer != null) {
      ElementRendererRegistry.register(type, renderer);
    }
    for (final x in feature.extensions) {
      ElementExtensionRegistry.register(x);
    }
  }

  static EditorFeature? forType(ElementType type) {
    for (final f in _features) {
      if (f.elementType == type) return f;
    }
    return null;
  }

  static PropertyDefinition? _common(String toolId) {
    for (final o in CommonOptions.all) {
      if (o.toolId == toolId) return o;
    }
    return null;
  }

  /// A feature option that replaces the layer type's own option for [toolId].
  static PropertyDefinition? _override(String toolId) {
    for (final f in _features) {
      for (final o in f.overrideOptions) {
        if (o.toolId == toolId && o.isImplemented) return o;
      }
    }
    return null;
  }

  /// true when [toolId] has a working panel for [e] (otherwise "coming soon").
  static bool isElementToolReady(EditorElement e, String toolId) {
    if (_override(toolId) != null) return true;
    if (forType(e.type)?.hasTool(toolId) ?? false) return true;
    return _common(toolId) != null;
  }

  /// Panel body for [toolId] on [e]: the element's feature first, then the
  /// shared options (position, size, opacity, rotation, blend).
  static Widget? buildElementPanel(
      BuildContext context, EditorHost host, EditorElement e, String toolId) {
    final over = _override(toolId)?.build(context, host, e);
    if (over != null) return over;
    final own = forType(e.type)?.buildPanel(context, host, e, toolId);
    if (own != null) return own;
    return _common(toolId)?.build(context, host, e);
  }

  /// Touch tool for the open panel [toolId] on [e] (Eraser brush, eyedropper...),
  /// or null when the normal move / scale gestures should run.
  static CanvasTool? canvasToolFor(EditorElement e, String toolId) {
    final f = forType(e.type);
    if (f == null) return null;
    for (final t in f.canvasTools) {
      if (t.toolId == toolId && t.isActive(e)) return t;
    }
    return null;
  }

  /// Touch tool of a bottom-navigation tab panel ([tab] = `NavTab.name`, e.g.
  /// the Mask and drawing tools in 'brush'): it works on the selected layer [e]
  /// while the panel [toolId] is open, or null when there is none. Tools that
  /// do not need a selection (drawing) also answer when [e] is null.
  static CanvasTool? tabCanvasToolFor(String tab, String toolId, EditorElement? e) {
    for (final f in _features) {
      for (final t in f.canvasTools) {
        if (t.tabId != tab || t.toolId != toolId) continue;
        if (e == null ? !t.needsSelection : t.isActive(e)) return t;
      }
    }
    return null;
  }

  /// true when a feature provides the tab tool [toolId] of [tab].
  static bool hasTabTool(String tab, String toolId) {
    for (final f in _features) {
      for (final t in f.canvasTools) {
        if (t.tabId == tab && t.toolId == toolId) return true;
      }
    }
    return false;
  }

  /// Lets every tool draw its overlay (brush cursor, ...) above the canvas.
  static void paintToolOverlays(Canvas canvas, double scale) {
    for (final f in _features) {
      for (final t in f.canvasTools) {
        t.paintOverlay(canvas, scale);
      }
    }
  }
}
