import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';

/// A one-tap look: sets the colour adjustments of an image layer.
class FilterPreset {
  const FilterPreset(this.name, this.apply);
  final String name;
  final void Function(EditorElement e) apply;
}

/// iPhone-Photos-style Adjust values, copied exactly from CutFlow
/// (`AdjustParams.kt`): every value is on the same -100..100 scale
/// (0 = neutral), except Sharpness / Definition / Noise Reduction, which
/// are 0..100 and only go one way (the iPhone slider for them also
/// starts at 0). Vignette is -100..100.
///
/// [autoIntensity] is the strength of the Auto adjustment (0 = Auto off).
/// The values Auto computes are added on top of the manual values, so the
/// user can still change every option. Stored in `ext['adjust']`.
class AdjustParams {
  const AdjustParams({
    this.autoIntensity = 0,
    this.exposure = 0,
    this.brilliance = 0,
    this.highlights = 0,
    this.shadows = 0,
    this.contrast = 0,
    this.brightness = 0,
    this.blackPoint = 0,
    this.saturation = 0,
    this.vibrance = 0,
    this.warmth = 0,
    this.tint = 0,
    this.sharpness = 0,
    this.definition = 0,
    this.noiseReduction = 0,
    this.vignette = 0,
    this.autoExposure = 0,
    this.autoBrilliance = 0,
    this.autoHighlights = 0,
    this.autoShadows = 0,
    this.autoContrast = 0,
    this.autoBrightness = 0,
    this.autoBlackPoint = 0,
    this.autoSaturation = 0,
    this.autoVibrance = 0,
    this.autoWarmth = 0,
    this.autoTint = 0,
  });

  final double autoIntensity;
  final double exposure, brilliance, highlights, shadows, contrast;
  final double brightness, blackPoint, saturation, vibrance, warmth, tint;
  final double sharpness, definition, noiseReduction, vignette;

  /// What Auto worked out for this picture (the values it would set at
  /// 100 %). Stored with the project so preview and export never
  /// re-analyse: Auto is just "these values, scaled by [autoIntensity]".
  final double autoExposure, autoBrilliance, autoHighlights, autoShadows;
  final double autoContrast, autoBrightness, autoBlackPoint;
  final double autoSaturation, autoVibrance, autoWarmth, autoTint;

  /// The values really used: manual plus Auto scaled by its intensity.
  AdjustParams effective() {
    final k = (autoIntensity / 100).clamp(0.0, 1.0).toDouble();
    if (k <= 0) return this;
    double mix(double manual, double auto) =>
        (manual + auto * k).clamp(-100.0, 100.0).toDouble();
    return copyWith(
      exposure: mix(exposure, autoExposure),
      brilliance: mix(brilliance, autoBrilliance),
      highlights: mix(highlights, autoHighlights),
      shadows: mix(shadows, autoShadows),
      contrast: mix(contrast, autoContrast),
      brightness: mix(brightness, autoBrightness),
      blackPoint: mix(blackPoint, autoBlackPoint),
      saturation: mix(saturation, autoSaturation),
      vibrance: mix(vibrance, autoVibrance),
      warmth: mix(warmth, autoWarmth),
      tint: mix(tint, autoTint),
    );
  }

  /// Stores Auto's result and switches it on at full strength.
  AdjustParams withAuto(AdjustParams a, [double intensity = 100]) => copyWith(
        autoIntensity: intensity,
        autoExposure: a.exposure,
        autoBrilliance: a.brilliance,
        autoHighlights: a.highlights,
        autoShadows: a.shadows,
        autoContrast: a.contrast,
        autoBrightness: a.brightness,
        autoBlackPoint: a.blackPoint,
        autoSaturation: a.saturation,
        autoVibrance: a.vibrance,
        autoWarmth: a.warmth,
        autoTint: a.tint,
      );

  bool get hasAutoValues => [
        autoExposure,
        autoBrilliance,
        autoHighlights,
        autoShadows,
        autoContrast,
        autoBrightness,
        autoBlackPoint,
        autoSaturation,
        autoVibrance,
        autoWarmth,
        autoTint,
      ].any((v) => v.abs() >= 0.5);

  AdjustParams _clearAuto() => copyWith(
        autoIntensity: 0,
        autoExposure: 0,
        autoBrilliance: 0,
        autoHighlights: 0,
        autoShadows: 0,
        autoContrast: 0,
        autoBrightness: 0,
        autoBlackPoint: 0,
        autoSaturation: 0,
        autoVibrance: 0,
        autoWarmth: 0,
        autoTint: 0,
      );

