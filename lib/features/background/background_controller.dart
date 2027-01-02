import '../../core/interfaces/editor_host.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../../core/utils/canvas_fit.dart';
import '../../core/utils/constants.dart';
import '../../core/utils/element_bounds.dart' show PositionAnchor;
import '../../shared/color/paint_value.dart';

/// Canvas-level operations (background fill, canvas size).
class BackgroundController {
  BackgroundController._();

  static void setCanvas(EditorHost host, double w, double h) {
    host.checkpoint();
    host.project.cw = w;
    host.project.ch = h;
    host.changed();
  }

  /// Image Size dialog > OK: new canvas size in ONE undo step.
  ///
  /// A photo background is never zoomed to the new canvas: it keeps its own
  /// size and ratio. When the canvas no longer matches the photo's size,
  /// Ambient Mode switches on by itself (the blurred copy fills the canvas and
  /// the photo can be moved / resized in front of it).
  static void setCanvasSize(EditorHost host, double w, double h) {
    final p = host.project;
    if (p.cw == w && p.ch == h) return;
    host.checkpoint();
    p.cw = w;
    p.ch = h;
    p.bgStretch = false;
    if (p.photoSizeMismatch) p.bgAmbient = true;
    host.changed();
  }

  /// Background > Crop works on EVERY background: a photo (any file type,
  /// PNG included), a solid colour, a gradient, a built-in design or the
  /// transparent background. A photo is cropped itself; every other background
  /// is cropped as the canvas (see `openBackgroundCrop`). So it is never off.
  static bool canCropBackground(Project p) => true;

  /// true when Background > Crop edits the photo itself (a photo background
  /// whose file is set); otherwise it crops the canvas.
  static bool cropsPhoto(Project p) => p.bgKind == kBgPhoto && p.bgRef != null;

  /// Solid colour. The colour picker already records the Undo step.
  static void setColor(EditorHost host, int argb) {
    final p = host.project;
    p.bg = argb;
    p.bgKind = kBgColor;
    p.bgRef = null;
  }

  /// Writes a colour / gradient / photo from the Color & Gradient editor into
  /// the project (no Undo step: the editor records it).
  static void applyPaint(Project p, PaintValue v) {
    if (v.photo != null) {
      if (p.bgRef != v.photo) {
        p.resetBgCrop(); // a different picture: old crop, placement and filter no longer fit
        p.bgAdjust = null;
      }
      p.bgKind = kBgPhoto;
      p.bgRef = v.photo;
      v.photoSettings?.writeTo(p);
    } else if (v.gradient != null) {
      p.bgKind = kBgGradient;
      p.bgGradient = v.gradient!.copy();
      p.bgRef = null;
    } else {
      p.bg = v.solid ?? p.bg;
      p.bgKind = kBgColor;
      p.bgRef = null;
    }
  }

  /// Removes the whole background (layers stay as they are).
  static void setTransparent(EditorHost host) {
    host.checkpoint();
    host.project.bgKind = kBgTransparent;
    host.project.bgRef = null;
    host.changed();
  }

  static void setDesign(EditorHost host, String designId) {
    host.checkpoint();
    host.project.bgKind = kBgDesign;
    host.project.bgRef = designId;
    host.changed();
  }

  /// [fileName] must already be copied into the project's assets folder.
  /// [settings] is the crop the user confirmed in the Freeform Crop editor
  /// (plus Ambient Mode and the photo's own size). The canvas takes the photo's
  /// own size, and the photo starts centred at that size. One undo step.
  static void setPhoto(EditorHost host, String fileName, PhotoSettings settings) {
    host.checkpoint();
    applyPhoto(host.project, fileName, settings);
    host.changed();
  }

  /// Puts a photo background into [p] (no Undo step, no notify). Also used for
  /// a brand-new project that starts from a photo. A new photo always starts at
  /// the centre in its own size.
  static void applyPhoto(Project p, String fileName, PhotoSettings settings) {
    if (p.bgRef != fileName) p.bgAdjust = null;
    p.bgKind = kBgPhoto;
    p.bgRef = fileName;
    settings.writeTo(p);
  }

