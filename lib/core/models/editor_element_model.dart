import 'dart:convert';
import '../utils/id_generator.dart';
import '../utils/legacy_names.dart';
import 'gradient_model.dart';

/// Padding of a text background box: none, the border hugs the text.
const double kDefaultTextBgPad = 0;

/// Width of the canvas (project units), kept up to date by the renderer and the
/// text controller. A text layer is never laid out wider than this (divided by
/// its scale): longer text wraps into more lines instead of leaving the canvas.
/// 0 = unknown (no limit).
double textCanvasWidth = 0;

/// Largest padding (per side) the text background / Padding options allow.
const double kMaxTextPad = 400;

/// Furthest (per side) a text background may be pulled OUT of its box with the
/// Background size sliders - far beyond any canvas.
const double kMaxBgGrow = 3000;

/// Extra growth (px, negative = shrunk into the text) of one side of a text
/// background box: 'l', 'r', 't' or 'b'. Stored in `ext['bgGrow']`; 0 = the
/// plain box (text + padding), so old projects look the same.
double textBgGrow(EditorElement e, String side) {
  final m = e.ext['bgGrow'];
  if (m is Map) {
    final v = m[side];
    if (v is num) return v.toDouble();
  }
  return 0;
}

void setTextBgGrow(EditorElement e, String side, double v) {
  final cur = e.ext['bgGrow'];
  final m = cur is Map ? Map<String, dynamic>.from(cur) : <String, dynamic>{};
  if (v == 0) {
    m.remove(side);
  } else {
    m[side] = v;
  }
  if (m.isEmpty) {
    e.ext.remove('bgGrow');
  } else {
    e.ext['bgGrow'] = m;
  }
}

/// Biggest of the four background growths (0 when none grows) - how far the
/// box may reach outside the text box.
double textBgGrowMax(EditorElement e) {
  var m = 0.0;
  for (final s in const ['l', 'r', 't', 'b']) {
    final g = textBgGrow(e, s);
    if (g > m) m = g;
  }
  return m;
}

/// true when the padding of a text layer counts: it has a background box, or
/// the Padding option was used (`ext['textPad']`). Then the padding is part of
/// the layer's box (selection frame, alignment, Position).
bool textPadActive(EditorElement e) =>
    e.type == ElementType.text &&
    (e.bgColor != 0 || e.gradients.containsKey('bg') || e.ext['textPad'] == true);

/// `draw` (a drawing layer made by the Brush tab) and `arrow` (an arrow / shape
/// made by Elements > Arrow) are appended last so saved projects stay valid.
enum ElementType { image, text, shape, draw, arrow, bezier }

enum ShapeKind {
  rect,
  circle,
  triangle,
  star,
  // added later (new values are only ever appended so saved projects stay valid)
  diamond,
  pentagon,
  hexagon,
  octagon,
  rightTriangle,
  parallelogram,
  trapezoid,
  star4,
  star6,
  heart,
  arrow,
  cross,
  semicircle,
  ring,
  crescent,
  chevron,
  bubble,
  cloud,
  bolt,
}

/// One layer on the canvas. Position (x, y) is the element's centre.
class EditorElement {
  EditorElement({
    required this.id,
    required this.type,
    this.name = '',
    this.x = 0,
    this.y = 0,
    this.w = 100,
    this.h = 100,
    this.rotation = 0,
    this.scale = 1,
    this.opacity = 1,
    this.visible = true,
    this.locked = false,
    this.blend = 'Normal',
    this.file = '',
    this.origFile = '',
    this.imgW = 1,
    this.imgH = 1,
    this.brightness = 0,
    this.contrast = 0,
    this.saturation = 0,
    this.temperature = 0,
    this.blur = 0,
    this.cropL = 0,
    this.cropT = 0,
    this.cropR = 0,
    this.cropB = 0,
    this.flipH = false,
    this.flipV = false,
    this.text = '',
    this.fontSize = 100,
    this.color = 0xFFFFFFFF,
    this.bold = false,
    this.italic = false,
    this.underline = false,
    this.font = 'default',
    this.align = 2,
    this.letterSpacing = 0,
    this.autoFit = false,
    this.lineHeight = 1.2,
    this.strokeW = 0,
    this.strokeColor = 0xFF000000,
    this.shadowBlur = 0,
    this.shadowColor = 0x99000000,
    this.bgColor = 0,
    this.padL = kDefaultTextBgPad,
    this.padR = kDefaultTextBgPad,
    this.padT = kDefaultTextBgPad,
    this.padB = kDefaultTextBgPad,
    this.shape = ShapeKind.rect,
    this.fill = 0xFF4F8CFF,
    this.radius = 0,
    this.imgTurns = 0,
    this.hue = 0,
    this.tintColor = 0xFFFF9800,
    this.tintAmt = 0,
    this.strokeOp = 1,
    this.fillOp = 1,
    this.scL = 0,
    this.scT = 0,
    this.scR = 0,
    this.scB = 0,
    Map<String, GradientSpec>? gradients,
    Map<String, dynamic>? ext,
  })  : gradients = gradients ?? {},
        ext = ext ?? {};

