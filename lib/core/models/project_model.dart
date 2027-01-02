import 'editor_element_model.dart';
import 'gradient_model.dart';
import '../utils/legacy_names.dart';
import '../utils/constants.dart';

/// Canvas background kinds (stored as strings in project.json).
const String kBgColor = 'color'; // solid colour from [Project.bg]
const String kBgTransparent = 'transparent'; // no background at all (PNG export)
const String kBgDesign = 'design'; // built-in design, [Project.bgRef] = design id
const String kBgGradient = 'gradient'; // [Project.bgGradient]
const String kBgPhoto = 'photo'; // photo copied to assets, [Project.bgRef] = file name

/// Default Blur value (0..100) of the photo background's Ambient Mode.
const double kDefaultBgBlur = 50;

/// Selection id used while the photo background itself is selected on the
/// canvas (Ambient Mode). It is not a layer, so it never appears in the layer
/// list and can never be deleted.
const String kBgPhotoSelectionId = '__bg_photo__';

/// Lightweight summary of a saved project (home screen list).
class ProjectInfo {
  ProjectInfo({
    required this.id,
    required this.name,
    required this.updated,
    required this.dir,
    this.thumbStamp = 0,
    this.saved = false,
    this.blank = false,
    DateTime? created,
  }) : created = created ?? updated;
  final String id;
  final String name;
  final DateTime updated;
  final String dir;

  /// The user saved (bookmarked) this project: it is never removed automatically.
  final bool saved;

  /// Nothing was ever put on the canvas (see [Project.isBlank]).
  final bool blank;

  /// When the project was first made (the oldest unsaved one is removed first).
  final DateTime created;

  /// When `thumb.png` was last written (ms since epoch, 0 = none). Lets the
  /// preview be read again when only the picture changed.
  final int thumbStamp;
  String get thumb => '$dir/thumb.png';
}

class Project {
  Project({
    required this.id,
    required this.name,
    required this.cw,
    required this.ch,
    this.bg = 0xFFFFFFFF,
    this.bgKind = kBgColor,
    this.bgRef,
    this.bgGradient,
    this.bgCropL = 0,
    this.bgCropT = 0,
    this.bgCropR = 0,
    this.bgCropB = 0,
    this.bgFlipH = false,
    this.bgFlipV = false,
    this.bgTurns = 0,
    this.bgStretch = false,
    this.bgAmbient = false,
    this.bgBlur = kDefaultBgBlur,
    this.bgPhotoW = 0,
    this.bgPhotoH = 0,
    this.bgPhotoDx = 0,
    this.bgPhotoDy = 0,
    this.bgPhotoScale = 1,
    this.bgPhotoRot = 0,
    this.bgNoise,
    this.bgAdjust,
    List<EditorElement>? elements,
    DateTime? updated,
    DateTime? created,
    this.saved = false,
  })  : elements = elements ?? [],
        updated = updated ?? DateTime.now(),
        created = created ?? updated ?? DateTime.now();

  String id;
  String name;
  double cw, ch;
  int bg;

  /// What fills the canvas behind every layer. See the kBg* constants.
  String bgKind;

  /// Design id (kBgDesign) or asset file name (kBgPhoto); null otherwise.
  String? bgRef;

  /// Canvas gradient (bgKind == kBgGradient).
  GradientSpec? bgGradient;

  /// Crop of the photo background: fractions CUT OFF each side of the source
  /// picture (same meaning as `EditorElement.cropL/T/R/B`), flips, and extra
  /// clockwise quarter turns. The file itself is never changed.
  double bgCropL, bgCropT, bgCropR, bgCropB;
  bool bgFlipH, bgFlipV;
  int bgTurns;

  /// Image Size > "Don't re-crop": the photo background is stretched to the
  /// exact canvas size instead of being cover-cropped to it.
  bool bgStretch;

  /// Ambient Mode of the photo background: the picture is shown whole (fitted)
  /// in front of a blurred, colour-matched copy of itself that fills the canvas.
  /// [bgBlur] is the blur amount on a 0..100 scale (0 = none, 100 = maximum).
  bool bgAmbient;
  double bgBlur;

