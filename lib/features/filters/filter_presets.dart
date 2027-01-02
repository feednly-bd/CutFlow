import 'filter_model.dart';

/// Built-in filter presets (same order as shown in the UI).
class FilterPresets {
  FilterPresets._();

  /// Resets brightness / contrast / saturation / temperature.
  static final FilterPreset original = FilterPreset('Original', (e) {
    e.brightness = 0;
    e.contrast = 0;
    e.saturation = 0;
    e.temperature = 0;
  });

  static final List<FilterPreset> all = [
    original,
    FilterPreset('Black & White', (e) {
      e.saturation = -1;
      e.contrast = 0.1;
      e.brightness = 0;
      e.temperature = 0;
    }),
    FilterPreset('Warm', (e) {
      e.temperature = 0.6;
      e.saturation = 0.15;
      e.contrast = 0;
      e.brightness = 0;
    }),
    FilterPreset('Cool', (e) {
      e.temperature = -0.6;
      e.saturation = 0.05;
      e.contrast = 0;
      e.brightness = 0;
    }),
    FilterPreset('Vintage', (e) {
      e.saturation = -0.3;
      e.temperature = 0.4;
      e.contrast = -0.1;
      e.brightness = 0.05;
    }),
    FilterPreset('Dramatic', (e) {
      e.contrast = 0.4;
      e.saturation = 0.2;
      e.brightness = -0.05;
      e.temperature = 0;
    }),
    FilterPreset('Fade', (e) {
      e.contrast = -0.25;
      e.brightness = 0.1;
      e.saturation = -0.2;
      e.temperature = 0;
    }),
  ];
}
