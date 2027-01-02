import 'dart:math' as math;
import 'package:flutter/gestures.dart' show PointerScrollEvent;
import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/render_service.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../../core/utils/constants.dart';
import 'editor_controller.dart';
import 'editor_gestures.dart';
import 'editor_selection.dart';
import '../shapes/setup/shape_setup_overlay.dart';
import '../shapes/setup/shape_setup_session.dart';
import '../../core/utils/transform_geometry.dart';
import '../layers/layer_controller.dart';
import '../text/text_selection.dart';
import 'feature_registry.dart';

/// Paints the project and the selection overlay.
///
/// [origin] is where the artboard's top-left sits on screen (it moves when
/// the canvas view is zoomed / panned); [viewScale] is screen pixels per
/// canvas pixel at the current view zoom.
class ProjectPainter extends CustomPainter {
  ProjectPainter(this.c, this.viewScale,
      {this.origin = Offset.zero,
      this.skipId,
      this.showSelection = true,
      this.showHandles = true,
      this.perspectiveOpen = false,
      this.marqueeRect,
      this.marqueeIds = const {}})
      : super(repaint: c);
  final EditorController c;
  final double viewScale;
  final Offset origin;

  /// Layer left out while the shape setup shows its live preview instead.
  final String? skipId;
  final bool showSelection;

  /// false = selection outline only (a touch tool such as the Eraser is open).
  final bool showHandles;

  /// Perspective panel open: show its four corner handles instead.
  final bool perspectiveOpen;

  /// Marquee area being marked to group layers (canvas units), or null.
  final Rect? marqueeRect;

  /// Layers inside the marquee (highlighted).
  final Set<String> marqueeIds;

  @override
  void paint(Canvas canvas, Size size) {
    // Artboard shadow (clipped to the viewport, so any zoom is cheap).
    final board = Rect.fromLTWH(origin.dx, origin.dy, c.project.cw * viewScale,
        c.project.ch * viewScale);
    canvas.drawRect(
      board.shift(const Offset(0, 3)),
      Paint()
        ..color = Colors.black26
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 8),
    );
    canvas.save();
    canvas.translate(origin.dx, origin.dy);
    paintProject(canvas, c.project, c.assets,
        scale: viewScale,
        original: c.compareOriginal,
        skipId: skipId,
        transparentPreview: c.transparentPreview);
    if (showSelection && c.bgPhotoSelected) {
      final box = bgPhotoBox(c.project);
      if (box != null) {
        paintBgPhotoSelection(canvas, box, viewScale,
            handles: showHandles, hint: c.transformHint);
      }
    }
    final sid = c.selectedId;
    if (showSelection && sid != null) {
      for (final e in c.project.elements) {
        if (e.id == sid && e.visible) {
          // While a drawing tool is open the canvas-sized frame of the drawing
          // layer would only be in the way.
          if (e.type == ElementType.draw && !showHandles) continue;
          final members = groupMembers(c.project, e);
          if (perspectiveOpen && showHandles) {
            paintPerspectiveHandles(canvas, e, viewScale);
          } else if (members.length > 1) {
            // Group: faint outline per member, one box + handles for all.
            for (final m in members) {
              if (m.visible)
                paintSelection(canvas, m, viewScale, handles: false);
            }
            final b = groupBounds(members);
            paintTransformBox(
              canvas,
              TransformBox(b.center, b.size, 0),
              viewScale,
              handles: showHandles,
              hint: c.transformHint,
            );
          } else {
            paintSelection(canvas, e, viewScale,
                handles: showHandles, hint: c.transformHint);
          }
          // Letters picked by a long press (to colour them separately).
          if (showHandles && e.type == ElementType.text)
            paintTextSelection(canvas, e, viewScale);
        }
      }
    }
    // Marquee: marked area + the layers inside it.
    final mq = marqueeRect;
    if (mq != null) {
      canvas.save();
      canvas.scale(viewScale);
      final px = 1 / viewScale;
      canvas.drawRect(mq, Paint()..color = const Color(0x222196F3));
      final dash = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.6 * px
        ..color = const Color(0xFF2196F3);
      // Dashed border.
      void dashed(Offset a, Offset b) {
        final len = (b - a).distance;
        if (len <= 0) return;
        final dir = (b - a) / len;
        for (var t = 0.0; t < len; t += 10 * px) {
          canvas.drawLine(
              a + dir * t, a + dir * math.min(t + 6 * px, len), dash);
        }
      }

      dashed(mq.topLeft, mq.topRight);
      dashed(mq.topRight, mq.bottomRight);
      dashed(mq.bottomRight, mq.bottomLeft);
      dashed(mq.bottomLeft, mq.topLeft);
      final hl = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2 * px
        ..color = const Color(0xFF2196F3);
      for (final e in c.project.elements) {
        if (marqueeIds.contains(e.id))
          canvas.drawRect(elementCanvasBounds(e), hl);
      }
      canvas.restore();
    }
    // Alignment & positioning guides while a picture is dragged.
    paintGuides(canvas, c.guides, c.project.cw, c.project.ch, viewScale);
    FeatureRegistry.paintToolOverlays(canvas, viewScale);
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant ProjectPainter oldDelegate) => true;
}