  String id;
  ElementType type;
  String name;
  double x, y, w, h, rotation, scale, opacity;
  bool visible, locked;
  String blend;

  // image
  String file;

  /// The picture as first imported, kept once Eraser / Erase Color have baked
  /// edits into a new file ('' = never edited). Lets the user restore it.
  String origFile;
  int imgW, imgH;
  double brightness, contrast, saturation, temperature, blur;
  double cropL, cropT, cropR, cropB;
  bool flipH, flipV;

  // text
  String text;
  double fontSize;
  int color;
  bool bold, italic, underline;
  String font;
  int align; // index into TextAlign.values (0 left, 1 right, 2 center)
  double letterSpacing, lineHeight;

  /// Text only: the box always hugs the text (width = widest line). Set for a
  /// new text layer; dragging a side handle (manual width) turns it off.
  bool autoFit;
  double strokeW;
  int strokeColor;
  double shadowBlur;
  int shadowColor;
  int bgColor; // 0 = none

  /// Space between the text and the edge of its background box.
  double padL, padR, padT, padB;

  // shape
  ShapeKind shape;
  int fill;
  double radius;

  /// Shape with a picture inside: extra clockwise quarter turns (0..3) of the
  /// picture alone. The picture itself reuses `file`, `imgW/H`, `crop*`, `flip*`.
  int imgTurns;

  // image colour settings (Color tool)
  /// Hue rotation in degrees (-180..180).
  double hue;

  /// Tint colour (ARGB, alpha ignored) and how strongly it is mixed in (0..1).
  int tintColor;
  double tintAmt;

  /// Shape border opacity (0..1), independent of the border colour.
  double strokeOp;

  /// Shape FILL opacity (0..1): fades only the inside of the shape (colour,
  /// gradient and picture). The border keeps its own [strokeOp], and the layer
  /// [opacity] is no longer used for shapes (it stays 1).
  double fillOp;

  /// Shape crop: part of the shape's box (fraction 0..1 of its width / height)
  /// that is cut off each side. 0 everywhere = not cropped. The element's
  /// position (x, y) is the centre of what stays visible.
  double scL, scT, scR, scB;

  /// Optional gradient per paint slot ('fill', 'stroke', 'text', 'bg').
  /// When present it replaces the matching solid colour when drawing.
  Map<String, GradientSpec> gradients;

  /// Data owned by pluggable add-ons (e.g. the Mask tool keeps `ext['mask']`).
  /// JSON-safe values only. Saved only when not empty, so old projects load
  /// and save unchanged.
  Map<String, dynamic> ext;

  Map<String, dynamic> toJson() => {
        'id': id,
        'type': type.name,
        'name': name,
        'x': x,
        'y': y,
        'w': w,
        'h': h,
        'rotation': rotation,
        'scale': scale,
        'opacity': opacity,
        'visible': visible,
        'locked': locked,
        'blend': blend,
        'file': file,
        'origFile': origFile,
        'imgW': imgW,
        'imgH': imgH,
        'brightness': brightness,
        'contrast': contrast,
        'saturation': saturation,
        'temperature': temperature,
        'blur': blur,
        'cropL': cropL,
        'cropT': cropT,
        'cropR': cropR,
        'cropB': cropB,
        'flipH': flipH,
        'flipV': flipV,
        'text': text,
        'fontSize': fontSize,
        'color': color,
        'bold': bold,
        'italic': italic,
        'underline': underline,
        'font': font,
        'align': align,
        'letterSpacing': letterSpacing,
        'lineHeight': lineHeight,
        if (autoFit) 'autoFit': true,
        'strokeW': strokeW,
        'strokeColor': strokeColor,
        'shadowBlur': shadowBlur,
        'shadowColor': shadowColor,
        'bgColor': bgColor,
        'padL': padL,
        'padR': padR,
        'padT': padT,
        'padB': padB,
        'shape': shape.name,
        'fill': fill,
        'radius': radius,
        'imgTurns': imgTurns,
        'hue': hue,
        'tintColor': tintColor,
        'tintAmt': tintAmt,
        'strokeOp': strokeOp,
        if (type == ElementType.shape) 'fillOp': fillOp,
        if (scL != 0 || scT != 0 || scR != 0 || scB != 0) ...{'scL': scL, 'scT': scT, 'scR': scR, 'scB': scB},
        if (gradients.isNotEmpty) 'gradients': {for (final k in gradients.keys) k: gradients[k]!.toJson()},
        if (ext.isNotEmpty) 'ext': ext,
      };