  double valueOf(AdjustOption o) => switch (o) {
        AdjustOption.auto => autoIntensity,
        AdjustOption.exposure => exposure,
        AdjustOption.brilliance => brilliance,
        AdjustOption.highlights => highlights,
        AdjustOption.shadows => shadows,
        AdjustOption.contrast => contrast,
        AdjustOption.brightness => brightness,
        AdjustOption.blackPoint => blackPoint,
        AdjustOption.saturation => saturation,
        AdjustOption.vibrance => vibrance,
        AdjustOption.warmth => warmth,
        AdjustOption.tint => tint,
        AdjustOption.sharpness => sharpness,
        AdjustOption.definition => definition,
        AdjustOption.noiseReduction => noiseReduction,
        AdjustOption.vignette => vignette,
      };

  AdjustParams withValue(AdjustOption o, double v) {
    final x = v.clamp(o.min, o.max).toDouble();
    return switch (o) {
      AdjustOption.auto => copyWith(autoIntensity: x),
      AdjustOption.exposure => copyWith(exposure: x),
      AdjustOption.brilliance => copyWith(brilliance: x),
      AdjustOption.highlights => copyWith(highlights: x),
      AdjustOption.shadows => copyWith(shadows: x),
      AdjustOption.contrast => copyWith(contrast: x),
      AdjustOption.brightness => copyWith(brightness: x),
      AdjustOption.blackPoint => copyWith(blackPoint: x),
      AdjustOption.saturation => copyWith(saturation: x),
      AdjustOption.vibrance => copyWith(vibrance: x),
      AdjustOption.warmth => copyWith(warmth: x),
      AdjustOption.tint => copyWith(tint: x),
      AdjustOption.sharpness => copyWith(sharpness: x),
      AdjustOption.definition => copyWith(definition: x),
      AdjustOption.noiseReduction => copyWith(noiseReduction: x),
      AdjustOption.vignette => copyWith(vignette: x),
    };
  }

  AdjustParams reset(AdjustOption o) =>
      o == AdjustOption.auto ? _clearAuto() : withValue(o, 0);

  bool isChanged(AdjustOption o) => valueOf(o).abs() >= 0.5;

  bool get isDefault => AdjustOption.values.every((o) => !isChanged(o));

  /// True when there is nothing to render (no shader pass needed).
  bool get isNeutral {
    final e = effective();
    return AdjustOption.values
        .where((o) => o != AdjustOption.auto)
        .every((o) => e.valueOf(o).abs() < 0.5);
  }

  AdjustParams copyWith({
    double? autoIntensity,
    double? exposure,
    double? brilliance,
    double? highlights,
    double? shadows,
    double? contrast,
    double? brightness,
    double? blackPoint,
    double? saturation,
    double? vibrance,
    double? warmth,
    double? tint,
    double? sharpness,
    double? definition,
    double? noiseReduction,
    double? vignette,
    double? autoExposure,
    double? autoBrilliance,
    double? autoHighlights,
    double? autoShadows,
    double? autoContrast,
    double? autoBrightness,
    double? autoBlackPoint,
    double? autoSaturation,
    double? autoVibrance,
    double? autoWarmth,
    double? autoTint,
  }) =>
      AdjustParams(
        autoIntensity: autoIntensity ?? this.autoIntensity,
        exposure: exposure ?? this.exposure,
        brilliance: brilliance ?? this.brilliance,
        highlights: highlights ?? this.highlights,
        shadows: shadows ?? this.shadows,
        contrast: contrast ?? this.contrast,
        brightness: brightness ?? this.brightness,
        blackPoint: blackPoint ?? this.blackPoint,
        saturation: saturation ?? this.saturation,
        vibrance: vibrance ?? this.vibrance,
        warmth: warmth ?? this.warmth,
        tint: tint ?? this.tint,
        sharpness: sharpness ?? this.sharpness,
        definition: definition ?? this.definition,
        noiseReduction: noiseReduction ?? this.noiseReduction,
        vignette: vignette ?? this.vignette,
        autoExposure: autoExposure ?? this.autoExposure,
        autoBrilliance: autoBrilliance ?? this.autoBrilliance,
        autoHighlights: autoHighlights ?? this.autoHighlights,
        autoShadows: autoShadows ?? this.autoShadows,
        autoContrast: autoContrast ?? this.autoContrast,
        autoBrightness: autoBrightness ?? this.autoBrightness,
        autoBlackPoint: autoBlackPoint ?? this.autoBlackPoint,
        autoSaturation: autoSaturation ?? this.autoSaturation,
        autoVibrance: autoVibrance ?? this.autoVibrance,
        autoWarmth: autoWarmth ?? this.autoWarmth,
        autoTint: autoTint ?? this.autoTint,
      );

