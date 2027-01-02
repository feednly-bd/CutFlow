import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/id_generator.dart';
import 'draw_data.dart';

/// What Clear did (the editor shows a matching message).
enum DrawClearResult { cleared, nothing, locked }

/// Drawing-layer operations. Every one is ONE Undo step and only changes
/// `ext['draw']` of a drawing layer: photos, text and shapes are never touched.
///
/// A drawing ALWAYS stays a drawing layer (never baked into a picture), so
/// Brush strokes can be erased with the Eraser and edited again at any time.
class DrawController {
  DrawController._();

  /// Layer name given to new drawing layers.
  static const String layerName = 'Drawing';

  static bool isDraw(EditorElement? e) => e != null && e.type == ElementType.draw;

  /// A drawing layer the finger can paint on right now.
  static bool canDraw(EditorElement e) => isDraw(e) && !e.locked && e.visible;

  /// Topmost drawing layer (optionally only one that can be painted on).
  static EditorElement? topmostDraw(Project p, {bool paintableOnly = true}) {
    for (final e in p.elements.reversed) {
      if (!isDraw(e)) continue;
      if (paintableOnly && !canDraw(e)) continue;
      return e;
    }
    return null;
  }

  /// A new, empty drawing layer as large as the canvas, on top of everything
  /// (becomes the selected layer).
  static EditorElement addLayer(EditorHost host) {
    final p = host.project;
    final e = EditorElement(
      id: uid(),
      type: ElementType.draw,
      name: layerName,
      x: p.cw / 2,
      y: p.ch / 2,
      w: p.cw,
      h: p.ch,
    );
    host.add(e); // ONE Undo step (checkpoint inside)
    return e;
  }

  /// The layer a tool paints on, creating a new drawing layer when needed.
  ///
  /// Brush / Pencil / Marker: the selected drawing layer, or - when another
  /// kind of layer (or nothing) is selected - a NEW drawing layer on top, so a
  /// photo is never painted into. A locked / hidden selected drawing layer
  /// gives null (the panel explains why).
  /// Eraser: the selected drawing layer, else the topmost one; it never
  /// creates a layer (there would be nothing to erase).
  static EditorElement? target(EditorHost host, EditorElement? selected, DrawTool tool) {
    if (tool == DrawTool.eraser) {
      if (isDraw(selected)) return canDraw(selected!) ? selected : null;
      return topmostDraw(host.project);
    }
    if (isDraw(selected)) return canDraw(selected!) ? selected : null;
    return addLayer(host);
  }

  /// Short note for the tool panel: where the next stroke will go.
  static String describeTarget(Project p, EditorElement? selected, DrawTool tool) {
    if (isDraw(selected)) {
      if (selected!.locked) return 'Drawing layer is locked — unlock it to draw';
      if (!selected.visible) return 'Drawing layer is hidden — show it first to draw';
      return tool == DrawTool.eraser
          ? 'Erases the drawn parts of this Drawing layer'
          : 'Draws on this Drawing layer';
    }
    if (tool == DrawTool.eraser) {
      final top = topmostDraw(p);
      if (top == null) return 'No Drawing layer to erase — draw with Brush / Pencil / Marker first';
      return 'Erases the drawn parts of the top Drawing layer (images, text and shapes stay untouched)';
    }
    return 'Drag your finger to draw — a new Drawing layer will be created';
  }

  /// Adds a finished stroke. [fresh] = the layer was created for this very
  /// stroke: no second Undo step, so ONE Undo removes layer and stroke together.
  static void commit(EditorHost host, EditorElement e, DrawStroke s, {bool fresh = false}) {
    if (!fresh) host.checkpoint();
    DrawData.append(e, s);
    host.changed();
  }

  /// true when Clear would remove something (the Clear button is greyed out otherwise).
  static bool canClear(Project p, EditorElement? selected) {
    final e = isDraw(selected) ? selected : topmostDraw(p, paintableOnly: false);
    return e != null && DrawData.strokeCount(e) > 0;
  }

  /// Clear: removes every stroke of the selected drawing layer (or of the
  /// topmost one when another layer is selected). The layer itself stays.
  static DrawClearResult clear(EditorHost host, EditorElement? selected) {
    final e = isDraw(selected) ? selected : topmostDraw(host.project, paintableOnly: false);
    if (e == null || DrawData.strokeCount(e) == 0) return DrawClearResult.nothing;
    if (e.locked) return DrawClearResult.locked;
    host.checkpoint();
    DrawData.clear(e);
    host.changed();
    return DrawClearResult.cleared;
  }
}
