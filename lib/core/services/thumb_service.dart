import 'dart:io';
import 'dart:math' as math;
import '../models/project_model.dart';
import '../utils/constants.dart';
import 'background_render.dart' show TransparentPreview;
import 'image_service.dart';
import 'render_gate.dart';
import 'render_service.dart';
import 'storage_service.dart';

/// The one place that draws and checks preview pictures (`thumb.png`) of
/// projects AND templates, so both always look the same and are never wrong.
///
/// A preview is "current" when it is a readable PNG, has exactly the size the
/// design renders to (so it is never stretched / cut / of another canvas) and
/// is not older than the design file.
class ThumbService {
  ThumbService._();

  static const List<int> _pngSig = [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A];

  /// Pixel size of a PNG file read from its header only (null = not a PNG).
  static Future<({int w, int h})?> pngSize(String path) async {
    try {
      final f = File(path);
      if (!await f.exists()) return null;
      final raf = await f.open();
      try {
        final head = await raf.read(24);
        return pngSizeOf(head);
      } finally {
        await raf.close();
      }
    } catch (_) {
      return null;
    }
  }

  /// Same as [pngSize] for bytes that are already in memory.
  static ({int w, int h})? pngSizeOf(List<int> head) {
    if (head.length < 24) return null;
    for (var i = 0; i < 8; i++) {
      if (head[i] != _pngSig[i]) return null;
    }
    int be(int o) => (head[o] << 24) | (head[o + 1] << 16) | (head[o + 2] << 8) | head[o + 3];
    final w = be(16), h = be(20);
    if (w <= 0 || h <= 0) return null;
    return (w: w, h: h);
  }

  /// The size a project's preview is drawn at.
  static ({int w, int h}) expectedSize(Project p) {
    final ps = kThumbSide / math.max(p.cw, p.ch);
    return (w: (p.cw * ps).round(), h: (p.ch * ps).round());
  }

  /// True when `<dir>/thumb.png` can be shown as it is.
  static Future<bool> isCurrent(String dir) async {
    try {
      final thumb = File('$dir/thumb.png');
      final json = File('$dir/project.json');
      if (!await thumb.exists() || !await json.exists()) return false;
      final size = await pngSize(thumb.path);
      if (size == null) return false;
      final p = await StorageService.readProject(dir);
      final want = expectedSize(p);
      if ((size.w - want.w).abs() > 1 || (size.h - want.h).abs() > 1) return false;
      return !(await thumb.lastModified()).isBefore(await json.lastModified());
    } catch (_) {
      return false;
    }
  }

  /// Draws the preview of the design in [dir] and writes it (never half-written).
  /// Returns false when it could not be drawn.
  static Future<bool> regenerate(String dir) => RenderGate.run(() => _regenerateLocked(dir));

  static Future<bool> _regenerateLocked(String dir) async {
    try {
      final p = await StorageService.readProject(dir);
      final assets = '$dir/assets';
      // Pictures that were not in memory are released again afterwards.
      final paths = referencedImagePaths(p, assets);
      final loaded = {for (final x in paths) if (ImageStore.get(x) != null) x};
      try {
        final ps = kThumbSide / math.max(p.cw, p.ch);
        final bytes = await () async {
          final img = await renderProjectLocked(p, assets, ps, transparentPreview: TransparentPreview.defaultPreview);
          try {
            return await encodePng(img);
          } finally {
            img.dispose();
          }
        }()
            .timeout(const Duration(seconds: 30));
        await StorageService.writeThumb(dir, bytes);
        return true;
      } finally {
        for (final x in paths) {
          if (!loaded.contains(x)) ImageStore.evict(x);
        }
      }
    } catch (_) {
      return false;
    }
  }

  /// Draws the preview only when the current one is missing, damaged, of the
  /// wrong size or older than the design. Returns true when one was written.
  static Future<bool> ensure(String dir) async {
    if (await isCurrent(dir)) return false;
    return regenerate(dir);
  }
}
