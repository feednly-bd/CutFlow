import 'dart:async' show Timer;
import 'dart:math' as math;
import 'dart:ui' show Rect;
import 'package:flutter/gestures.dart'
    show PointerDownEvent, PointerEvent, PointerMoveEvent;
import 'package:flutter/services.dart' show HapticFeedback;
import 'package:flutter/widgets.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../../core/utils/element_bounds.dart';
import '../../core/utils/snap_guides.dart';
import '../../core/utils/snap_targets.dart';
import '../../core/utils/transform_geometry.dart';
import '../../core/utils/constants.dart';
import '../../core/utils/transform_session.dart';
import '../fx/fx_data.dart';
import '../layers/layer_controller.dart';
import '../text/text_selection.dart';
import '../toolbar/toolbar_registry.dart';
import '../toolbar/toolbar_view.dart';
import 'editor_controller.dart';
import 'editor_selection.dart';
import 'editor_state.dart';
import 'feature_registry.dart';

/// Canvas gestures: tap-select, drag to move, pinch to scale / rotate.
///
/// Pictures (layers and, in Ambient Mode, the photo background) show alignment
/// & positioning guides while they are dragged and snap onto them.
class EditorGestures {
  EditorGestures(this.c, this.state, {required this.onUiChanged});

  final EditorController c;
  final EditorUiState state;

  /// Called when a gesture changed [state] (the screen should rebuild).
  final VoidCallback onUiChanged;

  /// A layer was touched on the canvas (the pop-up toolbar uses it to come back).
  VoidCallback? onLayerTouched;

  /// A marquee mark auto-grouped its layers (group name, for a toast).
  void Function(String name)? onAutoGrouped;

  EditorElement? _drag;
  bool _dragBg = false; // the photo background (Ambient Mode) is being dragged
  CanvasTool? _tool; // Eraser brush / eyedropper while its panel is open
  EditorElement? _toolEl;
  int? _toolPointer; // the one finger that drives the tool
  bool _toolMode =
      false; // the running scale gesture belongs to an open tool: ignore it
  double _s0 = 1, _r0 = 0;

  // ---- text letters: long press picks a word, dragging on keeps selecting,
  // the two handles adjust it (the open letter option then changes only those) ----
  Timer? _lpTimer; // running while a text layer is held still
  Offset _lpStart = Offset.zero; // finger position (gesture area) at touch down
  Offset _lpPt = Offset.zero; // the same point in canvas units
  EditorElement? _lpEl;
  bool _lpFired = false; // the long press happened: this touch selects letters
  int _lpAnchorS = 0, _lpAnchorE = 0; // the word first picked
  int _selHandle = -1; // 0 / 1 = a selection handle is being dragged
  static const double _kLpSlop = 10; // screen px the finger may wobble
  static const Duration _kLpTime = Duration(milliseconds: 450);

  /// Stops a running long press (the screen is closing).
  void dispose() => _cancelLp();

  void _cancelLp() {
    _lpTimer?.cancel();
    _lpTimer = null;
    _lpEl = null;
  }

  void _fireLongPress() {
    _lpTimer = null;
    final e = _lpEl;
    if (e == null || _toolMode) return;
    final ts = TextLetterSelection.instance;
    if (!ts.selectWordAt(e, _lpPt)) return;
    final r = ts.rangeFor(e);
    if (r == null) return;
    _lpFired = true;
    _lpAnchorS = r.start;
    _lpAnchorE = r.end;
    _drag = null; // the touch now selects letters; it must not move the layer
    HapticFeedback.mediumImpact();
    // An open letter option (Font, Style, Size, Texture ...) stays open and now
    // works on exactly the selected letters; with none open, Color opens.
    state.elementBar = true;
    if (!kTextLetterToolIds.contains(state.sub)) state.sub = 'color';
    onUiChanged();
  }

  /// Top-left corner of the artboard inside the gesture area (set by the
  /// canvas). The gesture area is larger than the artboard so handles that
  /// stick out past its edge can still be touched.
  Offset origin = Offset.zero;

  // A transform handle (resize / rotate) is being dragged:
  ElementTransformSession? _xs;

  /// Perspective corner being dragged (0..3 = TL, TR, BR, BL), or -1.
  int _perspCorner = -1;