  /// The photo's OWN size (cropped, upright) in canvas units. It is fixed when
  /// the photo is added / re-cropped, and the canvas takes this size at that
  /// moment. The photo is never zoomed to follow the canvas afterwards, so a
  /// later canvas change shows as a mismatch (see [photoSizeMismatch]).
  /// 0 = unknown (project saved before this feature).
  double bgPhotoW, bgPhotoH;

  /// Placement of the sharp photo in Ambient Mode: offset of its centre from
  /// the canvas centre (canvas units), a size factor on [bgPhotoW] x [bgPhotoH]
  /// and a rotation in radians. Defaults = exactly centred, own size.
  double bgPhotoDx, bgPhotoDy, bgPhotoScale, bgPhotoRot;

  /// true when the photo background has a known own size that differs from the
  /// canvas. Ambient Mode is then switched on automatically and cannot be
  /// switched off until the sizes match again.
  bool get photoSizeMismatch {
    if (bgKind != kBgPhoto || bgRef == null || bgPhotoW <= 0 || bgPhotoH <= 0) return false;
    return (cw - bgPhotoW).abs() > 0.5 || (ch - bgPhotoH).abs() > 0.5;
  }

  /// Puts the photo back to the centre at its own size (no rotation).
  void resetBgPlacement() {
    bgPhotoDx = bgPhotoDy = 0;
    bgPhotoScale = 1;
    bgPhotoRot = 0;
  }

  /// Everything about the photo's crop, Ambient Mode, own size, placement and
  /// the canvas size that goes with it, so an editor can put it back (Cancel).
  List<Object> bgCropState() => [
        bgCropL, bgCropT, bgCropR, bgCropB, bgFlipH, bgFlipV, bgTurns, bgAmbient, bgBlur, //
        bgPhotoW, bgPhotoH, bgPhotoDx, bgPhotoDy, bgPhotoScale, bgPhotoRot, cw, ch,
        bgAdjust ?? const <String, dynamic>{},
      ];

  void restoreBgCrop(List<Object> s) {
    bgCropL = s[0] as double;
    bgCropT = s[1] as double;
    bgCropR = s[2] as double;
    bgCropB = s[3] as double;
    bgFlipH = s[4] as bool;
    bgFlipV = s[5] as bool;
    bgTurns = s[6] as int;
    bgAmbient = s[7] as bool;
    bgBlur = s[8] as double;
    if (s.length >= 17) {
      bgPhotoW = s[9] as double;
      bgPhotoH = s[10] as double;
      bgPhotoDx = s[11] as double;
      bgPhotoDy = s[12] as double;
      bgPhotoScale = s[13] as double;
      bgPhotoRot = s[14] as double;
      cw = s[15] as double;
      ch = s[16] as double;
    }
    if (s.length >= 18) {
      final a = s[17] as Map<String, dynamic>;
      bgAdjust = a.isEmpty ? null : a;
    }
  }

  void resetBgCrop() {
    bgCropL = bgCropT = bgCropR = bgCropB = 0;
    bgFlipH = bgFlipV = false;
    bgTurns = 0;
    resetBgPlacement();
  }

  /// Noise effect of the whole background (see `NoiseSpec`), or null = none.
  /// Plain JSON, so Undo / Redo, Templates and old projects need no special code.
  Map<String, dynamic>? bgNoise;

  /// Filter values of the photo background (`AdjustParams` JSON), or null =
  /// none. They belong to the picture: a new photo starts without them.
  Map<String, dynamic>? bgAdjust;

  List<EditorElement> elements; // index 0 = bottom layer
  DateTime updated;

  /// When the project was first made.
  DateTime created;

  /// Saved (bookmarked) by the user: exempt from the unsaved-projects limit.
  bool saved;

  bool get isTransparentBg => bgKind == kBgTransparent;

  /// An untouched transparent canvas: no layer (an empty drawing layer does
  /// not count), no background colour / picture / noise. Such a project is not
  /// kept in Project History.
  bool get isBlank =>
      bgKind == kBgTransparent &&
      bgNoise == null &&
      elements.every((e) {
        if (e.type != ElementType.draw) return false;
        final d = e.ext['draw'];
        final strokes = d is Map ? d['strokes'] : null;
        return strokes is! List || strokes.isEmpty;
      });