/// The canvas area: fits the project into the available space and wires gestures.
///
/// Canvas VIEW zoom: pinch on empty canvas (or mouse wheel) zooms the view up
/// to 512x (51200%); dragging empty canvas pans while zoomed, and the zoom
/// chip resets to fit. Pinching a layer zooms that layer instead (2048x).
///
/// The touch area is the WHOLE canvas area (not just the artboard) so the
/// selection handles of an object that sticks out past the artboard edge can
/// still be dragged.
class EditorCanvas extends StatefulWidget {
  const EditorCanvas(
      {super.key, required this.c, required this.gestures, this.setup});

  final EditorController c;
  final EditorGestures gestures;

  /// While set, the shape setup overlay covers the canvas and normal canvas
  /// gestures are paused.
  final ShapeSetupSession? setup;

  @override
  State<EditorCanvas> createState() => _EditorCanvasState();
}

class _EditorCanvasState extends State<EditorCanvas> {
  /// View zoom over the fit scale: 1 = whole canvas fits, max 512 (51200%).
  double _zoom = 1;

  /// Pan: how far the artboard centre is shifted from the viewport centre.
  Offset _pan = Offset.zero;

  // Captured at the start of a view pinch so it never jumps.
  double _zoom0 = 1;
  Offset _anchorCanvas = Offset.zero; // canvas point under the fingers at start

  void _resetZoom() => setState(() {
        _zoom = 1;
        _pan = Offset.zero;
      });

