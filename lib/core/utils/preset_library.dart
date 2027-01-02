import 'dart:ui' show Offset;
import '../models/gradient_model.dart';

/// Built-in colour / gradient presets (library categories).
class PresetCategory {
  const PresetCategory(this.id, this.label);
  final String id;
  final String label;
}

const List<PresetCategory> kGradientCategories = [
  PresetCategory('two', 'Two-Color'),
  PresetCategory('multi', 'Multi-Color'),
  PresetCategory('warm', 'Warm'),
  PresetCategory('cool', 'Cool'),
  PresetCategory('dark', 'Dark'),
  PresetCategory('light', 'Light'),
  PresetCategory('modern', 'Modern'),
];

class GradientPreset {
  GradientPreset(this.name, this.category, this.spec);
  final String name;
  final String category;
  final GradientSpec spec;
}

GradientPreset _g(String name, String cat, List<int> colors,
        {GradientKind kind = GradientKind.linear,
        Offset from = const Offset(0, 0),
        Offset to = const Offset(1, 1)}) =>
    GradientPreset(name, cat, GradientSpec.fromColors(colors, kind: kind, start: from, end: to));

const _top = Offset(0.5, 0), _bottom = Offset(0.5, 1), _left = Offset(0, 0.5), _right = Offset(1, 0.5);
const _mid = Offset(0.5, 0.5), _corner = Offset(1, 1);

/// First gradients of the Color option's swatch row (in this order).
final List<GradientSpec> kQuickGradients = [
  GradientSpec.fromColors([0xFF000000, 0xFFFFFFFF], start: _top, end: _bottom),
  GradientSpec.fromColors([0xFF000000, 0xFFFFFFFF], start: _left, end: _right),
  GradientSpec.fromColors([0xFFD4A98A, 0xFFA899B5], start: _top, end: _bottom),
  GradientSpec.fromColors([0xFF9E9E9E, 0xFF2196F3], start: _left, end: _right),
  GradientSpec.fromColors([0xFFFFC107, 0xFF00BCD4], start: _top, end: _bottom),
  GradientSpec.fromColors([0xFFFFFFFF, 0xFFBDBDBD], start: _top, end: _bottom),
];

