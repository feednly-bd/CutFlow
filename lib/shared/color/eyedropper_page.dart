import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import 'package:flutter/gestures.dart' show kTouchSlop;
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/services/background_render.dart';
import '../../core/services/image_service.dart';
import '../../core/services/render_service.dart';
import '../../features/layers/layer_geometry.dart';
import '../../features/layers/layer_thumb.dart';
import 'color_math.dart';
import 'paint_thumb.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Full-screen eyedropper. Every picture-like layer (Text and Shape layers are left
/// out) and the canvas background has its own
/// thumbnail; tap one to see ONLY that layer. ONE finger places the ring (tap or
/// drag); only TWO fingers move / zoom the picture (or the magnifier button). Returns the sampled
/// ARGB colour (or null when cancelled).
Future<int?> pickColorFromCanvas(BuildContext context, EditorHost host) {
  return Navigator.of(context, rootNavigator: true).push<int>(
    MaterialPageRoute(fullscreenDialog: true, builder: (_) => _EyedropperPage(host: host)),
  );
}

/// One rendered layer (or the background) as pixels.
class _Pic {
  _Pic(this.image, this.bytes);
  final ui.Image image;
  final ByteData? bytes;
}

const List<double> _zoomSteps = [1, 2, 4, 8, 16];

class _EyedropperPage extends StatefulWidget {
  const _EyedropperPage({required this.host});
  final EditorHost host;

  @override
  State<_EyedropperPage> createState() => _EyedropperPageState();
}

class _EyedropperPageState extends State<_EyedropperPage> {
  /// Top layer first (same order as the Layers panel). The canvas background
  /// is the last thumbnail, index == _layers.length.
  late final List<EditorElement> _layers = widget.host.project.elements.reversed
      .where((l) => l.type != ElementType.text && l.type != ElementType.shape)
      .toList();
  final Map<int, _Pic> _cache = {};

  int _sel = 0;
  bool _loading = true;
  double _zoom = 1;
  Offset _focus = Offset.zero; // image pixel at the middle of the view
  Offset _ringOff = Offset.zero; // the ring's offset from the middle of the view (screen px)
  final Map<int, Offset> _fingers = {}; // fingers on the picture area
  Offset _downAt = Offset.zero; // where the first finger landed
  Offset _ringBefore = Offset.zero; // ring position before this touch
  bool _twoFingers = false; // this touch moves / zooms: the ring stays put
  bool _dragging = false; // one finger is dragging the ring
  double _fit = 1; // screen px per image px at zoom 1 (set while building)
  Size _view = Size.zero; // size of the picture area
  static const double _ringR = 22; // ring radius
  int _color = 0xFFFFFFFF;

  _Pic? get _pic => _cache[_sel];

  @override
  void initState() {
    super.initState();
    _select(0);
  }

  @override
  void dispose() {
    for (final p in _cache.values) {
      p.image.dispose();
    }
    super.dispose();
  }

  Future<void> _select(int i) async {
    _fingers.clear();
    setState(() {
      _sel = i;
      _loading = !_cache.containsKey(i);
    });
    if (!_cache.containsKey(i)) {
      final pic = await _render(i);
      if (!mounted) {
        pic.image.dispose();
        return;
      }
      _cache[i] = pic;
    }
    if (!mounted || _sel != i) return;
    final img = _cache[i]!.image;
    setState(() {
      _loading = false;
      _zoom = 1;
      _focus = Offset(img.width / 2, img.height / 2);
      _ringOff = Offset.zero;
      _sample();
    });
  }

