import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import '../../core/services/image_service.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../color/paint_value.dart';
import '../gallery/gallery_picker.dart';
import 'freeform_crop_page.dart';

/// A photo the user picked for a BACKGROUND and confirmed in the crop editor.
/// Nothing is stored in a project until the caller commits it.
class BackgroundPhotoPick {
  const BackgroundPhotoPick({required this.srcPath, required this.imageWidth, required this.imageHeight, required this.settings});

  /// Gallery file (not yet copied into any project).
  final String srcPath;
  final int imageWidth, imageHeight;

  /// The confirmed crop (+ Ambient Mode carried over from the project).
  final PhotoSettings settings;

  /// Size in pixels of the picture after the crop and turns (flips do not
  /// change it).
  ui.Size get croppedPixels => croppedPixelSize(imageWidth, imageHeight, settings);

  /// Width / height of the picture after the crop, flips and turns.
  double get croppedAspect {
    final s = croppedPixels;
    return s.height <= 0 ? 1 : s.width / s.height;
  }
}

/// Pixel size of an [imageWidth] x [imageHeight] picture cut by [s] and turned.
ui.Size croppedPixelSize(int imageWidth, int imageHeight, PhotoSettings s) {
  var w = imageWidth * (1 - s.cropL - s.cropR);
  var h = imageHeight * (1 - s.cropT - s.cropB);
  if (s.turns.isOdd) {
    final t = w;
    w = h;
    h = t;
  }
  return ui.Size(w, h);
}

/// Auto Crop: the centred part of an [imageW] x [imageH] picture that has the
/// same shape as a [canvasW] x [canvasH] canvas (like "cover"), as fractions
/// CUT OFF each side of the picture.
({double l, double t, double r, double b}) autoCropForCanvas(int imageW, int imageH, double canvasW, double canvasH) {
  if (imageW <= 0 || imageH <= 0 || canvasW <= 0 || canvasH <= 0) return (l: 0, t: 0, r: 0, b: 0);
  final imgAspect = imageW / imageH;
  final target = canvasW / canvasH;
  if (imgAspect > target) {
    final cut = (1 - target / imgAspect) / 2; // too wide: trim left and right
    return (l: cut, t: 0, r: cut, b: 0);
  }
  final cut = (1 - imgAspect / target) / 2; // too tall: trim top and bottom
  return (l: 0, t: cut, r: 0, b: cut);
}

