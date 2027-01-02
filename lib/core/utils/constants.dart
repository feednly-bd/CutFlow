import 'dart:ui' show BlendMode;

/// Blend mode names shown in the UI -> Flutter blend modes.
const Map<String, BlendMode> blendModes = {
  'Normal': BlendMode.srcOver,
  'Multiply': BlendMode.multiply,
  'Screen': BlendMode.screen,
  'Overlay': BlendMode.overlay,
  'Soft Light': BlendMode.softLight,
  'Hard Light': BlendMode.hardLight,
  'Darken': BlendMode.darken,
  'Lighten': BlendMode.lighten,
  'Color Dodge': BlendMode.colorDodge,
  'Color Burn': BlendMode.colorBurn,
  'Difference': BlendMode.difference,
  'Exclusion': BlendMode.exclusion,
};

/// Maximum number of undo steps kept in memory.
const int kMaxHistory = 80;

/// Most projects kept that the user has NOT saved (bookmarked). When a 26th
/// one appears, the oldest unsaved project is removed. Saved projects have no limit.
const int kMaxUnsavedProjects = 25;

/// Delay before an edit is auto-saved to disk.
const Duration kAutosaveDelay = Duration(seconds: 1);

/// Export is clamped so the longest side never exceeds this many pixels.
const double kMaxExportSide = 6000;

/// Longest side (px) of the project thumbnail shown on the home screen.
const double kThumbSide = 420;

/// Canvas VIEW zoom limit: 512x = 51200% (pinch on empty canvas / mouse wheel).
const double kMaxCanvasViewZoom = 512;

/// Layer zoom (scale) limit: 2048x = 204800% (pinch on a layer, corner handle,
/// Relative Size sliders).
const double kMaxLayerZoom = 2048;