  /// Background > Crop confirmed: the re-cropped photo has a new own size, and
  /// the canvas follows it (same rule as adding a freshly cropped photo).
  /// No Undo step, no notify: the caller records them.
  static void refitCanvasToPhoto(Project p, double pixelW, double pixelH) {
    final s = photoCanvasSize(pixelW, pixelH);
    final oldW = p.cw, oldH = p.ch;
    p.bgPhotoW = s.width;
    p.bgPhotoH = s.height;
    p.cw = s.width;
    p.ch = s.height;
    keepLayersInFrame(p, oldW, oldH); // layers keep their layout
    p.resetBgPlacement();
  }

  /// Ambient Mode on / off for the photo background (one undo step).
  ///
  /// It cannot be switched off while the canvas and the photo's own size
  /// differ ([canTurnAmbientOff]). Switching it off when they match puts the
  /// photo back to the centre.
  static void setAmbient(EditorHost host, bool on) {
    final p = host.project;
    if (p.bgAmbient == on) return;
    if (!on && !canTurnAmbientOff(p)) return;
    host.checkpoint();
    p.bgAmbient = on;
    if (!on) p.resetBgPlacement();
    host.changed();
  }

  /// false while the photo does not fit the canvas (Ambient Mode is forced on).
  static bool canTurnAmbientOff(Project p) => !p.photoSizeMismatch;

  /// Blur amount 0..100 of Ambient Mode. The caller records the undo step
  /// (once per drag / button tap); this only writes and repaints.
  static void setBlur(EditorHost host, double v) {
    host.project.bgBlur = v.clamp(0.0, 100.0).toDouble();
    host.changed();
  }

  /// Ambient Mode works on photo backgrounds only.
  static bool canUseAmbient(Project p) => p.bgKind == kBgPhoto && p.bgRef != null;

  // ---- Ambient Mode: the photo behaves like an overlay picture ----------

  /// The photo background can be moved / resized / rotated (Ambient Mode only).
  /// There is deliberately NO delete: the photo can only be replaced (From
  /// Gallery) or, with Ambient Mode, repositioned.
  static bool canEditPhoto(Project p) => bgPhotoEditable(p);

  /// Size factor of the photo (1 = its own size).
  static void setPhotoScale(EditorHost host, double v) {
    host.project.bgPhotoScale = v.clamp(0.01, kMaxLayerZoom).toDouble();
    host.changed();
  }

  /// Rotation in radians.
  static void setPhotoRotation(EditorHost host, double radians) {
    host.project.bgPhotoRot = radians;
    host.changed();
  }

  /// Aligns the photo's edge / centre to the canvas (the other axis stays).
  static void alignPhoto(EditorHost host, PositionAnchor a) {
    final p = host.project;
    final box = bgPhotoBox(p);
    if (box == null) return;
    final e = box.extent;
    host.checkpoint();
    switch (a) {
      case PositionAnchor.left:
        p.bgPhotoDx = -p.cw / 2 - e.left;
      case PositionAnchor.right:
        p.bgPhotoDx = p.cw / 2 - e.right;
      case PositionAnchor.hCenter:
        p.bgPhotoDx = 0;
      case PositionAnchor.top:
        p.bgPhotoDy = -p.ch / 2 - e.top;
      case PositionAnchor.bottom:
        p.bgPhotoDy = p.ch / 2 - e.bottom;
      case PositionAnchor.vCenter:
        p.bgPhotoDy = 0;
    }
    host.changed();
  }

  /// Back to the centre, own size, no rotation (one undo step).
  static void resetPhotoPlacement(EditorHost host) {
    final p = host.project;
    if (p.bgPhotoDx == 0 && p.bgPhotoDy == 0 && p.bgPhotoScale == 1 && p.bgPhotoRot == 0) return;
    host.checkpoint();
    p.resetBgPlacement();
    host.changed();
  }
}
