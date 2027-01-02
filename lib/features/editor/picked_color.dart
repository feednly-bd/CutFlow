import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import 'package:flutter/foundation.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/gradient_model.dart';
import '../../core/models/project_model.dart';
import '../../core/services/background_render.dart';
import '../../core/services/image_service.dart';
import '../../core/utils/id_generator.dart';
import '../../shared/color/paint_slot.dart';
import '../../shared/color/paint_value.dart';
import '../draw/draw_data.dart';

const double _thr = 441.6729559300637 * 0.10; // match tolerance

double _dist(int a, int b) {
  final r = ((a >> 16) & 255) - ((b >> 16) & 255);
  final g = ((a >> 8) & 255) - ((b >> 8) & 255);
  final bl = (a & 255) - (b & 255);
  return math.sqrt(r * r + g * g + bl * bl);
}

/// ONE colour picked on a layer (or the background, [layerId] == null). The
/// normal Color / Gradient panel writes through [apply]; only that colour
/// changes. Every apply starts again from the state at pick time.
class PickedColor {
  PickedColor(this.host, this.layerId, this.from) {
    final e = _element;
    final p = host.project;
    if (e != null) {
      _ints = [e.color, e.strokeColor, e.shadowColor, e.bgColor, e.fill, e.tintColor];
      _grads = {for (final g in e.gradients.entries) g.key: g.value.copy()};
      _ext = jsonEncode(e.ext);
      _file = e.file;
      _origFile = e.origFile;
    } else {
      _bg = p.bg;
      _bgKind = p.bgKind;
      _bgRef = p.bgRef;
      _bgGrad = p.bgGradient?.copy();
    }
    value = PaintValue.solid(0xFF000000 | from);
  }

  final EditorHost host;
  final String? layerId;
  final int from; // RGB
  late PaintValue value;

  late List<int> _ints;
  late Map<String, GradientSpec> _grads;
  late String _ext, _file, _origFile;
  late int _bg;
  late String _bgKind;
  String? _bgRef;
  GradientSpec? _bgGrad;
  int _gen = 0;

  EditorElement? get _element {
    for (final e in host.project.elements) {
      if (e.id == layerId) return e;
    }
    return null;
  }

  /// Drops a picture that is still being computed.
  void cancel() => _gen++;

  void restore() {
    _gen++;
    final p = host.project;
    if (layerId == null) {
      p
        ..bg = _bg
        ..bgKind = _bgKind
        ..bgRef = _bgRef
        ..bgGradient = _bgGrad?.copy();
      return;
    }
    final e = _element;
    if (e == null) return;
    e
      ..color = _ints[0]
      ..strokeColor = _ints[1]
      ..shadowColor = _ints[2]
      ..bgColor = _ints[3]
      ..fill = _ints[4]
      ..tintColor = _ints[5]
      ..file = _file
      ..origFile = _origFile;
    e.gradients
      ..clear()
      ..addAll({for (final g in _grads.entries) g.key: g.value.copy()});
    e.ext
      ..clear()
      ..addAll(jsonDecode(_ext) as Map<String, dynamic>);
  }

  void apply(PaintValue v) {
    value = v;
    restore();
    final g = v.gradient;
    final to = g != null ? g.stops.first.argb : (v.solid ?? (0xFF000000 | from));
    if (layerId == null) {
      _background(v, to);
      return;
    }
    final e = _element;
    if (e == null) return;

    final isText = e.type == ElementType.text;
    // Gradient stops that already hold the colour.
    for (final gr in e.gradients.values) {
      _stops(gr.stops, to);
    }
    // Fields: a gradient goes to the slot that can draw it.
    void field(int current, PaintSlot? slot, void Function(int) set) {
      if (!_hit(current)) return;
      if (g != null && slot != null) {
        slot.write(e, v);
      } else {
        set(_swap(current, to));
      }
    }

    field(e.color, isText ? PaintSlot.textColor : null, (c) => e.color = c);
    field(e.fill, e.type == ElementType.shape || e.type == ElementType.bezier ? PaintSlot.shapeFill : null,
        (c) => e.fill = c);
    field(e.strokeColor, PaintSlot.stroke, (c) => e.strokeColor = c);
    field(e.bgColor, isText ? PaintSlot.textBg : null, (c) => e.bgColor = c);
    field(e.shadowColor, null, (c) => e.shadowColor = c);
    _walk(e.ext, to);
    final draw = e.ext[DrawData.key];
    if (draw is Map) draw['rev'] = uid(); // redraw the strokes
    if (e.type == ElementType.image && _file.isNotEmpty) {
      _picture(_file, v, (name) {
        final cur = _element;
        if (cur == null) return;
        if (cur.origFile.isEmpty) cur.origFile = _file;
        cur.file = name;
      });
    }
  }