  /// true while the Perspective panel is open for the selected layer: the
  /// canvas then shows the four draggable corner handles instead of the
  /// normal selection handles.
  bool get perspectiveOpen =>
      state.elementBar && state.sub == 'perspective' && c.selected != null;
  BgPhotoTransformSession? _bs;

  // ── Marquee + group transform ──
  Offset? _marqueeStart;

  /// Snapshot of group members at gesture start (unlocked ones only).
  List<
      ({
        EditorElement e,
        double x,
        double y,
        double scale,
        double rot,
        double w,
        double h,
      })>? _groupSnap;
  Rect? _groupBounds0;
  TransformHandle? _groupHandle;

  void _snapshotGroup(EditorElement e) {
    final members = groupMembers(c.project, e).where((m) => !m.locked).toList();
    if (members.length < 2) {
      _groupSnap = null;
      _groupBounds0 = null;
      return;
    }
    _groupSnap = [
      for (final m in members)
        (e: m, x: m.x, y: m.y, scale: m.scale, rot: m.rotation, w: m.w, h: m.h),
    ];
    _groupBounds0 = groupBounds(groupMembers(c.project, e));
  }

  static Offset _rotPt(Offset o, double a) {
    final cs = math.cos(a), sn = math.sin(a);
    return Offset(o.dx * cs - o.dy * sn, o.dx * sn + o.dy * cs);
  }

  /// Set by [onScaleStart]: the touch began on empty canvas (no layer, no
  /// handle, no tool), so the canvas view itself may pinch-zoom / pan.
  /// Pinching a layer instead zooms that layer (up to 2048x).
  bool canViewZoom = false;

  /// A two-finger pinch zooms the canvas VIEW, not a layer: true unless the
  /// layer under the fingers was already selected by a separate tap before
  /// this gesture. Only a pre-selected layer pinch-zooms itself.
  bool pinchZoomsView = false;
  String? _selBeforeGesture;
  bool _viewPinchBegan = false;

  /// A scale gesture is running: when the second finger joins, the gesture
  /// restarts, but the selection from BEFORE the first finger still decides
  /// whether the pinch zooms the view or the layer.
  bool _gestureActive = false;
  final Set<int> _pointersDown = {};

  /// The pinch turned into a view zoom: undo the selection this touch made
  /// and drop the layer drag, so the layer is neither selected nor zoomed.
  void beginViewPinch() {
    if (_viewPinchBegan) return;
    _viewPinchBegan = true;
    _cancelLp();
    if (_drag != null || _dragBg) {
      _drag = null;
      _dragBg = false;
      _groupSnap = null;
      c.select(_selBeforeGesture);
      if (_selBeforeGesture == null) {
        state.elementBar = false;
        state.sub = null;
      }
      onUiChanged();
    }
  }

  /// true while an open tool panel (Eraser, Erase Color ...) owns the touch;
  /// the canvas then shows the selection outline without handles.
  bool get toolActive => _activeTool != null;

  /// Picker: while set, a touch on the canvas only reports its canvas point.
  void Function(Offset point)? onPick;

  /// true while the open tool temporarily locks the whole canvas (Selective
  /// Color Eraser). Derived from the open panel every time, so it cannot get
  /// stuck: closing the panel unlocks everything.
  bool get canvasLocked => _activeTool?.locksCanvas ?? false;

  CanvasTool? get _activeTool {
    final sel = c.selected;
    final sub = state.sub;
    if (sub == null) return null;
    if (state.elementBar)
      return sel == null ? null : FeatureRegistry.canvasToolFor(sel, sub);
    // A tool of a bottom-navigation tab (Brush > Mask works on the selected
    // layer; Brush > Brush / Pencil / Marker / Eraser draw even with nothing
    // selected, on a drawing layer of their own).
    return FeatureRegistry.tabCanvasToolFor(state.nav.name, sub, sel);
  }

  /// true while the Mask panel (Brush > Mask) is open: the
  /// panel chooses the layer, so a tap on the canvas may only select a layer
  /// (never move / resize it).
  bool get _maskPanelOpen =>
      !state.elementBar && state.nav == NavTab.brush && state.sub == 'mask';

