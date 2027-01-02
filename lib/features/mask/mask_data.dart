import '../../core/models/editor_element_model.dart';

/// The Mask of ONE layer, stored inside `EditorElement.ext['mask']`.
///
/// Non-destructive: the layer's own picture / text / shape is never changed;
/// the mask only decides, pixel by pixel, how visible it is.
///
/// The painted mask is a PNG in the project's assets folder whose ALPHA is the
/// "white" amount (255 = revealed / white, 0 = hidden / black). A mask that was
/// never painted has no file: it is uniformly white or black ([base]).
///
/// Everything in `ext['mask']` is JSON, so Undo / Redo, Duplicate, auto-save,
/// Save and Re-open keep it automatically.
class MaskData {
  MaskData({this.on = true, this.inv = false, this.file = '', this.base = 1, this.w = 0, this.h = 0});

  /// Key inside `EditorElement.ext`.
  static const String key = 'mask';

  /// Mask is switched on (false = the layer is drawn without it).
  bool on;

  /// Hide / reveal are swapped when drawing (non-destructive Invert).
  bool inv;

  /// Painted mask picture (file name in the assets folder), '' = none.
  String file;

  /// Uniform value used when [file] is empty: 1 = white (all revealed),
  /// 0 = black (all hidden).
  double base;

  /// Pixel size of the mask picture (0 when there is none).
  int w, h;

  /// true while this mask changes nothing at all (so it is not saved).
  bool get isNeutral => on && !inv && file.isEmpty && base >= 1;

  /// true when the mask has real content (painted, black or inverted).
  bool get hasContent => file.isNotEmpty || base < 1 || inv;

  /// Mask of [e], or null when the layer has none.
  static MaskData? of(EditorElement e) {
    final m = e.ext[key];
    if (m is! Map) return null;
    return MaskData.fromJson(Map<String, dynamic>.from(m));
  }

  factory MaskData.fromJson(Map<String, dynamic> j) => MaskData(
        on: (j['on'] as bool?) ?? true,
        inv: (j['inv'] as bool?) ?? false,
        file: (j['file'] as String?) ?? '',
        base: ((j['base'] as num?)?.toDouble() ?? 1).clamp(0.0, 1.0).toDouble(),
        w: (j['w'] as num?)?.toInt() ?? 0,
        h: (j['h'] as num?)?.toInt() ?? 0,
      );

  Map<String, dynamic> toJson() => {
        'on': on,
        'inv': inv,
        'file': file,
        'base': base,
        'w': w,
        'h': h,
      };

  /// Saves this mask on [e] (a neutral mask is removed, so layers without a
  /// mask stay byte-for-byte the same in the project file).
  void writeTo(EditorElement e) {
    if (isNeutral) {
      e.ext.remove(key);
    } else {
      e.ext[key] = toJson();
    }
  }

  /// Removes the mask of [e].
  static void clear(EditorElement e) => e.ext.remove(key);

  MaskData copy() => MaskData(on: on, inv: inv, file: file, base: base, w: w, h: h);
}