final List<GradientPreset> kGradientPresets = [
  // two colours
  _g('Ocean', 'two', [0xFF2193B0, 0xFF6DD5ED]),
  _g('Mint', 'two', [0xFF11998E, 0xFF38EF7D], from: const Offset(0, 1), to: const Offset(1, 0)),
  _g('Peach', 'two', [0xFFFFECD2, 0xFFFCB69F]),
  _g('Violet', 'two', [0xFF8E2DE2, 0xFF4A00E0]),
  _g('Fire', 'two', [0xFFF12711, 0xFFF5AF19], from: _top, to: _bottom),
  _g('Sky', 'two', [0xFF56CCF2, 0xFF2F80ED], from: _left, to: _right),
  // multi colours
  _g('Rainbow', 'multi', [0xFFFF0000, 0xFFFFA500, 0xFFFFFF00, 0xFF00C853, 0xFF2979FF, 0xFF9C27B0], from: _left, to: _right),
  _g('Aurora', 'multi', [0xFF00C9FF, 0xFF92FE9D, 0xFFFFF176]),
  _g('Candy', 'multi', [0xFFFF9A9E, 0xFFFECFEF, 0xFFA1C4FD]),
  _g('Sunset', 'multi', [0xFFFF9A8B, 0xFFFF6A88, 0xFFFF99AC]),
  _g('Tropical', 'multi', [0xFF00F260, 0xFF0575E6, 0xFF8E2DE2]),
  _g('Neon', 'multi', [0xFFFF00CC, 0xFF3333FF, 0xFF00FFD0], from: _left, to: _right),
  // warm
  _g('Ember', 'warm', [0xFFFF512F, 0xFFDD2476]),
  _g('Honey', 'warm', [0xFFF7971E, 0xFFFFD200]),
  _g('Rose', 'warm', [0xFFFF9A9E, 0xFFFAD0C4]),
  _g('Flamingo', 'warm', [0xFFFF5F6D, 0xFFFFC371], from: _left, to: _right),
  _g('Sunrise', 'warm', [0xFFFFE259, 0xFFFFA751], from: _bottom, to: _top),
  _g('Coral Glow', 'warm', [0xFFFFFFFF, 0xFFFF9A8B], kind: GradientKind.radial, from: _mid, to: _corner),
  // cool
  _g('Glacier', 'cool', [0xFF74EBD5, 0xFFACB6E5]),
  _g('Lagoon', 'cool', [0xFF43CEA2, 0xFF185A9D]),
  _g('Arctic', 'cool', [0xFFE0EAFC, 0xFFCFDEF3], from: _top, to: _bottom),
  _g('Deep Sea', 'cool', [0xFF2C3E50, 0xFF4CA1AF]),
  _g('Ice Orb', 'cool', [0xFFFFFFFF, 0xFF4FACFE], kind: GradientKind.radial, from: _mid, to: _corner),
  _g('Lavender', 'cool', [0xFFA18CD1, 0xFFFBC2EB]),
  // dark
  _g('Midnight', 'dark', [0xFF0F2027, 0xFF203A43, 0xFF2C5364], from: _top, to: _bottom),
  _g('Carbon', 'dark', [0xFF434343, 0xFF000000]),
  _g('Abyss', 'dark', [0xFF141E30, 0xFF243B55]),
  _g('Plum Night', 'dark', [0xFF7B0A8A, 0xFF000000], kind: GradientKind.radial, from: _mid, to: _corner),
  _g('Obsidian', 'dark', [0xFF232526, 0xFF414345], from: _top, to: _bottom),
  // light
  _g('Cloud', 'light', [0xFFFDFCFB, 0xFFE2D1C3], from: _top, to: _bottom),
  _g('Pearl', 'light', [0xFFFFFFFF, 0xFFE0E0E0]),
  _g('Butter', 'light', [0xFFFFFBD5, 0xFFFFE8A3]),
  _g('Blush', 'light', [0xFFFFF1EB, 0xFFACE0F9]),
  _g('Mint Cream', 'light', [0xFFE0F7FA, 0xFFF1F8E9]),
  // modern
  _g('Instagram', 'modern', [0xFF833AB4, 0xFFFD1D1D, 0xFFFCB045]),
  _g('Vaporwave', 'modern', [0xFFFF71CE, 0xFF01CDFE, 0xFF05FFA1]),
  _g('Cyber', 'modern', [0xFF0F0C29, 0xFF302B63, 0xFF24243E]),
  _g('Mesh Pop', 'modern', [0xFFFFFFFF, 0xFF6C63FF], kind: GradientKind.radial, from: _mid, to: _corner),
  _g('Lime Pulse', 'modern', [0xFFDCE35B, 0xFF45B649]),
  _g('Orchid', 'modern', [0xFFDA22FF, 0xFF9733EE]),
];

/// Solid colour collection.
const List<int> kSolidCollection = [
  0xFFFFFFFF, 0xFF000000, 0xFF9CA3AF, 0xFF374151, 0xFFEF4444, 0xFFF97316,
  0xFFFACC15, 0xFF84CC16, 0xFF22C55E, 0xFF14B8A6, 0xFF06B6D4, 0xFF3B82F6,
  0xFF6366F1, 0xFFA855F7, 0xFFEC4899, 0xFF78716C, 0xFFFDE68A, 0xFFBFDBFE,
  0xFFFECACA, 0xFFBBF7D0, 0xFFDDD6FE, 0xFFFBCFE8, 0xFF7F1D1D, 0xFF14532D,
];

List<GradientPreset> presetsIn(String category) =>
    kGradientPresets.where((p) => p.category == category).toList();

/// The 20 default colours of the Color option (always first in the row).
const List<int> kDefaultColors = [
  0xFFFFFFFF, 0xFF000000, 0xFF9CA3AF, 0xFF374151, 0xFFEF4444,
  0xFFF97316, 0xFFFACC15, 0xFF84CC16, 0xFF22C55E, 0xFF14B8A6,
  0xFF06B6D4, 0xFF3B82F6, 0xFF6366F1, 0xFFA855F7, 0xFFEC4899,
  0xFF78716C, 0xFF7F1D1D, 0xFF14532D, 0xFFFDE68A, 0xFFBFDBFE,
];

/// At most this many customised colours are kept (oldest is dropped first).
const int kMaxCustomColors = 10;
