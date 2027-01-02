import '../../core/models/editor_element_model.dart';

/// Reflection of a layer, stored in `ext['reflection']`. The values stay saved
/// while the reflection is switched off.
class ReflectionData {
  ReflectionData({
    this.on = false,
    this.below = true,
    this.gap = 4,
    this.opacity = 0.5,
    this.length = 0.6,
    this.blur = 0,
  });

  static const String key = 'reflection';

  /// Drawn at all.
  bool on;

  /// true = under the layer, false = above it.
  bool below;

  /// Space between the layer and its reflection (layer units, may be negative).
  double gap;

  /// Strength at the layer's edge (0..1); it fades to 0 at the far end.
  double opacity;

  /// How much of the layer's height is reflected (0.1..1).
  double length;

  /// Softness of the reflection.
  double blur;

  factory ReflectionData.of(EditorElement e) {
    final m = e.ext[key];
    if (m is! Map) return ReflectionData();
    double d(String k, double def) => (m[k] as num?)?.toDouble() ?? def;
    return ReflectionData(
      on: (m['on'] as bool?) ?? false,
      below: (m['below'] as bool?) ?? true,
      gap: d('gap', 4),
      opacity: d('op', 0.5).clamp(0.0, 1.0).toDouble(),
      length: d('len', 0.6).clamp(0.1, 1.0).toDouble(),
      blur: d('blur', 0).clamp(0.0, 40.0).toDouble(),
    );
  }

  Map<String, dynamic> toMap() => {
        'on': on,
        'below': below,
        'gap': gap,
        'op': opacity,
        'len': length,
        'blur': blur,
      };

  /// The map is REPLACED (never edited in place) so Undo snapshots stay independent.
  void write(EditorElement e) => e.ext[key] = toMap();

  static void clear(EditorElement e) => e.ext.remove(key);
}
