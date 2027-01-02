import 'dart:io';
import 'dart:ui' show Size;
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../../core/utils/id_generator.dart';
import 'mask_brush.dart';
import 'mask_data.dart';
import 'mask_geometry.dart';
import 'mask_session.dart';

/// All Mask operations on a layer. Every one is ONE Undo step and only changes
/// `ext['mask']` of the layer (plus a new mask picture in the assets folder);
/// the layer's own picture is never modified.
class MaskController {
  MaskController._();

  static EditorElement? _find(EditorHost host, String id) {
    for (final e in host.project.elements) {
      if (e.id == id) return e;
    }
    return null;
  }

  static void _trimCache(EditorHost host) =>
      ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));

  /// The layer can be painted on (not user-locked, mask switched on).
  static bool canPaint(EditorElement e) => !e.locked && (MaskData.of(e)?.on ?? true);

  /// A new stroke with the current brush settings for layer [e].
  static MaskStroke newStroke(EditorElement e) {
    final hide = MaskBrushSettings.hideMode;
    final inverted = MaskData.of(e)?.inv ?? false;
    return MaskStroke(
      d: MaskBrushSettings.size / (e.scale == 0 ? 1 : e.scale),
      hardness: MaskBrushSettings.hardness,
      feather: MaskBrushSettings.feather,
      opacity: MaskBrushSettings.opacity,
      // The mask is stored un-inverted: with Invert on, hiding adds white.
      reveal: inverted ? hide : !hide,
    );
  }

  // ───────────────────────── Paint / Erase ─────────────────────────

  /// Bakes the pending strokes of layer [id] into a NEW mask picture (the old
  /// one stays on disk for Undo). Safe to call repeatedly: one bake runs at a
  /// time and strokes drawn meanwhile are picked up afterwards.
  static Future<void> flush(EditorHost host, String id) async {
    final s = MaskSessions.peek(id);
    if (s == null || s.baking || s.pending.isEmpty) return;
    s.baking = true;
    try {
      while (s.pending.isNotEmpty) {
        final batch = List<MaskStroke>.from(s.pending);
        final before = _find(host, id);
        if (before == null) {
          s.pending.clear();
          break;
        }
        final data = MaskData.of(before) ?? MaskData();
        final box = maskBox(before);
        final fromFile = data.file;

        var base = fromFile.isEmpty ? null : ImageStore.get('${host.assets}/$fromFile');
        if (fromFile.isNotEmpty && base == null) {
          base = await ImageStore.load('${host.assets}/$fromFile');
          if (base == null) {
            s.pending.clear();
            break;
          }
        }
        final Size px = base != null ? Size(base.width.toDouble(), base.height.toDouble()) : maskPixelSize(box);
        final out = await bakeMask(base: base, baseValue: data.base, strokes: batch, box: box, pixels: px);

        final name = '${uid()}.png';
        await Directory(host.assets).create(recursive: true);
        await writePngImage(out, '${host.assets}/$name');
        ImageStore.put('${host.assets}/$name', out);

        final cur = _find(host, id);
        if (cur == null || (MaskData.of(cur)?.file ?? '') != fromFile) {
          // Undo / Reset happened while baking: these strokes are void.
          s.pending.removeRange(0, batch.length);
          continue;
        }
        host.checkpoint();
        final nd = MaskData.of(cur) ?? MaskData();
        nd
          ..file = name
          ..w = out.width
          ..h = out.height
          ..writeTo(cur);
        s.pending.removeRange(0, batch.length);
        host.changed();
        _trimCache(host);
      }
    } catch (_) {
      s.pending.clear();
      host.changed();
    } finally {
      s.baking = false;
      MaskSessions.cleanup(id);
    }
  }

  // ───────────────────────── Black / White / Invert / On / Reset ─────────────────────────

  static void _drop(String id) => MaskSessions.peek(id)?.pending.clear();

  /// Black Mask (white == false): the whole layer is hidden.
  /// White Mask (white == true): the whole layer is revealed.
  static void fill(EditorHost host, EditorElement e, {required bool white}) {
    host.checkpoint();
    _drop(e.id);
    final d = MaskData.of(e) ?? MaskData();
    d
      ..on = true
      ..inv = false
      ..file = ''
      ..w = 0
      ..h = 0
      ..base = white ? 1 : 0
      ..writeTo(e);
    host.changed();
    _trimCache(host);
  }

  /// Invert Mask: hidden and revealed areas swap (nothing is re-painted, so
  /// inverting twice gives back exactly the same mask).
  static void toggleInvert(EditorHost host, EditorElement e) {
    host.checkpoint();
    final d = MaskData.of(e) ?? MaskData();
    d
      ..inv = !d.inv
      ..writeTo(e);
    host.changed();
  }

  /// Enable / Disable Mask: off = the layer is drawn as if it had no mask (the
  /// mask itself is kept).
  static void toggleEnabled(EditorHost host, EditorElement e) {
    host.checkpoint();
    final d = MaskData.of(e) ?? MaskData();
    d
      ..on = !d.on
      ..writeTo(e);
    host.changed();
  }

  /// Reset Mask: removes every mask change of the layer (fully revealed again).
  static void reset(EditorHost host, EditorElement e) {
    if (MaskData.of(e) == null) return;
    host.checkpoint();
    _drop(e.id);
    MaskData.clear(e);
    host.changed();
    _trimCache(host);
  }
}
