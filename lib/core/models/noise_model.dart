/// Noise effect settings of ONE layer or of the canvas background.
///
/// There is ONE kind of noise: coloured grain (the former "Color" type). The
/// old Fine / Film / Coarse / Speckle types and the Opacity slider are gone;
/// the grain strength is controlled by Intensity only. Old projects that still
/// carry a `type` or `opacity` key load fine - those keys are simply ignored
/// (their noise is drawn as coloured grain).
///
/// Stored as a small JSON map: a layer keeps it in `EditorElement.ext['noise']`,
/// the background in `Project.bgNoise`. Because it is plain JSON, Undo / Redo,
/// Duplicate, auto-save, Templates and Export keep it without extra code, and
/// old projects (no `noise` key) load unchanged. Every layer has its OWN copy,
/// so changing one layer never touches another one or the background.
///
/// The values stay saved while the effect is switched off.
class NoiseSpec {
  NoiseSpec({
    this.on = false,
    this.intensity = kDefaultNoiseIntensity,
    this.seed = 0,
  });

  /// Key inside `EditorElement.ext`.
  static const String key = 'noise';

  /// Drawn at all.
  bool on;

  /// 0..100. How strong each grain is (contrast of the noise).
  double intensity;

  /// Moves the grain pattern, so two layers with the same settings need not
  /// show the very same grain ("Shuffle" button).
  int seed;

  /// Intensity as a gain on the grain's own alpha (0..2).
  double get gain => intensity.clamp(0.0, 100.0).toDouble() / 100 * 2;

  /// How visible the whole noise layer is (fixed; there is no Opacity slider).
  double get alpha => kNoiseOpacity;

  /// true when drawing it would change anything.
  bool get active => on && intensity > 0;

  NoiseSpec copy() => NoiseSpec(on: on, intensity: intensity, seed: seed);

  /// The saved map -> settings, or null when [raw] holds none.
  static NoiseSpec? fromMap(Object? raw) {
    if (raw is! Map) return null;
    return NoiseSpec(
      on: raw['on'] as bool? ?? false,
      intensity: ((raw['intensity'] as num?)?.toDouble() ?? kDefaultNoiseIntensity).clamp(0.0, 100.0).toDouble(),
      seed: (raw['seed'] as num?)?.toInt() ?? 0,
    );
  }

  Map<String, dynamic> toMap() => {
        'on': on,
        'intensity': intensity,
        'seed': seed,
      };
}

const double kDefaultNoiseIntensity = 35;

/// Fixed visibility of the noise layer (the old default Opacity of 70%).
const double kNoiseOpacity = 0.7;