  // ---- raw pointer: an open tool (Eraser, colour picker) gets the finger the
  // moment it touches the screen, exactly where it touches. ----

  /// Called when a text layer is double-tapped (the screen opens the text editor).
  void Function(EditorElement)? onEditText;
  DateTime _lastDown = DateTime.fromMillisecondsSinceEpoch(0);
  Offset _lastDownPos = Offset.zero;

  /// Two quick taps close together on a text layer open its editor directly.
  void _detectDoubleTap(PointerDownEvent e, double vs) {
    final now = DateTime.now();
    final quick =
        now.difference(_lastDown) < const Duration(milliseconds: 320) &&
            (e.localPosition - _lastDownPos).distance < 40;
    _lastDown = now;
    _lastDownPos = e.localPosition;
    if (!quick || onEditText == null) return;
    final hit = hitTopmost(
      c.project,
      (e.localPosition - origin) / vs,
      minSide: _minTouch(vs),
    );
    if (hit != null &&
        hit.type == ElementType.text &&
        hit.visible &&
        !hit.locked) {
      _lastDown = DateTime.fromMillisecondsSinceEpoch(
        0,
      ); // a third tap is not another double
      _cancelLp();
      c.select(hit.id);
      onEditText!(hit);
    }
  }

  /// A locked layer (picked in the Layers panel) is selected: an open tool must
  /// not paint on the canvas. Other touches behave normally (a tap elsewhere
  /// clears the selection, another layer can be picked); the locked layer
  /// itself and its handles never react.
  bool get _selectedIsLocked => c.selected?.locked ?? false;

  void onPointerDown(PointerDownEvent e, double vs) {
    _pointersDown.add(e.pointer);
    if (_activeTool == null) _detectDoubleTap(e, vs);
    if (_tool != null) return; // one finger only
    final t = _activeTool;
    if (t == null || _selectedIsLocked)
      return; // a locked layer is never painted on
    // The tool decides which layer it works on (default: the selected one; the
    // drawing tools may pick or create a drawing layer). null = ignore the touch.
    final sel = t.resolveTarget(c, c.selected);
    if (sel == null || sel.locked) return;
    _tool = t;
    _toolEl = sel;
    _toolPointer = e.pointer;
    _drag = null;
    _xs = null;
    _bs = null;
    _dragBg = false;
    t.onStart(c, sel, (e.localPosition - origin) / vs, vs);
  }

  void onPointerMove(PointerMoveEvent e, double vs) {
    final t = _tool, el = _toolEl;
    if (t == null || el == null || e.pointer != _toolPointer) return;
    t.onUpdate(c, el, (e.localPosition - origin) / vs, vs);
  }

  void onPointerEnd(PointerEvent e) {
    _pointersDown.remove(e.pointer);
    if (e.pointer != _toolPointer) return;
    final t = _tool, el = _toolEl;
    _tool = null;
    _toolEl = null;
    _toolPointer = null;
    if (t != null && el != null) t.onEnd(c, el);
  }

  /// Smallest touch area (canvas units) of an object, so tiny ones stay selectable.
  static double _minTouch(double vs) => 28 / vs;

  /// Position the finger asked for, before snapping. Snapping is applied on top
  /// of it every frame, so a picture can always be pulled off a guide again.
  double _rawX = 0, _rawY = 0;
  bool _cp = false;