  void _background(PaintValue v, int to) {
    final p = host.project;
    final g = v.gradient;
    if (_bgKind == kBgColor && _hit(_bg)) {
      if (g != null) {
        p
          ..bgKind = kBgGradient
          ..bgGradient = g.copy();
      } else if ((to >>> 24) == 0) {
        p.bgKind = kBgTransparent;
      } else {
        p.bg = to;
      }
    } else if (_bgKind == kBgGradient && p.bgGradient != null) {
      _stops(p.bgGradient!.stops, to);
    } else if (_bgKind == kBgDesign) {
      final d = findBgDesign(_bgRef);
      if (d == null) return;
      final gr = GradientSpec.fromColors(d.colors, start: d.from, end: d.to);
      _stops(gr.stops, to);
      p
        ..bgKind = kBgGradient
        ..bgGradient = gr
        ..bgRef = null;
    } else if (_bgKind == kBgPhoto && _bgRef != null) {
      _picture(_bgRef!, v, (name) => host.project.bgRef = name);
    }
  }

  bool _hit(int c) => (c >>> 24) != 0 && _dist(c, from) <= _thr;
  int _swap(int c, int to) => (to >>> 24) == 0 ? (c & 0x00FFFFFF) : ((c & 0xFF000000) | (to & 0x00FFFFFF));

  /// The matching stops; for a colour between two stops, the nearer one.
  void _stops(List<GradientStop> list, int to) {
    if (list.isEmpty) return;
    final hits = [for (final s in list) if (_dist(s.color, from) <= _thr) s];
    if (hits.isEmpty) {
      var best = list.first;
      var bestD = _thr;
      for (var i = 0; i + 1 < list.length; i++) {
        for (var n = 1; n < 20; n++) {
          final d = _dist(ui.Color.lerp(ui.Color(list[i].color), ui.Color(list[i + 1].color), n / 20)!.value, from);
          if (d <= bestD) {
            bestD = d;
            best = n < 10 ? list[i] : list[i + 1];
          }
        }
      }
      if (bestD < _thr) hits.add(best);
    }
    for (final s in hits) {
      if ((to >>> 24) == 0) {
        s.opacity = 0;
      } else {
        s.color = 0xFF000000 | (to & 0x00FFFFFF);
      }
    }
  }

  /// Saved layer data: letter colours, effects, brush strokes.
  void _walk(Object? node, int to) {
    if (node is List) {
      for (var i = 0; i < node.length; i++) {
        final v = node[i];
        if (v is int && v >= 0x01000000 && _hit(v)) {
          node[i] = _swap(v, to);
        } else {
          _walk(v, to);
        }
      }
    } else if (node is Map) {
      if (node['c'] is int && node['p'] is List) {
        // brush stroke: RGB in 'c', strength in 'o', tool in 't'
        if (node['t'] != DrawTool.eraser.index && _dist(node['c'] as int, from) <= _thr) {
          if ((to >>> 24) == 0) {
            node['o'] = 0;
          } else {
            node['c'] = 0xFF000000 | (to & 0x00FFFFFF);
          }
        }
        return;
      }
      for (final k in node.keys.toList()) {
        if (k == 'mask') continue;
        final v = node[k];
        if (v is int && v >= 0x01000000 && _hit(v)) {
          node[k] = _swap(v, to);
        } else {
          _walk(v, to);
        }
      }
    }
  }