  /// Draws ONE layer (or only the background) on a transparent picture.
  Future<_Pic> _render(int i) async {
    final p = widget.host.project;
    final dir = widget.host.assets;
    await preloadImages(p, dir);
    var b = _isBgIndex(i)
        ? ui.Rect.fromLTWH(0, 0, p.cw, p.ch)
        : layerPaintBounds(_layers[i]);
    if (!b.isFinite || b.width <= 0 || b.height <= 0) b = const ui.Rect.fromLTWH(0, 0, 1, 1);
    final k = math.min(4.0, 1400 / math.max(b.width, b.height));
    final w = math.max(1, (b.width * k).round());
    final h = math.max(1, (b.height * k).round());
    final rec = ui.PictureRecorder();
    final canvas = ui.Canvas(rec, ui.Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble()));
    canvas.scale(w / b.width, h / b.height);
    canvas.translate(-b.left, -b.top);
    if (_isBgIndex(i)) {
      paintCanvasBackground(canvas, p, dir, b);
    } else {
      paintElement(canvas, _layers[i], dir);
    }
    final pic = rec.endRecording();
    final img = await pic.toImage(w, h);
    pic.dispose();
    final bytes = await img.toByteData(format: ui.ImageByteFormat.rawStraightRgba);
    return _Pic(img, bytes);
  }

  bool _isBgIndex(int i) => i == _layers.length;

  void _sample() {
    final pic = _pic;
    if (pic == null || pic.bytes == null) return;
    // image pixel under the ring
    final ds = _fit * _zoom;
    final at = ds <= 0 ? _focus : _focus + _ringOff / ds;
    final x = at.dx.floor().clamp(0, pic.image.width - 1);
    final y = at.dy.floor().clamp(0, pic.image.height - 1);
    final i = (y * pic.image.width + x) * 4;
    final b = pic.bytes!;
    _color = argbFrom(b.getUint8(i + 3), b.getUint8(i), b.getUint8(i + 1), b.getUint8(i + 2));
  }

  void _clampFocus() {
    final img = _pic!.image;
    _focus = Offset(
      _focus.dx.clamp(0.0, img.width - 1.0).toDouble(),
      _focus.dy.clamp(0.0, img.height - 1.0).toDouble(),
    );
  }

  Offset get _viewMid => Offset(_view.width / 2, _view.height / 2);

  /// Puts the ring under [at] (kept on the picture, so the ring always shows
  /// exactly where the colour is taken from).
  void _placeRing(Offset at) {
    final img = _pic!.image;
    final ds = _fit * _zoom;
    if (ds <= 0) return;
    final px = _focus + (at - _viewMid) / ds;
    final on = Offset(
      px.dx.clamp(0.0, img.width - 0.01).toDouble(),
      px.dy.clamp(0.0, img.height - 0.01).toDouble(),
    );
    _ringOff = (on - _focus) * ds;
    _sample();
  }

  void _fingerDown(PointerDownEvent e) {
    _fingers[e.pointer] = e.localPosition;
    if (_fingers.length == 1) {
      _downAt = e.localPosition;
      _ringBefore = _ringOff;
      _twoFingers = false;
      _dragging = false;
    } else if (!_twoFingers) {
      // A second finger: this is move / zoom, so undo any ring movement.
      setState(() {
        _twoFingers = true;
        _ringOff = _ringBefore;
        _sample();
      });
    }
  }

  void _fingerMove(PointerMoveEvent e) {
    if (!_fingers.containsKey(e.pointer)) return;
    if (_fingers.length == 1) {
      _fingers[e.pointer] = e.localPosition;
      // the finger left over after a pinch does nothing
      if (_twoFingers) return;
      if (!_dragging && (e.localPosition - _downAt).distance <= kTouchSlop) return;
      setState(() {
        _dragging = true;
        _placeRing(e.localPosition);
      });
      return;
    }
    final ids = _fingers.keys.take(2).toList();
    Offset mid() => (_fingers[ids[0]]! + _fingers[ids[1]]!) / 2;
    double span() => (_fingers[ids[0]]! - _fingers[ids[1]]!).distance;
    final oldMid = mid(), oldSpan = span();
    _fingers[e.pointer] = e.localPosition;
    final newMid = mid(), newSpan = span();
    setState(() {
      final oldDs = _fit * _zoom;
      // the picture point between the fingers stays between the fingers
      final held = _focus + (oldMid - _viewMid) / oldDs;
      if (oldSpan > 0 && newSpan > 0) {
        _zoom = (_zoom * newSpan / oldSpan).clamp(1.0, 32.0).toDouble();
      }
      _focus = held - (newMid - _viewMid) / (_fit * _zoom);
      _clampFocus();
      _sample();
    });
  }

  void _fingerUp(PointerUpEvent e) {
    if (_fingers.remove(e.pointer) == null) return;
    if (_fingers.isEmpty && !_twoFingers) {
      // a tap (or the end of a drag): the ring goes there
      setState(() => _placeRing(e.localPosition));
    }
  }

  /// Magnifier button: 1x -> 2x -> 4x -> 8x -> 16x -> back to 1x.
  void _cycleZoom() {
    final next = _zoomSteps.firstWhere((z) => z > _zoom + 0.01, orElse: () => 1);
    setState(() {
      _zoom = next;
      _sample();
    });
  }

  Widget _thumb(int i) {
    final selected = i == _sel;
    final Widget content = i == _layers.length
        ? CustomPaint(painter: _BgThumbPainter(widget.host.project, widget.host.assets))
        : FittedBox(child: LayerThumb(element: _layers[i], assetsDir: widget.host.assets));
    return Padding(
      padding: const EdgeInsets.only(right: 12),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => _select(i),
        child: Container(
          width: 76,
          height: 76,
          padding: const EdgeInsets.all(3),
          decoration: BoxDecoration(
            border: Border.all(color: selected ? Colors.white : Colors.white24, width: selected ? 3 : 1),
            borderRadius: BorderRadius.circular(6),
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(3),
            child: SizedBox.expand(child: content),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final pic = _pic;
    final canAct = pic != null && !_loading;
    // The bar is filled with the primary colour: its icons must be onPrimary (white), the default
    // grey icon colour is almost invisible on it.
    Color ic(bool on) => on ? cs.onPrimary : cs.onPrimary.withValues(alpha: 0.4);
    return Scaffold(
      backgroundColor: AppColors.eyedropperBar,
      appBar: AppBar(
        scrolledUnderElevation: 0,
        surfaceTintColor: Colors.transparent,
        backgroundColor: cs.primary,
        foregroundColor: cs.onPrimary,
        automaticallyImplyLeading: false,
        leadingWidth: 64,
        leading: Center(child: PaintThumb(solid: _color, size: 36, circle: true)),
        actions: [
          IconButton(
            tooltip: 'Zoom',
            icon: AppIcon(_zoom >= _zoomSteps.last ? AppIcons.zoomFit : AppIcons.zoomIn, color: ic(canAct)),
            onPressed: pic == null || _loading ? null : _cycleZoom,
          ),
          IconButton(
            tooltip: 'Cancel',
            icon: AppIcon(AppIcons.close, color: ic(true)),
            onPressed: () => Navigator.pop(context),
          ),
          IconButton(
            tooltip: 'OK',
            icon: AppIcon(AppIcons.check, color: ic(canAct)),
            onPressed: pic == null || _loading ? null : () => Navigator.pop(context, _color),
          ),
          const SizedBox(width: 6),
        ],
      ),
      body: Column(children: [
        Container(
          height: 96,
          width: double.infinity,
          color: AppColors.eyedropperPanel,
          child: ListView.builder(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 10),
            itemCount: _layers.length + 1,
            itemBuilder: (_, i) => _thumb(i),
          ),
        ),
        Expanded(
          child: _loading || pic == null
              ? const Center(child: CircularProgressIndicator())
              : LayoutBuilder(builder: (context, cons) {
                  final img = pic.image;
                  final fit = math.min((cons.maxWidth - 16) / img.width, (cons.maxHeight - 16) / img.height);
                  _fit = fit;
                  _view = Size(cons.maxWidth, cons.maxHeight);
                  final ds = fit * _zoom; // screen pixels per image pixel
                  return Listener(
                    behavior: HitTestBehavior.opaque,
                    onPointerDown: _fingerDown,
                    onPointerMove: _fingerMove,
                    onPointerUp: _fingerUp,
                    onPointerCancel: (e) => _fingers.remove(e.pointer),
                    child: Stack(children: [
                      Positioned.fill(
                        child: CustomPaint(painter: _ViewPainter(img, _focus, ds)),
                      ),
                      Positioned(
                        left: cons.maxWidth / 2 + _ringOff.dx - _ringR,
                        top: cons.maxHeight / 2 + _ringOff.dy - _ringR,
                        child: IgnorePointer(
                          child: Container(
                            width: _ringR * 2,
                            height: _ringR * 2,
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              border: Border.all(color: Colors.white, width: 3),
                              boxShadow: const [BoxShadow(color: Colors.black54, blurRadius: 4)],
                            ),
                            child: Center(
                              child: Container(
                                width: 22,
                                height: 22,
                                decoration: BoxDecoration(
                                  shape: BoxShape.circle,
                                  color: Color(_color),
                                  border: Border.all(color: Colors.black54),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                      Positioned(
                        left: 0,
                        right: 0,
                        bottom: 12,
                        child: IgnorePointer(
                          child: Center(
                            child: Text(
                              '#${hex6(_color)}  ·  ${_zoom.toStringAsFixed(_zoom % 1 == 0 ? 0 : 1)}x',
                              style: const TextStyle(
                                color: Colors.white,
                                fontSize: 16,
                                fontWeight: FontWeight.w600,
                                shadows: [Shadow(color: Colors.black, blurRadius: 4)],
                              ),
                            ),
                          ),
                        ),
                      ),
                    ]),
                  );
                }),
        ),
      ]),
    );
  }
}

/// Shows [img] with image pixel [focus] at the middle of the view.
class _ViewPainter extends CustomPainter {
  _ViewPainter(this.img, this.focus, this.ds);
  final ui.Image img;
  final Offset focus;
  final double ds;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.clipRect(Offset.zero & size);
    final mid = size.center(Offset.zero);
    final screen = Rect.fromLTWH(
      mid.dx - focus.dx * ds,
      mid.dy - focus.dy * ds,
      img.width * ds,
      img.height * ds,
    );
    final visible = screen.intersect(Offset.zero & size);
    if (visible.width <= 0 || visible.height <= 0) return;
    // Checkerboard in screen space (cheap at any zoom) so transparency shows.
    paintChecker(canvas, visible);
    canvas.drawImageRect(
      img,
      Rect.fromLTWH(0, 0, img.width.toDouble(), img.height.toDouble()),
      screen,
      Paint()..filterQuality = ds >= 3 ? FilterQuality.none : FilterQuality.medium,
    );
  }

  @override
  bool shouldRepaint(covariant _ViewPainter old) => old.img != img || old.focus != focus || old.ds != ds;
}

/// Thumbnail of the canvas background (no layers) on a checkerboard.
class _BgThumbPainter extends CustomPainter {
  _BgThumbPainter(this.p, this.dir);
  final Project p;
  final String dir;

  @override
  void paint(Canvas canvas, Size size) {
    paintChecker(canvas, Offset.zero & size, cell: 6);
    final cw = p.cw, ch = p.ch;
    final k = math.min(size.width / cw, size.height / ch);
    final w = cw * k, h = ch * k;
    canvas.save();
    canvas.translate((size.width - w) / 2, (size.height - h) / 2);
    canvas.scale(k);
    paintCanvasBackground(canvas, p, dir, Rect.fromLTWH(0, 0, cw, ch));
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant _BgThumbPainter old) => true;
}