  void onScaleStart(ScaleStartDetails d, double vs) {
    final pt = (d.localFocalPoint - origin) / vs;
    _xs = null;
    _bs = null;
    canViewZoom = false;
    pinchZoomsView = false;
    if (!_gestureActive && _pointersDown.length <= 1) {
      _viewPinchBegan = false;
      _selBeforeGesture = c.selectedId;
    }
    _gestureActive = true;

    // An open tool panel (Eraser, Erase Color eyedropper) owns the touch: it
    // already got the raw pointer (onPointerDown), so no move / select / resize
    // may run for this gesture.
    _dragBg = false;
    _toolMode = _activeTool != null;
    if (_toolMode) {
      _drag = null;
      return;
    }

    _cancelLp();
    _lpFired = false;
    _selHandle = -1;
    _perspCorner = -1;
    _groupHandle = null;
    _groupSnap = null;

    // Marquee mode: drag marks an area; layers inside it get selected.
    if (state.marquee) {
      _marqueeStart = pt;
      state.marqueeRect = Rect.fromPoints(pt, pt);
      state.marqueeIds.clear();
      _drag = null;
      _cp = false;
      onUiChanged();
      return;
    }
    // Handles of a letter selection (after a long press on a text) come first.
    final ts = TextLetterSelection.instance;
    final selEl = c.selected;
    if (selEl != null &&
        !selEl.locked &&
        selEl.type == ElementType.text &&
        ts.rangeFor(selEl) != null) {
      final h = ts.hitHandle(selEl, pt, vs);
      if (h >= 0) {
        _selHandle = h;
        _drag = null;
        _cp = false;
        return;
      }
    }

    // Perspective panel open: the four corner handles come first.
    if (perspectiveOpen) {
      final e = c.selected!;
      if (!e.locked && e.visible) {
        final pts = perspectiveCornerPoints(e);
        var best = -1;
        var bestD = 28 / vs;
        for (var i = 0; i < 4; i++) {
          final d = (pts[i] - pt).distance;
          if (d < bestD) {
            bestD = d;
            best = i;
          }
        }
        if (best >= 0) {
          _perspCorner = best;
          _drag = null;
          _cp = false;
          return;
        }
      }
    }

    // Group selected: its combined box handles transform every member.
    if (!perspectiveOpen && c.selected != null) {
      final members = groupMembers(c.project, c.selected!);
      if (members.length > 1) {
        final b = groupBounds(members);
        final h = hitHandle(TransformBox(b.center, b.size, 0), pt, vs);
        if (h != null) {
          _snapshotGroup(c.selected!);
          if (_groupSnap != null) {
            _groupHandle = h;
            _drag = null;
            _cp = false;
            return;
          }
        }
      }
    }

    // The handles of the selected object come first: resize, rotate.
    // (Not while Perspective is open: its corners replace them.)
    final cur = perspectiveOpen ? null : c.selected;
    if (cur != null && cur.visible) {
      final h = hitHandle(
        elementTransformBox(cur),
        pt,
        vs,
        sideHandles: sideHandlesForElement(cur),
      );
      if (h != null) {
        // The handles of a LOCKED layer are drawn but do nothing.
        if (cur.locked) {
          _drag = null;
          _cp = false;
          return;
        }
        _xs = ElementTransformSession(cur, h);
        _drag = null;
        _cp = false;
        return;
      }
    } else if (c.bgPhotoSelected) {
      final bb = bgPhotoTransformBox(c.project);
      final h =
          bb == null ? null : hitHandle(bb, pt, vs, sideHandles: const []);
      if (h != null) {
        _bs = BgPhotoTransformSession(c.project, h);
        _drag = null;
        _cp = false;
        return;
      }
    }

    final hit = hitTopmost(c.project, pt, minSide: _minTouch(vs));

    // No layer under the finger: in Ambient Mode the photo background itself
    // can be picked up (like an overlay picture).
    if (hit == null && !_maskPanelOpen) {
      final box = bgPhotoBox(c.project);
      if (box != null && box.contains(pt)) {
        _startBgDrag(box);
        return;
      }
    }

    // Empty canvas: pinch zooms the VIEW (512x), drag pans when zoomed.
    // A layer that was not already selected does not pinch-zoom either:
    // two fingers always zoom the canvas until a layer is tapped first.
    canViewZoom = hit == null && !_maskPanelOpen;
    pinchZoomsView =
        !_maskPanelOpen && (hit == null || hit.id != _selBeforeGesture);
    c.select(hit?.id);
    if (ts.elementId != null) {
      // Any other touch ends the letter selection.
      ts.clear();
      onUiChanged();
    }
    if (_maskPanelOpen) {
      // Mask editing: the tapped layer only becomes the layer being masked; the
      // panel stays open and nothing is moved by this gesture.
      _drag = null;
      _cp = false;
      onUiChanged();
      return;
    }
    if (hit != null &&
        !state.elementBar &&
        !(state.nav == NavTab.filter && state.sub == 'filters')) {
      state.elementBar = true;
      state.sub = null;
      onUiChanged();
    }
    if (hit != null) onLayerTouched?.call();
    _cp = false;
    if (hit != null && !hit.locked) {
      _drag = hit;
      _snapshotGroup(hit);
      _s0 = hit.scale;
      _r0 = hit.rotation;
      _rawX = hit.x;
      _rawY = hit.y;
    } else {
      _drag = null;
    }
    // Holding a text still for a moment selects the word under the finger.
    if (hit != null &&
        hit.type == ElementType.text &&
        hit.visible &&
        !_maskPanelOpen) {
      _lpEl = hit;
      _lpPt = pt;
      _lpStart = d.localFocalPoint;
      _lpTimer = Timer(_kLpTime, _fireLongPress);
    }
  }

