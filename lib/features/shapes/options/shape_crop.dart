import 'dart:math' as math;
import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import '../../../app/theme/app_theme.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/image_service.dart';
import '../../../shared/crop/freeform_crop_page.dart';
import '../../../shared/gallery/gallery_picker.dart';
import '../../../shared/widgets/option_tile.dart';
import '../setup/shape_resize_geometry.dart' show rotateOffset;
import '../shape_renderer.dart';
import '../../../shared/icons/icons.dart';

/// Crop tool of a shape, with the same global freeform crop editor the rest of
/// the app uses:
///
/// 1. Shape crop: cut the shape itself (whatever it shows: colour, border,
///    picture) to any rectangle. Works on every shape right after Apply and can
///    be redone or reset later (the shape is never destroyed).
/// 2. Picture inside the shape: put a picture INSIDE the shape and crop / adjust
///    it exactly like a picture (PIP) layer.
///
/// The picture reuses the element's image fields (`file`, `imgW/H`, `cropL/T/R/B`,
/// `flipH/V`) plus `imgTurns`; the source file is never re-encoded. Drawing is in
/// `shape_renderer.dart` (clipped to the shape's outline).
class ShapeCrop extends PropertyDefinition {
  const ShapeCrop();

  @override
  String get toolId => 'crop';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final e = element;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        // ── Shape crop (always available) ──
        SizedBox(
          width: double.infinity,
          child: FilledButton.tonalIcon(
            onPressed: () => _openShapeCrop(context, host, e),
            icon: const AppIcon(AppIcons.crop),
            label: const Text('Shape Crop (8-point freeform)'),
          ),
        ),
        if (shapeIsCropped(e))
          Align(
            alignment: Alignment.centerRight,
            child: TextButton(
              onPressed: () {
                host.checkpoint();
                _setShapeCrop(e, 0, 0, 0, 0);
                host.changed();
              },
              child: const Text('Reset Shape Crop'),
            ),
          ),
        const Divider(height: 20),
        // ── Picture inside the shape ──
        ..._pictureSection(context, host, e),
      ],
    );
  }

  List<Widget> _pictureSection(BuildContext context, EditorHost host, EditorElement e) {
    if (e.file.isEmpty) {
      return [
        const OptionHint('Place an image inside the shape, then crop and adjust it'),
        SizedBox(
          width: double.infinity,
          child: FilledButton.tonalIcon(
            onPressed: () => _pickPicture(host, e),
            icon: const AppIcon(AppIcons.imagePlus),
            label: const Text('Add Image from Gallery'),
          ),
        ),
      ];
    }
    return [
      SizedBox(
        width: double.infinity,
        child: FilledButton.tonalIcon(
          onPressed: () => _openCrop(context, host, e),
          icon: const AppIcon(AppIcons.crop),
          label: const Text('Image Crop (8-point)'),
        ),
      ),
      Row(
        children: [
          IconButton(
            tooltip: 'Rotate 90°',
            icon: const AppIcon(AppIcons.rotateRight),
            onPressed: () {
              host.checkpoint();
              e.imgTurns = (e.imgTurns + 1) % 4;
              _coverBox(e); // the box stays; the picture is re-centred to fill it
              host.changed();
            },
          ),
          IconButton(
            tooltip: 'Flip Horizontal',
            icon: const AppIcon(AppIcons.flipH),
            onPressed: () {
              host.checkpoint();
              e.flipH = !e.flipH;
              host.changed();
            },
          ),
          IconButton(
            tooltip: 'Flip Vertical',
            icon: const AppIcon(AppIcons.flipV),
            onPressed: () {
              host.checkpoint();
              e.flipV = !e.flipV;
              host.changed();
            },
          ),
          const Spacer(),
          TextButton(
            onPressed: () {
              host.checkpoint();
              _coverBox(e);
              host.changed();
            },
            child: const Text('Reset Crop'),
          ),
        ],
      ),
      Row(
        children: [
          TextButton.icon(
            onPressed: () => _pickPicture(host, e),
            icon: const AppIcon(AppIcons.replace),
            label: const Text('Change Image'),
          ),
          const Spacer(),
          TextButton.icon(
            onPressed: () => _removePicture(host, e),
            icon: const AppIcon(AppIcons.trash),
            label: const Text('Remove Image'),
          ),
        ],
      ),
    ];
  }

  // ───────────────────────── helpers ─────────────────────────

  /// Width / height of the cropped part AS SHOWN (after the quarter turns).
  static double _shownRatio(EditorElement e) {
    final cw = e.imgW * (1 - e.cropL - e.cropR);
    final ch = e.imgH * (1 - e.cropT - e.cropB);
    if (cw <= 0 || ch <= 0) return e.w / e.h;
    return e.imgTurns.isOdd ? ch / cw : cw / ch;
  }

  /// Centre-crops the picture so it fills the shape's box (box size unchanged).
  static void _coverBox(EditorElement e) {
    final box = e.w / e.h;
    // crop fractions live in the SOURCE frame, so a turned picture needs the box ratio inverted
    final ratio = e.imgTurns.isOdd ? 1 / box : box;
    final ia = e.imgW / e.imgH;
    e.cropL = e.cropR = e.cropT = e.cropB = 0;
    if (ia > ratio) {
      final keep = ratio / ia;
      e.cropL = e.cropR = (1 - keep) / 2;
    } else {
      final keep = ia / ratio;
      e.cropT = e.cropB = (1 - keep) / 2;
    }
  }

  static EditorElement? _find(EditorHost host, String id) {
    for (final x in host.project.elements) {
      if (x.id == id) return x;
    }
    return null;
  }

  /// Gallery -> picture inside the shape (replaces a previous one).
  static Future<void> _pickPicture(EditorHost host, EditorElement target) async {
    final id = target.id;
    final picked = await pickGalleryImage();
    if (picked == null) return;
    final imported = await importImageFile(picked, host.assets);
    if (imported == null) return;
    final e = _find(host, id);
    if (e == null) return; // layer was deleted meanwhile
    host.checkpoint();
    e.file = imported.fileName;
    e.imgW = imported.width;
    e.imgH = imported.height;
    e.flipH = false;
    e.flipV = false;
    e.imgTurns = 0;
    _coverBox(e);
    host.changed();
    ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));
  }

  static void _removePicture(EditorHost host, EditorElement e) {
    host.checkpoint();
    e.file = '';
    e.imgW = 1;
    e.imgH = 1;
    e.cropL = e.cropR = e.cropT = e.cropB = 0;
    e.flipH = false;
    e.flipV = false;
    e.imgTurns = 0;
    host.changed();
    ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));
  }

  /// Global freeform crop editor, started with the box locked to the shape's
  /// ratio so the result fills the shape. Unlock it there for a free crop; the
  /// shape's box then follows the cropped picture's ratio (as for picture layers).
  static Future<void> _openCrop(BuildContext context, EditorHost host, EditorElement e) async {
    final path = '${host.assets}/${e.file}';
    final ui.Image? img = ImageStore.get(path) ?? await ImageStore.load(path);
    if (!context.mounted) return;
    if (img == null) {
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Could not load the image')));
      return;
    }
    final box = e.w / e.h;
    final r = await showFreeformCrop(
      context,
      image: img,
      cropL: e.cropL,
      cropT: e.cropT,
      cropR: e.cropR,
      cropB: e.cropB,
      flipH: e.flipH,
      flipV: e.flipV,
      lockRatio: e.imgTurns.isOdd ? 1 / box : box,
      theme: AppTheme.dark(),
    );
    if (r == null) return;
    host.checkpoint();
    e.cropL = r.left;
    e.cropT = r.top;
    e.cropR = r.right;
    e.cropB = r.bottom;
    e.flipH = r.flipH;
    e.flipV = r.flipV;
    e.imgTurns = (e.imgTurns + r.turns) % 4;
    final ratio = _shownRatio(e);
    if (ratio > 0) e.h = e.w / ratio; // box follows the cropped picture
    host.changed();
  }

  // ───────────────────────── Shape crop ─────────────────────────

  /// Sets the crop and keeps what stays visible exactly where it is on the
  /// canvas: x / y always mean the centre of the visible part. [turns] adds
  /// clockwise quarter turns to the whole shape (around the full box centre).
  static void _setShapeCrop(EditorElement e, double l, double t, double r, double b, {int turns = 0}) {
    // centre of the full box on the canvas (before anything changes)
    final full = rotateOffset(shapeCropOffset(e) * e.scale, e.rotation);
    final cx = e.x - full.dx, cy = e.y - full.dy;
    if (turns % 4 != 0) e.rotation += (turns % 4) * math.pi / 2;
    e.scL = l;
    e.scT = t;
    e.scR = r;
    e.scB = b;
    final now = rotateOffset(shapeCropOffset(e) * e.scale, e.rotation);
    e.x = cx + now.dx;
    e.y = cy + now.dy;
  }

  /// Draws the shape whole (no crop, no blur / shadow, upright) for the crop
  /// editor, at most [maxSide] pixels on the long side.
  static Future<ui.Image> _renderWhole(EditorElement src, String assetsDir, {double maxSide = 1400}) async {
    final e = EditorElement.fromJson(src.toJson())
      ..scL = 0
      ..scT = 0
      ..scR = 0
      ..scB = 0
      ..blur = 0
      ..shadowBlur = 0
      ..rotation = 0
      ..scale = 1;
    final k = math.min(1.0, maxSide / math.max(e.w, e.h));
    final pw = math.max(1, (e.w * k).round());
    final ph = math.max(1, (e.h * k).round());
    final rec = ui.PictureRecorder();
    final canvas = ui.Canvas(rec);
    canvas.scale(pw / e.w, ph / e.h);
    canvas.translate(e.w / 2, e.h / 2);
    paintShape(canvas, e, assetsDir: assetsDir);
    return rec.endRecording().toImage(pw, ph);
  }

  /// Opens the global freeform crop editor on the shape itself.
  static Future<void> _openShapeCrop(BuildContext context, EditorHost host, EditorElement e) async {
    final id = e.id;
    final img = await _renderWhole(e, host.assets);
    if (!context.mounted) return;
    final r = await showFreeformCrop(
      context,
      image: img,
      cropL: e.scL,
      cropT: e.scT,
      cropR: e.scR,
      cropB: e.scB,
      theme: AppTheme.dark(),
    );
    if (r == null) return;
    final t = _find(host, id);
    if (t == null) return; // layer was deleted meanwhile
    host.checkpoint();
    // Quarter turns made in the editor turn the shape itself, so what the user
    // saw is what they get (the crop fractions are in the shape's own frame).
    // Flips are not applied to shapes.
    _setShapeCrop(
      t,
      r.left.clamp(0.0, 0.98).toDouble(),
      r.top.clamp(0.0, 0.98).toDouble(),
      r.right.clamp(0.0, 0.98).toDouble(),
      r.bottom.clamp(0.0, 0.98).toDouble(),
      turns: r.turns,
    );
    host.changed();
  }
}
