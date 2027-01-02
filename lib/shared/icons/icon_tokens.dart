/// Design tokens of the icon system. The ONLY place that decides how icons look:
/// change a value here, run `python3 tool/icons/build_icons.py`, and every icon in the app
/// follows.
library;

import 'dart:ui' show FontWeight;

/// Side of the square grid every glyph is drawn on.
const double kIconGrid = 24.0;

/// Stroke width in grid units. The icon library is drawn with 1.5 on the 24 grid, even for every
/// icon (outline icons are baked at 1.5 too, see tool/icons/); it scales with the icon size.
const double kIconStroke = 1.5;

/// Thinnest stroke ever drawn, in logical pixels, so tiny icons never turn into hairlines.
const double kIconMinStrokePx = 1.0;

/// Share of the icon box the glyph occupies (the rest is breathing room around it).
const double kIconGlyphScale = 0.88;

/// THE icon size of the whole app (logical px). `AppIcon` always draws at this size unless a
/// caller passes an explicit `size`, and the app theme gives `IconButton` the same value.
/// (Was 35 with a 0.84 glyph; now 38 with a 0.88 glyph = a clearly bigger icon.)
const double kIconDefaultSize = 38.0;

/// Weight of every icon name (label): Light, thin strokes. The label SIZE is never touched by
/// the icon size - each place keeps its own font size (see `icon_label.dart`).
const FontWeight kIconLabelWeight = FontWeight.w300;

/// The icon and icon-name colour is `AppColors.iconFor(brightness)` in
/// `lib/app/theme/colors.dart`, the app's one colour file: #5F5F5F in light mode, #FFFFFF in
/// dark mode. `AppIcon`, the app theme and every icon label use it.