  factory EditorElement.fromJson(Map<String, dynamic> j) {
    double d(String k, double def) => (j[k] as num?)?.toDouble() ?? def;
    int i(String k, int def) => (j[k] as num?)?.toInt() ?? def;
    bool b(String k, bool def) => (j[k] as bool?) ?? def;
    String s(String k, String def) => (j[k] as String?) ?? def;
    final isShape = s('type', 'shape') == 'shape';
    // Shapes saved before Fill Opacity existed faded fill AND border together
    // through the layer opacity. Keep their look for the inside (fillOp) and
    // give the border its own opacity, so the two are separate from now on.
    var layerOp = d('opacity', 1);
    var fillOp = d('fillOp', 1);
    var strokeOp = d('strokeOp', 1);
    if (isShape && !j.containsKey('fillOp') && layerOp < 1) {
      fillOp = layerOp;
      strokeOp = (strokeOp * layerOp).clamp(0.0, 1.0).toDouble();
      layerOp = 1;
    }
    return EditorElement(
      id: s('id', uid()),
      type: ElementType.values.byName(s('type', 'shape')),
      name: modernizeLegacyName(s('name', '')),
      x: d('x', 0),
      y: d('y', 0),
      w: d('w', 100),
      h: d('h', 100),
      rotation: d('rotation', 0),
      scale: d('scale', 1),
      opacity: layerOp,
      visible: b('visible', true),
      locked: b('locked', false),
      blend: s('blend', 'Normal'),
      file: s('file', ''),
      origFile: s('origFile', ''),
      imgW: i('imgW', 1),
      imgH: i('imgH', 1),
      brightness: d('brightness', 0),
      contrast: d('contrast', 0),
      saturation: d('saturation', 0),
      temperature: d('temperature', 0),
      blur: d('blur', 0),
      cropL: d('cropL', 0),
      cropT: d('cropT', 0),
      cropR: d('cropR', 0),
      cropB: d('cropB', 0),
      flipH: b('flipH', false),
      flipV: b('flipV', false),
      text: s('text', ''),
      fontSize: d('fontSize', 100),
      color: i('color', 0xFFFFFFFF),
      bold: b('bold', false),
      italic: b('italic', false),
      underline: b('underline', false),
      font: s('font', 'default'),
      align: i('align', 2),
      letterSpacing: d('letterSpacing', 0),
      lineHeight: d('lineHeight', 1.2),
      autoFit: b('autoFit', false),
      strokeW: d('strokeW', 0),
      strokeColor: i('strokeColor', 0xFF000000),
      shadowBlur: d('shadowBlur', 0),
      shadowColor: i('shadowColor', 0x99000000),
      bgColor: i('bgColor', 0),
      padL: d('padL', kDefaultTextBgPad),
      padR: d('padR', kDefaultTextBgPad),
      padT: d('padT', kDefaultTextBgPad),
      padB: d('padB', kDefaultTextBgPad),
      shape: ShapeKind.values.byName(s('shape', 'rect')),
      fill: i('fill', 0xFF4F8CFF),
      radius: d('radius', 0),
      imgTurns: i('imgTurns', 0),
      hue: d('hue', 0),
      tintColor: i('tintColor', 0xFFFF9800),
      tintAmt: d('tintAmt', 0),
      strokeOp: strokeOp,
      fillOp: fillOp,
      scL: d('scL', 0),
      scT: d('scT', 0),
      scR: d('scR', 0),
      scB: d('scB', 0),
      gradients: {
        for (final en in ((j['gradients'] as Map?) ?? {}).entries)
          en.key as String: GradientSpec.fromJson(Map<String, dynamic>.from(en.value as Map)),
      },
      ext: j['ext'] is Map
          ? Map<String, dynamic>.from(jsonDecode(jsonEncode(j['ext'])) as Map) // deep copy
          : null,
    );
  }
}
