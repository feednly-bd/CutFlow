import 'dart:math' as math;
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../../core/utils/id_generator.dart';
import 'erase_color_session.dart';
import 'erase_stroke.dart';
import '../../shared/crop/crop_fit.dart';
import '../../shared/gallery/gallery_picker.dart';

/// Image-specific operations.
class ImageController {
  ImageController._();

  /// Copies [srcPath] into the project and adds it as a centred layer.
  /// [fill] is the fraction of the canvas the image may cover.
  static Future<void> addImage(EditorHost host, String srcPath, {double fill = 0.8}) async {
    final imported = await importImageFile(srcPath, host.assets);
    if (imported == null) return;
    final project = host.project;
    final iw = imported.width.toDouble(), ih = imported.height.toDouble();
    final k = math.min(project.cw * fill / iw, project.ch * fill / ih);
    host.add(EditorElement(
      id: uid(),
      type: ElementType.image,
      name: 'Image',
      x: project.cw / 2,
      y: project.ch / 2,
      w: iw * k,
      h: ih * k,
      file: imported.fileName,
      imgW: imported.width,
      imgH: imported.height,
    ));
  }

  static EditorElement? _find(EditorHost host, String id) {
    for (final e in host.project.elements) {
      if (e.id == id) return e;
    }
    return null;
  }

  static void _trimCache(EditorHost host) =>
      ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));

  // ───────────────────────── Replace ─────────────────────────

  /// Opens the gallery and puts the chosen picture into [target]'s place.
  /// Position, size (box), rotation, scale, flip, opacity, blend, filters and
  /// stroke are untouched; the new picture is centre-cropped to fill the same box.
  static Future<void> replaceFromGallery(EditorHost host, EditorElement target) async {
    final id = target.id;
    final picked = await pickGalleryImage();
    if (picked == null) return;
    final imported = await importImageFile(picked, host.assets);
    if (imported == null) return;
    final e = _find(host, id);
    if (e == null) return; // layer was deleted meanwhile

    final ratio = e.w / e.h;
    host.checkpoint();
    EraserSessions.drop(id);
    ColorEraseSession.discard(id);
    e.file = imported.fileName;
    e.origFile = '';
    e.imgW = imported.width;
    e.imgH = imported.height;
    e.cropL = e.cropR = e.cropT = e.cropB = 0;
    cropToRatio(e, ratio); // fit the new picture to the existing box (h stays the same)
    host.changed();
    _trimCache(host);
  }

  // ───────────────────────── Eraser ─────────────────────────

  /// Bakes the pending eraser strokes of layer [id] into a new PNG (the
  /// original file is never modified). Safe to call repeatedly: only one bake
  /// runs at a time and strokes drawn meanwhile are picked up afterwards.
  static Future<void> flushErase(EditorHost host, String id) async {
    final s = EraserSessions.peek(id);
    if (s == null || s.baking || s.pending.isEmpty) return;
    s.baking = true;
    try {
      while (s.pending.isNotEmpty) {
        final batch = List<EraseStroke>.from(s.pending);
        final before = _find(host, id);
        if (before == null) {
          s.pending.clear();
          break;
        }
        final fromFile = before.file;
        final fromPath = '${host.assets}/$fromFile';
        final img = ImageStore.get(fromPath) ?? await ImageStore.load(fromPath);
        if (img == null) {
          s.pending.clear();
          break;
        }
        final out = await bakeErase(img, batch);
        final name = '${uid()}.png';
        final path = '${host.assets}/$name';
        await writePngImage(out, path);
        ImageStore.put(path, out);

        final cur = _find(host, id);
        if (cur == null || cur.file != fromFile) {
          // Undo / replace happened while baking: drop these strokes.
          s.pending.removeRange(0, batch.length);
          continue;
        }
        host.checkpoint();
        if (cur.origFile.isEmpty) cur.origFile = fromFile;
        cur.file = name;
        s.pending.removeRange(0, batch.length);
        host.changed();
        _trimCache(host);
      }
    } catch (_) {
      s.pending.clear();
      host.changed();
    } finally {
      s.baking = false;
      EraserSessions.cleanup(id);
    }
  }

  // ───────────────────────── Erase Color ─────────────────────────

  /// Selective Color Eraser "Remove": writes the previewed picture (the chosen
  /// colour made transparent, nothing else changed) as a new PNG and points
  /// ONLY this layer at it. Returns true when something was applied.
  static Future<bool> applyColorErase(EditorHost host, String id) async {
    final s = ColorEraseSession.peek(id);
    if (s == null || s.color == null) return false;
    await s.recompute();
    final img = s.takePreview();
    if (img == null) return false;
    try {
      final before = _find(host, id);
      if (before == null) return false;
      final fromFile = before.file;
      final name = '${uid()}.png';
      final path = '${host.assets}/$name';
      await writePngImage(img, path);
      ImageStore.put(path, img);
      final cur = _find(host, id);
      if (cur == null || cur.file != fromFile) return false;
      host.checkpoint();
      if (cur.origFile.isEmpty) cur.origFile = fromFile;
      cur.file = name;
      host.changed();
      _trimCache(host);
      s.reset();
      return true;
    } catch (_) {
      return false;
    }
  }

  /// Puts the picture back to the file that was first imported.
  static void restoreOriginal(EditorHost host, EditorElement e) {
    if (e.origFile.isEmpty) return;
    host.checkpoint();
    EraserSessions.drop(e.id);
    e.file = e.origFile;
    e.origFile = '';
    host.changed();
    preloadImages(host.project, host.assets).then((_) => host.changed());
  }
}