  Map<String, double> toJson() => {
        'autoIntensity': autoIntensity,
        'exposure': exposure,
        'brilliance': brilliance,
        'highlights': highlights,
        'shadows': shadows,
        'contrast': contrast,
        'brightness': brightness,
        'blackPoint': blackPoint,
        'saturation': saturation,
        'vibrance': vibrance,
        'warmth': warmth,
        'tint': tint,
        'sharpness': sharpness,
        'definition': definition,
        'noiseReduction': noiseReduction,
        'vignette': vignette,
        'autoExposure': autoExposure,
        'autoBrilliance': autoBrilliance,
        'autoHighlights': autoHighlights,
        'autoShadows': autoShadows,
        'autoContrast': autoContrast,
        'autoBrightness': autoBrightness,
        'autoBlackPoint': autoBlackPoint,
        'autoSaturation': autoSaturation,
        'autoVibrance': autoVibrance,
        'autoWarmth': autoWarmth,
        'autoTint': autoTint,
      };

  factory AdjustParams.fromJson(Map<dynamic, dynamic> j) {
    double d(String k) => (j[k] as num?)?.toDouble() ?? 0;
    return AdjustParams(
      autoIntensity: d('autoIntensity'),
      exposure: d('exposure'),
      brilliance: d('brilliance'),
      highlights: d('highlights'),
      shadows: d('shadows'),
      contrast: d('contrast'),
      brightness: d('brightness'),
      blackPoint: d('blackPoint'),
      saturation: d('saturation'),
      vibrance: d('vibrance'),
      warmth: d('warmth'),
      tint: d('tint'),
      sharpness: d('sharpness'),
      definition: d('definition'),
      noiseReduction: d('noiseReduction'),
      vignette: d('vignette'),
      autoExposure: d('autoExposure'),
      autoBrilliance: d('autoBrilliance'),
      autoHighlights: d('autoHighlights'),
      autoShadows: d('autoShadows'),
      autoContrast: d('autoContrast'),
      autoBrightness: d('autoBrightness'),
      autoBlackPoint: d('autoBlackPoint'),
      autoSaturation: d('autoSaturation'),
      autoVibrance: d('autoVibrance'),
      autoWarmth: d('autoWarmth'),
      autoTint: d('autoTint'),
    );
  }
}

/// The 16 entries of the Adjust list (Auto + the 15 adjustments), in the
/// on-screen order — exactly as CutFlow.
enum AdjustOption {
  auto('Auto', 0, 100),
  exposure('Exposure', -100, 100),
  brilliance('Brilliance', -100, 100),
  highlights('Highlights', -100, 100),
  shadows('Shadows', -100, 100),
  contrast('Contrast', -100, 100),
  brightness('Brightness', -100, 100),
  blackPoint('Black Point', -100, 100),
  saturation('Saturation', -100, 100),
  vibrance('Vibrance', -100, 100),
  warmth('Warmth', -100, 100),
  tint('Tint', -100, 100),
  sharpness('Sharpness', 0, 100),
  definition('Definition', 0, 100),
  noiseReduction('Noise Reduction', 0, 100),
  vignette('Vignette', -100, 100);

  const AdjustOption(this.label, this.min, this.max);
  final String label;
  final double min, max;
}

/// The Adjust values of a layer (neutral when never touched).
AdjustParams adjustOf(EditorElement e) {
  final j = e.ext['adjust'];
  return j is Map ? AdjustParams.fromJson(j) : const AdjustParams();
}

void setAdjust(EditorElement e, AdjustParams p) {
  if (p.isDefault && !p.hasAutoValues) {
    e.ext.remove('adjust');
  } else {
    e.ext['adjust'] = p.toJson();
  }
}

/// The Adjust values of the photo background.
AdjustParams bgAdjustOf(Project p) {
  final j = p.bgAdjust;
  return j == null ? const AdjustParams() : AdjustParams.fromJson(j);
}

void setBgAdjust(Project p, AdjustParams a) {
  p.bgAdjust = a.isDefault && !a.hasAutoValues ? null : a.toJson();
}