  /// Recolours the matching pixels of [file] into a new picture.
  Future<void> _picture(String file, PaintValue v, void Function(String name) use) async {
    final gen = _gen;
    final img = await ImageStore.load('${host.assets}/$file');
    final bd = await img?.toByteData(format: ui.ImageByteFormat.rawStraightRgba);
    if (img == null || bd == null || gen != _gen) return;
    final g = v.gradient;
    final res = await compute(_recolor, <String, Object>{
      'px': bd.buffer.asUint8List(bd.offsetInBytes, bd.lengthInBytes),
      'w': img.width,
      'h': img.height,
      'from': from,
      // 256 colours along the gradient (all the same for a solid colour)
      'lut': <int>[for (var i = 0; i < 256; i++) g == null ? v.solid ?? from : _at(g.stops, i / 255)],
      'geo': g == null ? <double>[0, 0, 1, 0] : <double>[g.start.dx, g.start.dy, g.end.dx, g.end.dy],
      'radial': g?.kind == GradientKind.radial,
    });
    final done = Completer<ui.Image>();
    ui.decodeImageFromPixels(res, img.width, img.height, ui.PixelFormat.rgba8888, done.complete);
    final out = await done.future;
    final name = '${uid()}.png';
    await writePngImage(out, '${host.assets}/$name');
    ImageStore.put('${host.assets}/$name', out);
    if (gen != _gen) return;
    use(name);
    host.changed();
  }
}

int _at(List<GradientStop> s, double t) {
  if (t <= s.first.pos) return s.first.argb;
  for (var i = 1; i < s.length; i++) {
    if (t <= s[i].pos) {
      final span = s[i].pos - s[i - 1].pos;
      return ui.Color.lerp(
              ui.Color(s[i - 1].argb), ui.Color(s[i].argb), span <= 0 ? 1 : (t - s[i - 1].pos) / span)!
          .value;
    }
  }
  return s.last.argb;
}

/// Straight RGBA in, premultiplied RGBA out. Soft edge at the tolerance.
Uint8List _recolor(Map<String, Object> m) {
  final px = m['px'] as Uint8List;
  final w = m['w'] as int, h = m['h'] as int, from = m['from'] as int;
  final lut = m['lut'] as List<int>;
  final geo = m['geo'] as List<double>;
  final radial = m['radial'] as bool;
  final dx = geo[2] - geo[0], dy = geo[3] - geo[1];
  final len2 = math.max(1e-9, dx * dx + dy * dy);
  final out = Uint8List(px.length);
  for (var i = 0; i < px.length; i += 4) {
    var a = px[i + 3].toDouble();
    if (a == 0) continue;
    var r = px[i].toDouble(), g = px[i + 1].toDouble(), b = px[i + 2].toDouble();
    final d = _dist((px[i] << 16) | (px[i + 1] << 8) | px[i + 2], from);
    if (d < _thr) {
      final k = math.min(1.0, (_thr - d) / (_thr * 0.25));
      final x = ((i >> 2) % w) / w - geo[0], y = ((i >> 2) ~/ w) / h - geo[1];
      final t = radial ? math.sqrt((x * x + y * y) / len2) : (x * dx + y * dy) / len2;
      final c = lut[(t.clamp(0.0, 1.0) * 255).round()];
      final ca = ((c >>> 24) & 255) / 255;
      r += (((c >> 16) & 255) - r) * k * ca;
      g += (((c >> 8) & 255) - g) * k * ca;
      b += ((c & 255) - b) * k * ca;
      a *= 1 - k * (1 - ca);
    }
    out[i] = (r * a / 255).round();
    out[i + 1] = (g * a / 255).round();
    out[i + 2] = (b * a / 255).round();
    out[i + 3] = a.round();
  }
  return out;
}