  @override
  Widget build(BuildContext context) {
    final c = widget.c;
    final gestures = widget.gestures;
    return Container(
      color: Theme.of(context).brightness == Brightness.dark
          ? Theme.of(context).colorScheme.surfaceContainerLow
          : const Color(0xFFE8E9ED), // light grey around the canvas
      child: LayoutBuilder(
        builder: (ctx, cons) {
          final p = c.project;
          final fitVs = math.min(
            (cons.maxWidth - 24) / p.cw,
            (cons.maxHeight - 24) / p.ch,
          );
          final setup = widget.setup;
          // Shape setup always works at fit zoom, exactly as before.
          final zoom = setup == null ? _zoom : 1.0;
          final vs = fitVs * zoom;
          final centre = Offset(cons.maxWidth / 2, cons.maxHeight / 2);
          final origin = centre +
              (setup == null ? _pan : Offset.zero) -
              Offset(p.cw * vs / 2, p.ch * vs / 2);
          gestures.origin = origin;

          // Zoom to [z] keeping the canvas point [anchor] under screen
          // point [focal]; returns the pan that achieves it.
          Offset panFor(double z, Offset anchor, Offset focal) {
            final o = focal - anchor * (fitVs * z);
            return o -
                (centre - Offset(p.cw * fitVs * z / 2, p.ch * fitVs * z / 2));
          }

          final board = CustomPaint(
            size: Size.infinite,
            painter: ProjectPainter(
              c,
              vs,
              origin: origin,
              skipId: setup?.editId,
              showSelection: setup == null,
              showHandles: !gestures.toolActive,
              perspectiveOpen: gestures.perspectiveOpen,
              marqueeRect: gestures.state.marqueeRect,
              marqueeIds: gestures.state.marqueeIds,
            ),
          );

          if (setup != null) {
            // Setup mode: same artboard at fit zoom, touch overlay on top.
            return Stack(
              fit: StackFit.expand,
              children: [
                IgnorePointer(child: board),
                ShapeSetupOverlay(
                    session: setup,
                    origin: origin,
                    viewScale: vs,
                    assetsDir: c.assets),
              ],
            );
          }

          return Stack(
            fit: StackFit.expand,
            children: [
              // Raw pointer first (Eraser / colour picker start at the exact
              // touch point), then the normal tap / drag / pinch gestures.
              Listener(
                behavior: HitTestBehavior.translucent,
                onPointerDown: (e) => gestures.onPointerDown(e, vs),
                onPointerMove: (e) => gestures.onPointerMove(e, vs),
                onPointerUp: gestures.onPointerEnd,
                onPointerCancel: gestures.onPointerEnd,
                onPointerSignal: (e) {
                  // Mouse wheel: zoom the view around the cursor.
                  if (e is! PointerScrollEvent) return;
                  final anchor = (e.localPosition - origin) / vs;
                  final z = (_zoom * (e.scrollDelta.dy < 0 ? 1.15 : 1 / 1.15))
                      .clamp(1.0, kMaxCanvasViewZoom)
                      .toDouble();
                  setState(() {
                    _zoom = z;
                    _pan = z <= 1
                        ? Offset.zero
                        : panFor(z, anchor, e.localPosition);
                  });
                },
                child: GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onScaleStart: (d) {
                    gestures.onScaleStart(d, vs);
                    _zoom0 = _zoom;
                    _anchorCanvas = (d.localFocalPoint - origin) / vs;
                  },
                  onScaleUpdate: (d) {
                    // Two fingers zoom the VIEW (512x max) unless the layer
                    // under them was already selected by a separate tap;
                    // one finger on empty canvas pans while zoomed.
                    if ((d.pointerCount >= 2 &&
                            (gestures.canViewZoom ||
                                gestures.pinchZoomsView)) ||
                        (gestures.canViewZoom && _zoom > 1)) {
                      if (d.pointerCount >= 2) gestures.beginViewPinch();
                      final z = d.pointerCount >= 2
                          ? (_zoom0 * d.scale)
                              .clamp(1.0, kMaxCanvasViewZoom)
                              .toDouble()
                          : _zoom;
                      setState(() {
                        _zoom = z;
                        _pan = z <= 1
                            ? Offset.zero
                            : panFor(z, _anchorCanvas, d.localFocalPoint);
                      });
                      return;
                    }
                    gestures.onScaleUpdate(d, vs);
                  },
                  onScaleEnd: gestures.onScaleEnd,
                  child: board,
                ),
              ),
              // Picker: covers the canvas, so no layer moves while picking.
              if (gestures.onPick != null)
                _PickOverlay(
                  onPick: (local) => gestures.onPick?.call((local - origin) / vs),
                ),
              if (_zoom > 1.001)
                Positioned(
                  top: 10,
                  right: 10,
                  child: Material(
                    color: Colors.black87,
                    borderRadius: BorderRadius.circular(16),
                    child: InkWell(
                      borderRadius: BorderRadius.circular(16),
                      onTap: _resetZoom,
                      child: Padding(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 12, vertical: 6),
                        child: Text(
                          '${(_zoom * 100).round()}%  ✕',
                          style: const TextStyle(
                              color: Colors.white,
                              fontSize: 13,
                              fontWeight: FontWeight.w600),
                        ),
                      ),
                    ),
                  ),
                ),
            ],
          );
        },
      ),
    );
  }
}

/// A ring that follows the finger; lifting the finger picks that point.
class _PickOverlay extends StatefulWidget {
  const _PickOverlay({required this.onPick});
  final void Function(Offset local) onPick;

  @override
  State<_PickOverlay> createState() => _PickOverlayState();
}

class _PickOverlayState extends State<_PickOverlay> {
  Offset? _at;

  @override
  Widget build(BuildContext context) => Listener(
        behavior: HitTestBehavior.opaque,
        onPointerDown: (e) => setState(() => _at = e.localPosition),
        onPointerMove: (e) => setState(() => _at = e.localPosition),
        onPointerUp: (e) => widget.onPick(e.localPosition),
        child: Stack(
          children: [
            if (_at != null)
              Positioned(
                left: _at!.dx - 18,
                top: _at!.dy - 18,
                child: Container(
                  width: 36,
                  height: 36,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.white, width: 3),
                    boxShadow: const [BoxShadow(color: Colors.black54, blurRadius: 4)],
                  ),
                ),
              ),
          ],
        ),
      );
}
