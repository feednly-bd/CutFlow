import '../../core/models/gradient_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/canvas_fit.dart';
import '../../core/utils/constants.dart';

/// Crop + Ambient Mode of a photo background. One object so the single
/// Upload -> Freeform Crop -> Confirm flow and every Background option that
/// shows a photo (Color/Gradient/Image editor, Ambient tool) read and write the
/// same thing.
class PhotoSettings {
  const PhotoSettings({
    this.cropL = 0,
    this.cropT = 0,
    this.cropR = 0,
    this.cropB = 0,
    this.flipH = false,
    this.flipV = false,
    this.turns = 0,
    this.ambient = false,
    this.blur = kDefaultBgBlur,
    this.photoW = 0,
    this.photoH = 0,
    this.dx = 0,
    this.dy = 0,
    this.scale = 1,
    this.rot = 0,
    this.fitCanvas = false,
  });

  /// Fractions CUT OFF each side of the source picture, flips, quarter turns.
  final double cropL, cropT, cropR, cropB;
  final bool flipH, flipV;
  final int turns;

  /// Ambient Mode on/off and its Blur amount (0..100).
  final bool ambient;
  final double blur;

  /// The photo's own (cropped, upright) size in canvas units; 0 = unknown.
  final double photoW, photoH;

  /// Placement of the sharp photo in Ambient Mode (see `Project.bgPhotoDx` ...).
  final double dx, dy, scale, rot;

  /// true for a photo that was just picked / cropped: the canvas then takes the
  /// photo's own size. false = the settings only mirror what the project has.
  final bool fitCanvas;

  factory PhotoSettings.fromProject(Project p) => PhotoSettings(
        cropL: p.bgCropL,
        cropT: p.bgCropT,
        cropR: p.bgCropR,
        cropB: p.bgCropB,
        flipH: p.bgFlipH,
        flipV: p.bgFlipV,
        turns: p.bgTurns,
        ambient: p.bgAmbient,
        blur: p.bgBlur,
        photoW: p.bgPhotoW,
        photoH: p.bgPhotoH,
        dx: p.bgPhotoDx,
        dy: p.bgPhotoDy,
        scale: p.bgPhotoScale,
        rot: p.bgPhotoRot,
      );

  PhotoSettings copyWith({bool? ambient, double? blur}) => PhotoSettings(
        cropL: cropL,
        cropT: cropT,
        cropR: cropR,
        cropB: cropB,
        flipH: flipH,
        flipV: flipV,
        turns: turns,
        ambient: ambient ?? this.ambient,
        blur: blur ?? this.blur,
        photoW: photoW,
        photoH: photoH,
        dx: dx,
        dy: dy,
        scale: scale,
        rot: rot,
        fitCanvas: fitCanvas,
      );

  /// Writes every field into [p]. A freshly picked photo ([fitCanvas]) also sets
  /// the canvas to the photo's own size. Whenever the canvas and the photo's own
  /// size differ afterwards, Ambient Mode is switched on.
  void writeTo(Project p) {
    p.bgCropL = cropL;
    p.bgCropT = cropT;
    p.bgCropR = cropR;
    p.bgCropB = cropB;
    p.bgFlipH = flipH;
    p.bgFlipV = flipV;
    p.bgTurns = turns % 4;
    p.bgAmbient = ambient;
    p.bgBlur = blur.clamp(0.0, 100.0).toDouble();
    p.bgPhotoW = photoW;
    p.bgPhotoH = photoH;
    p.bgPhotoDx = dx;
    p.bgPhotoDy = dy;
    p.bgPhotoScale = scale.clamp(0.01, kMaxLayerZoom).toDouble();
    p.bgPhotoRot = rot;
    p.bgStretch = false; // the photo is never stretched to the canvas
    if (fitCanvas && photoW > 0 && photoH > 0) {
      final oldW = p.cw, oldH = p.ch;
      p.cw = photoW;
      p.ch = photoH;
      // The layers keep their layout in the new canvas (see keepLayersInFrame).
      keepLayersInFrame(p, oldW, oldH);
    }
    if (p.photoSizeMismatch) p.bgAmbient = true;
  }
}

/// What a colour / gradient editor produces: one of a solid ARGB colour, a
/// gradient, or (canvas background only) a photo asset.
class PaintValue {
  const PaintValue.solid(int this.solid)
      : gradient = null,
        photo = null,
        photoSettings = null;
  const PaintValue.gradient(GradientSpec this.gradient)
      : solid = null,
        photo = null,
        photoSettings = null;

  /// [settings] = crop / Ambient Mode that go with the photo; null keeps what
  /// the project already has.
  const PaintValue.photo(String this.photo, {PhotoSettings? settings})
      : solid = null,
        gradient = null,
        photoSettings = settings;

  final int? solid;
  final GradientSpec? gradient;
  final String? photo;
  final PhotoSettings? photoSettings;

  bool get isGradient => gradient != null;
  bool get isPhoto => photo != null;
}