  Map<String, dynamic> toJson() => {
        'id': id,
        'name': name,
        'cw': cw,
        'ch': ch,
        'bg': bg,
        'bgKind': bgKind,
        'bgRef': bgRef,
        if (bgGradient != null) 'bgGradient': bgGradient!.toJson(),
        'bgCropL': bgCropL,
        'bgCropT': bgCropT,
        'bgCropR': bgCropR,
        'bgCropB': bgCropB,
        'bgFlipH': bgFlipH,
        'bgFlipV': bgFlipV,
        'bgTurns': bgTurns,
        'bgStretch': bgStretch,
        'bgAmbient': bgAmbient,
        'bgBlur': bgBlur,
        'bgPhotoW': bgPhotoW,
        'bgPhotoH': bgPhotoH,
        'bgPhotoDx': bgPhotoDx,
        'bgPhotoDy': bgPhotoDy,
        'bgPhotoScale': bgPhotoScale,
        'bgPhotoRot': bgPhotoRot,
        if (bgNoise != null) 'bgNoise': bgNoise,
        if (bgAdjust != null) 'bgAdjust': bgAdjust,
        'updated': updated.toIso8601String(),
        'created': created.toIso8601String(),
        'saved': saved,
        'elements': elements.map((e) => e.toJson()).toList(),
      };

  factory Project.fromJson(Map<String, dynamic> j) => Project(
        id: j['id'] as String,
        name: modernizeLegacyName(j['name'] as String),
        cw: (j['cw'] as num).toDouble(),
        ch: (j['ch'] as num).toDouble(),
        bg: (j['bg'] as num?)?.toInt() ?? 0xFFFFFFFF,
        bgKind: (j['bgKind'] as String?) ?? kBgColor,
        bgRef: j['bgRef'] as String?,
        bgGradient: j['bgGradient'] == null
            ? null
            : GradientSpec.fromJson(Map<String, dynamic>.from(j['bgGradient'] as Map)),
        bgCropL: (j['bgCropL'] as num?)?.toDouble() ?? 0,
        bgCropT: (j['bgCropT'] as num?)?.toDouble() ?? 0,
        bgCropR: (j['bgCropR'] as num?)?.toDouble() ?? 0,
        bgCropB: (j['bgCropB'] as num?)?.toDouble() ?? 0,
        bgFlipH: (j['bgFlipH'] as bool?) ?? false,
        bgFlipV: (j['bgFlipV'] as bool?) ?? false,
        bgTurns: (j['bgTurns'] as num?)?.toInt() ?? 0,
        bgStretch: (j['bgStretch'] as bool?) ?? false,
        bgAmbient: (j['bgAmbient'] as bool?) ?? false,
        bgBlur: ((j['bgBlur'] as num?)?.toDouble() ?? kDefaultBgBlur).clamp(0.0, 100.0).toDouble(),
        bgPhotoW: (j['bgPhotoW'] as num?)?.toDouble() ?? 0,
        bgPhotoH: (j['bgPhotoH'] as num?)?.toDouble() ?? 0,
        bgPhotoDx: (j['bgPhotoDx'] as num?)?.toDouble() ?? 0,
        bgPhotoDy: (j['bgPhotoDy'] as num?)?.toDouble() ?? 0,
        bgPhotoScale: ((j['bgPhotoScale'] as num?)?.toDouble() ?? 1).clamp(0.01, kMaxLayerZoom).toDouble(),
        bgPhotoRot: (j['bgPhotoRot'] as num?)?.toDouble() ?? 0,
        bgNoise: j['bgNoise'] is Map ? Map<String, dynamic>.from(j['bgNoise'] as Map) : null,
        bgAdjust: j['bgAdjust'] is Map ? Map<String, dynamic>.from(j['bgAdjust'] as Map) : null,
        updated: DateTime.tryParse(j['updated'] as String? ?? '') ?? DateTime.now(),
        created: DateTime.tryParse(j['created'] as String? ?? ''),
        saved: (j['saved'] as bool?) ?? false,
        elements: ((j['elements'] as List?) ?? [])
            .map((e) => EditorElement.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}