  void _startBgDrag(BgPhotoBox box) {
    pinchZoomsView = _selBeforeGesture != kBgPhotoSelectionId;
    final p = c.project;
    if (c.selectedId != kBgPhotoSelectionId) {
      // Show the Background > Ambient panel (size, rotate, align, reset); the
      // photo has no layer toolbar and therefore no Delete.
      if (state.nav != NavTab.background || state.elementBar)
        ToolbarScrollMemory.resetForTab(NavTab.background.name);
      state.nav = NavTab.background;
      state.elementBar = false;
      state.sub = 'ambient';
      onUiChanged();
    }
    c.select(kBgPhotoSelectionId);
    _drag = null;
    _dragBg = true;
    _cp = false;
    _s0 = p.bgPhotoScale;
    _r0 = p.bgPhotoRot;
    _rawX = p.bgPhotoDx;
    _rawY = p.bgPhotoDy;
  }

  void onScaleUpdate(ScaleUpdateDetails d, double vs) {
    if (_toolMode) return;
    if (state.marquee && _marqueeStart != null) {
      if (d.pointerCount != 1) return;
      final pt = (d.localFocalPoint - origin) / vs;
      final rect = Rect.fromPoints(_marqueeStart!, pt);
      state.marqueeRect = rect;
      state.marqueeIds
        ..clear()
        ..addAll(layersInMarquee(c.project, rect).map((e) => e.id));
      onUiChanged();
      return;
    }
    if (_groupHandle != null && _groupSnap != null && _groupBounds0 != null) {
      if (d.pointerCount != 1) return;
      if (!_cp) {
        c.checkpoint();
        _cp = true;
      }
      final pt = (d.localFocalPoint - origin) / vs;
      final b = _groupBounds0!;
      final h = _groupHandle!;
      final snap = _groupSnap!;
      if (h.isRotate) {
        final delta = rotationFor(TransformBox(b.center, b.size, 0), pt);
        for (final m in snap) {
          final pos = b.center + _rotPt(Offset(m.x, m.y) - b.center, delta);
          m.e.x = pos.dx;
          m.e.y = pos.dy;
          m.e.rotation = m.rot + delta;
        }
        c.setTransformHint('${(delta * 180 / math.pi).round()}°');
      } else if (h.isCorner) {
        // Bottom-right: whole group scales together, ratio kept.
        final f =
            ((pt - b.center).distance / (b.bottomRight - b.center).distance)
                .clamp(0.01, kMaxLayerZoom)
                .toDouble();
        for (final m in snap) {
          final pos = b.center + (Offset(m.x, m.y) - b.center) * f;
          m.e.x = pos.dx;
          m.e.y = pos.dy;
          m.e.scale =
              (m.scale * f).clamp(kMinObjectScale, kMaxLayerZoom).toDouble();
        }
        c.setTransformHint('${(f * 100).round()}%');
      } else if (h.hx != 0) {
        // Middle left/right: group Width only.
        final anchor = h.hx > 0 ? b.left : b.right;
        final f = (((pt.dx - anchor) * h.hx) / b.width)
            .clamp(0.01, kMaxLayerZoom)
            .toDouble();
        for (final m in snap) {
          m.e.x = anchor + (m.x - anchor) * f;
          if (m.w > 0) m.e.w = m.w * f;
        }
        c.setTransformHint('W ${(b.width * f).round()}');
      } else {
        // Middle top/bottom: group Height only.
        final anchor = h.hy > 0 ? b.top : b.bottom;
        final f = (((pt.dy - anchor) * h.hy) / b.height)
            .clamp(0.01, kMaxLayerZoom)
            .toDouble();
        for (final m in snap) {
          m.e.y = anchor + (m.y - anchor) * f;
          if (m.h > 0) m.e.h = m.h * f;
        }
        c.setTransformHint('H ${(b.height * f).round()}');
      }
      c.changed();
      return;
    }
    if (_perspCorner >= 0) {
      final e = c.selected;
      if (e == null || d.pointerCount != 1) return;
      if (!_cp) {
        c.checkpoint();
        _cp = true;
      }
      final pt = (d.localFocalPoint - origin) / vs;
      // Canvas point -> layer-local point (undo translate / rotate / scale).
      final dx = pt.dx - e.x, dy = pt.dy - e.y;
      final cs = math.cos(-e.rotation), sn = math.sin(-e.rotation);
      final local = Offset(
        (dx * cs - dy * sn) / e.scale,
        (dx * sn + dy * cs) / e.scale,
      );
      final fx = PerspectiveFx.of(e);
      fx.setCorner(elementLocalBounds(e), _perspCorner, local);
      fx.on = true;
      fx.write(e);
      c.changed();
      return;
    }
    if (_selHandle >= 0) {
      final el = c.selected;
      if (el != null && el.type == ElementType.text) {
        final pt = (d.localFocalPoint - origin) / vs;
        if (TextLetterSelection.instance.dragHandle(el, _selHandle, pt, vs))
          onUiChanged();
      }
      return;
    }
    if (_lpFired) {
      final el = c.selected;
      if (el != null && el.type == ElementType.text && d.pointerCount == 1) {
        final pt = (d.localFocalPoint - origin) / vs;
        TextLetterSelection.instance.extendFromAnchor(
          el,
          _lpAnchorS,
          _lpAnchorE,
          pt,
        );
        onUiChanged();
      }
      return;
    }
    final xs = _xs, bs = _bs;
    if (xs != null || bs != null) {
      // A handle follows ONE finger; a second finger would make it jump.
      if (d.pointerCount != 1) return;
      if (!_cp) {
        c.checkpoint();
        _cp = true;
      }
      final pt = (d.localFocalPoint - origin) / vs;
      final p = c.project;
      final maxSide = math.max(p.cw, p.ch) * kMaxLayerZoom;
      if (xs != null) {
        xs.update(pt, maxSide: maxSide);
        c.setTransformHint(xs.hint);
      } else {
        bs!.update(pt, maxSide: maxSide);
        c.setTransformHint(bs.hint);
      }
      c.setGuides(SnapGuides.none);
      c.changed();
      return;
    }
    if (_dragBg) {
      _updateBg(d, vs);
      return;
    }
    final e = _drag;
    if (_lpTimer != null) {
      // A text is held down: until the finger really moves (or a second finger
      // joins) nothing moves, so a long press never nudges the layer.
      final still = d.pointerCount == 1 &&
          (d.localFocalPoint - _lpStart).distance < _kLpSlop;
      if (still) {
        if (e != null) {
          _rawX += d.focalPointDelta.dx / vs;
          _rawY += d.focalPointDelta.dy / vs;
        }
        return;
      }
      _cancelLp();
    }
    if (e == null) return;
    if (!_cp) {
      c.checkpoint();
      _cp = true;
    }
    _rawX += d.focalPointDelta.dx / vs;
    _rawY += d.focalPointDelta.dy / vs;
    final snap = _groupSnap;
    if (snap != null && _groupBounds0 != null) {
      // Whole group moves / pinches / rotates together about its centre.
      final start = snap.firstWhere(
        (m) => m.e.id == e.id,
        orElse: () =>
            (e: e, x: e.x, y: e.y, scale: _s0, rot: _r0, w: e.w, h: e.h),
      );
      final move = Offset(_rawX - start.x, _rawY - start.y);
      final centre = _groupBounds0!.center + move;
      final f = d.pointerCount >= 2 ? d.scale : 1.0;
      final delta = d.pointerCount >= 2 ? d.rotation : 0.0;
      for (final m in snap) {
        final pos =
            centre + _rotPt((Offset(m.x, m.y) + move - centre) * f, delta);
        m.e.x = pos.dx;
        m.e.y = pos.dy;
        if (d.pointerCount >= 2) {
          m.e.scale =
              (m.scale * f).clamp(kMinObjectScale, kMaxLayerZoom).toDouble();
          m.e.rotation = m.rot + delta;
        }
      }
      c.setGuides(SnapGuides.none);
      c.changed();
      return;
    }
    e.x = _rawX;
    e.y = _rawY;
    if (d.pointerCount >= 2) {
      e.scale =
          (_s0 * d.scale).clamp(kMinObjectScale, kMaxLayerZoom).toDouble();
      e.rotation = _r0 + d.rotation;
    }
    if (e.type == ElementType.image && d.pointerCount == 1) {
      final b = elementCanvasExtent(e);
      final r = _snap(
        Rect.fromLTRB(e.x + b.left, e.y + b.top, e.x + b.right, e.y + b.bottom),
        vs,
        skipId: e.id,
      );
      e.x += r.shift.dx;
      e.y += r.shift.dy;
      c.setGuides(r.guides);
    } else {
      c.setGuides(SnapGuides.none);
    }
    c.changed();
  }