/// THE ONLY Upload flow for a background photo. Every place that lets the user
/// upload a background picture (new project from photo, Background > From
/// Gallery, the Image mode of the Color / Gradient editor) calls this and
/// nothing else:
///
///   1. pick from the gallery,
///   2. go straight to the global Freeform Crop editor (never set directly),
///   3. the (√) confirm button accepts the crop OR the untouched original,
///      back / ✕ cancels and nothing is set.
///
/// Without [canvas] (a new project from a photo) the returned settings carry
/// the photo's own size ([PhotoSettings.photoW] / `photoH`) and
/// `fitCanvas: true`: whoever commits the pick makes the canvas the size of
/// the photo.
///
/// With [canvas] (the size of the canvas that is being edited) the photo is
/// Auto Cropped to the canvas's width / height the moment it is uploaded and
/// shown in a Preview (the crop editor, box locked to the canvas shape). It
/// is NOT set on the canvas until the user taps Done; back / ✕ cancels. The
/// canvas keeps its size (`fitCanvas: false`).
///
/// [keep] carries the current Ambient Mode / Blur over to the new picture.
/// [theme] is the host app's dark theme for the crop editor (this file must
/// not import `app/`). Returns null when the user cancelled at any step.
Future<BackgroundPhotoPick?> pickBackgroundPhoto(
  BuildContext context, {
  PhotoSettings keep = const PhotoSettings(),
  ThemeData? theme,
  ui.Size? canvas,
}) async {
  final path = await pickGalleryImage();
  if (path == null || !context.mounted) return null;
  final ui.Image? img = await ImageStore.load(path);
  if (img == null || !context.mounted) return null;
  final cv = (canvas != null && canvas.width > 0 && canvas.height > 0) ? canvas : null;
  final withCanvas = cv != null;
  final auto = cv == null ? null : autoCropForCanvas(img.width, img.height, cv.width, cv.height);
  final r = await showFreeformCrop(
    context,
    image: img,
    theme: theme,
    cropL: auto?.l ?? 0,
    cropT: auto?.t ?? 0,
    cropR: auto?.r ?? 0,
    cropB: auto?.b ?? 0,
    lockRatio: cv == null ? null : cv.width / cv.height,
    confirmLabel: withCanvas ? 'Done' : null,
    title: withCanvas ? 'Preview' : null,
  );
  BackgroundPhotoPick? pick;
  if (r != null && cv != null) {
    final crop = PhotoSettings(
      cropL: r.left,
      cropT: r.top,
      cropR: r.right,
      cropB: r.bottom,
      flipH: r.flipH,
      flipV: r.flipV,
      turns: r.turns % 4,
    );
    final px = croppedPixelSize(img.width, img.height, crop);
    // Same shape as the canvas (the Auto Crop kept as it is): the photo's own
    // size IS the canvas size. If the user changed the shape in the Preview,
    // the photo keeps its own size and the existing size-mismatch rules
    // (Ambient Mode) apply.
    final canvasAspect = cv.width / cv.height;
    final sameShape = px.height > 0 && (px.width / px.height / canvasAspect - 1).abs() < 0.002;
    final size = sameShape ? cv : photoCanvasSize(px.width, px.height);
    pick = BackgroundPhotoPick(
      srcPath: path,
      imageWidth: img.width,
      imageHeight: img.height,
      settings: PhotoSettings(
        cropL: crop.cropL,
        cropT: crop.cropT,
        cropR: crop.cropR,
        cropB: crop.cropB,
        flipH: crop.flipH,
        flipV: crop.flipV,
        turns: crop.turns,
        ambient: keep.ambient,
        blur: keep.blur,
        photoW: size.width,
        photoH: size.height,
      ),
    );
  } else if (r != null) {
    final crop = PhotoSettings(
      cropL: r.left,
      cropT: r.top,
      cropR: r.right,
      cropB: r.bottom,
      flipH: r.flipH,
      flipV: r.flipV,
      turns: r.turns % 4,
    );
    final px = croppedPixelSize(img.width, img.height, crop);
    final size = photoCanvasSize(px.width, px.height);
    pick = BackgroundPhotoPick(
      srcPath: path,
      imageWidth: img.width,
      imageHeight: img.height,
      settings: PhotoSettings(
        cropL: crop.cropL,
        cropT: crop.cropT,
        cropR: crop.cropR,
        cropB: crop.cropB,
        flipH: crop.flipH,
        flipV: crop.flipV,
        turns: crop.turns,
        ambient: keep.ambient,
        blur: keep.blur,
        photoW: size.width,
        photoH: size.height,
        fitCanvas: true,
      ),
    );
  }
  ImageStore.evict(path); // the project keeps its own copy (see [importBackgroundPick])
  return pick;
}

/// Copies a confirmed pick into the project's [assetsDir]; returns the file name.
Future<String?> importBackgroundPick(BackgroundPhotoPick pick, String assetsDir) async =>
    (await importImageFile(pick.srcPath, assetsDir))?.fileName;

/// Canvas size for [pick]: the photo's own (cropped) size. A new project that
/// starts from a photo uses it, and so does adding a photo to an open project.
ui.Size canvasSizeForPick(BackgroundPhotoPick pick) {
  final s = pick.settings;
  if (s.photoW > 0 && s.photoH > 0) return ui.Size(s.photoW, s.photoH);
  final c = pick.croppedPixels;
  return photoCanvasSize(c.width, c.height);
}