  void _updateBg(ScaleUpdateDetails d, double vs) {
    final p = c.project;
    if (!bgPhotoEditable(p)) return;
    if (!_cp) {
      c.checkpoint();
      _cp = true;
    }
    _rawX += d.focalPointDelta.dx / vs;
    _rawY += d.focalPointDelta.dy / vs;
    p.bgPhotoDx = _rawX;
    p.bgPhotoDy = _rawY;
    if (d.pointerCount >= 2) {
      p.bgPhotoScale =
          (_s0 * d.scale).clamp(kMinObjectScale, kMaxLayerZoom).toDouble();
      p.bgPhotoRot = _wrap(_r0 + d.rotation);
    }
    if (d.pointerCount == 1) {
      final box = bgPhotoBox(p)!;
      final e = box.extent;
      final r = _snap(
        Rect.fromLTRB(
          box.cx + e.left,
          box.cy + e.top,
          box.cx + e.right,
          box.cy + e.bottom,
        ),
        vs,
        includeBg: false,
      );
      p.bgPhotoDx += r.shift.dx;
      p.bgPhotoDy += r.shift.dy;
      c.setGuides(r.guides);
    } else {
      c.setGuides(SnapGuides.none);
    }
    c.changed();
  }

  /// Guides for a dragged picture whose bounds are [box]: the canvas edges and
  /// centre lines, every other picture and (for layers) the photo background.
  SnapResult _snap(
    Rect box,
    double vs, {
    String? skipId,
    bool includeBg = true,
  }) {
    final p = c.project;
    return snapBox(
      box,
      Rect.fromLTWH(0, 0, p.cw, p.ch),
      imageSnapTargets(p, skipId: skipId, includeBg: includeBg),
      snapThreshold(vs),
    );
  }

  static double _wrap(double a) => math.atan2(math.sin(a), math.cos(a));

  void onScaleEnd(ScaleEndDetails d) {
    canViewZoom = false;
    pinchZoomsView = false;
    _gestureActive = false;
    if (state.marquee && _marqueeStart != null) {
      _marqueeStart = null;
      final r = state.marqueeRect;
      final ids = {...state.marqueeIds};
      // Marking groups automatically: no Group / Ungroup prompt. Ungroup
      // lives in the Layers panel.
      state.stopMarquee();
      if (r != null && (r.width >= 4 || r.height >= 4) && ids.length >= 2) {
        final name = LayerController(c).groupLayers(ids);
        if (name != null) onAutoGrouped?.call(name);
      }
      onUiChanged();
    }
    _groupHandle = null;
    _groupSnap = null;
    _perspCorner = -1;
    _cancelLp();
    _lpFired = false;
    _selHandle = -1;
    _perspCorner = -1;
    _toolMode = false;
    _dragBg = false;
    _xs = null;
    _bs = null;
    c.setTransformHint(null);
    c.setGuides(SnapGuides.none); // the guides disappear when the finger lifts
  }
}
