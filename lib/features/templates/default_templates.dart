import 'dart:ui' show Offset;
import '../../core/models/editor_element_model.dart';
import '../../core/models/gradient_model.dart';
import '../../core/models/project_model.dart';

/// The templates every user gets (Home > Template and Filter > Template).
///
/// They are plain [Project]s (no pictures, no custom fonts), so they need no
/// files from the app bundle. `TemplateStore.defaults()` writes each one into
/// its own folder the first time it is needed, in the same format as a user
/// template, so using one is exactly the same as using an uploaded template.
///
/// When a design is changed, give it a NEW id: the copy already written on the
/// device is kept per id, and folders of ids no longer listed here are removed.
class DefaultTemplate {
  const DefaultTemplate(this.id, this.name, this.build);
  final String id;
  final String name;
  final Project Function() build;
}

final List<DefaultTemplate> kDefaultTemplates = [
  DefaultTemplate('default2_coffee_menu', 'Coffee Menu', _coffeeMenu),
  DefaultTemplate('default2_birthday_party', 'Birthday Party', _birthdayParty),
  DefaultTemplate('default2_gym_fitness', 'Gym Fitness', _gymFitness),
  DefaultTemplate('default2_travel_escape', 'Travel Escape', _travelEscape),
  DefaultTemplate('default2_eid_mubarak', 'Eid Mubarak', _eidMubarak),
  DefaultTemplate('default2_music_night', 'Music Night', _musicNight),
  DefaultTemplate('default2_fashion_sale', 'Fashion Sale', _fashionSale),
  DefaultTemplate('default2_we_are_hiring', "We're Hiring", _weAreHiring),
];

// ---------------------------------------------------------------- helpers

/// Centred text by default. With [boxW] the text is left aligned in a box of
/// that width, [x] being the centre of the box.
EditorElement _text(
  String text, {
  required double x,
  required double y,
  required double size,
  required int color,
  double? boxW,
  bool bold = false,
  bool italic = false,
  String font = 'default',
  double letterSpacing = 0,
  double lineHeight = 1.2,
  double shadowBlur = 0,
  int shadowColor = 0x66000000,
}) {
  final lines = '\n'.allMatches(text).length + 1;
  return EditorElement(
    id: '',
    type: ElementType.text,
    name: 'Text',
    x: x,
    y: y,
    w: boxW ?? size * 8,
    h: size * lineHeight * lines,
    text: text,
    fontSize: size,
    color: color,
    bold: bold,
    italic: italic,
    font: font,
    letterSpacing: letterSpacing,
    lineHeight: lineHeight,
    autoFit: boxW == null,
    align: boxW == null ? 2 : 0,
    shadowBlur: shadowBlur,
    shadowColor: shadowColor,
  );
}

EditorElement _shape(
  ShapeKind kind, {
  required double x,
  required double y,
  required double w,
  required double h,
  required int fill,
  double fillOp = 1,
  double radius = 0,
  double rotation = 0,
  double strokeW = 0,
  int strokeColor = 0xFFFFFFFF,
  double shadowBlur = 0,
}) =>
    EditorElement(
      id: '',
      type: ElementType.shape,
      name: 'Shape',
      shape: kind,
      x: x,
      y: y,
      w: w,
      h: h,
      fill: fill,
      fillOp: fillOp,
      radius: radius,
      rotation: rotation,
      strokeW: strokeW,
      strokeColor: strokeColor,
      shadowBlur: shadowBlur,
      shadowColor: 0x26000000,
    );

GradientSpec _vertical(List<int> colors) =>
    GradientSpec.fromColors(colors, start: const Offset(0.5, 0), end: const Offset(0.5, 1));

Project _project(
  String id,
  String name,
  double w,
  double h,
  List<EditorElement> elements, {
  int bg = 0xFFFFFFFF,
  GradientSpec? gradient,
}) {
  for (var i = 0; i < elements.length; i++) {
    elements[i].id = '${id}_$i';
  }
  return Project(
    id: id,
    name: name,
    cw: w,
    ch: h,
    bg: bg,
    bgKind: gradient == null ? kBgColor : kBgGradient,
    bgGradient: gradient,
    elements: elements,
  );
}

// ---------------------------------------------------------------- designs

Project _coffeeMenu() => _project('default2_coffee_menu', 'Coffee Menu', 1080, 1350, [
      _shape(ShapeKind.rect, x: 540, y: 210, w: 1080, h: 420, fill: 0xFF3B2418),
      _shape(ShapeKind.circle, x: 950, y: 60, w: 360, h: 360, fill: 0xFFC8813F, fillOp: 0.22),
      _shape(ShapeKind.circle, x: 110, y: 380, w: 220, h: 220, fill: 0xFFC8813F, fillOp: 0.18),
      _text('BREW & BEAN', x: 540, y: 125, size: 40, color: 0xFFC8813F, bold: true, letterSpacing: 12),
      _text('Coffee Menu', x: 540, y: 225, size: 118, color: 0xFFF5EBDD, bold: true, font: 'serif'),
      _text('Freshly roasted • Served daily', x: 540, y: 328, size: 34, color: 0xFFD9C3A8, italic: true),
      _shape(ShapeKind.rect, x: 540, y: 420, w: 190, h: 74, fill: 0xFFC8813F, radius: 37),
      _text('HOT', x: 540, y: 420, size: 36, color: 0xFFFFFFFF, bold: true, letterSpacing: 6),
      _text('Espresso', x: 420, y: 525, size: 52, color: 0xFF3B2418, boxW: 640, bold: true, font: 'serif'),
      _text('Rich double shot', x: 420, y: 581, size: 32, color: 0xFF8A6F5C, boxW: 640),
      _text('3.00', x: 915, y: 545, size: 52, color: 0xFFC8813F, bold: true),
      _shape(ShapeKind.rect, x: 540, y: 623, w: 880, h: 3, fill: 0xFFDCC9B0),
      _text('Cappuccino', x: 420, y: 675, size: 52, color: 0xFF3B2418, boxW: 640, bold: true, font: 'serif'),
      _text('Steamed milk & foam', x: 420, y: 731, size: 32, color: 0xFF8A6F5C, boxW: 640),
      _text('4.50', x: 915, y: 695, size: 52, color: 0xFFC8813F, bold: true),
      _shape(ShapeKind.rect, x: 540, y: 773, w: 880, h: 3, fill: 0xFFDCC9B0),
      _text('Caffè Latte', x: 420, y: 825, size: 52, color: 0xFF3B2418, boxW: 640, bold: true, font: 'serif'),
      _text('Smooth and creamy', x: 420, y: 881, size: 32, color: 0xFF8A6F5C, boxW: 640),
      _text('4.75', x: 915, y: 845, size: 52, color: 0xFFC8813F, bold: true),
      _shape(ShapeKind.rect, x: 540, y: 923, w: 880, h: 3, fill: 0xFFDCC9B0),
      _text('Mocha', x: 420, y: 975, size: 52, color: 0xFF3B2418, boxW: 640, bold: true, font: 'serif'),
      _text('Chocolate & espresso', x: 420, y: 1031, size: 32, color: 0xFF8A6F5C, boxW: 640),
      _text('5.25', x: 915, y: 995, size: 52, color: 0xFFC8813F, bold: true),
      _shape(ShapeKind.rect, x: 540, y: 1195, w: 880, h: 130, fill: 0xFF4A362B, radius: 26),
      _text('Open 7 AM – 10 PM  •  12 Garden Street', x: 540, y: 1195, size: 34, color: 0xFFF5EBDD),
      _text('☕  Buy 5 cups, get 1 free  ☕', x: 540, y: 1305, size: 34, color: 0xFFC8813F, bold: true),
    ], bg: 0xFFF5EBDD);

Project _birthdayParty() => _project('default2_birthday_party', 'Birthday Party', 1080, 1350, [
      _shape(ShapeKind.star, x: 90, y: 110, w: 90, h: 90, fill: 0xFFFFC531, rotation: 0.2),
      _shape(ShapeKind.circle, x: 985, y: 150, w: 60, h: 60, fill: 0xFF22B8B0),
      _shape(ShapeKind.circle, x: 170, y: 300, w: 34, h: 34, fill: 0xFFFF5C8A),
      _shape(ShapeKind.star4, x: 940, y: 390, w: 80, h: 80, fill: 0xFFFF5C8A),
      _shape(ShapeKind.triangle, x: 70, y: 640, w: 54, h: 54, fill: 0xFF22B8B0, rotation: -0.5),
      _shape(ShapeKind.circle, x: 1010, y: 700, w: 44, h: 44, fill: 0xFFFFC531),
      _shape(ShapeKind.star4, x: 120, y: 1010, w: 64, h: 64, fill: 0xFFFFC531),
      _shape(ShapeKind.triangle, x: 975, y: 1000, w: 60, h: 60, fill: 0xFFFF5C8A, rotation: 0.6),
      _shape(ShapeKind.rect, x: 330, y: 420, w: 4, h: 130, fill: 0xFFB9B4CF),
      _shape(ShapeKind.circle, x: 330, y: 270, w: 150, h: 184, fill: 0xFFFF5C8A),
      _shape(ShapeKind.triangle, x: 330, y: 368, w: 30, h: 24, fill: 0xFFFF5C8A),
      _shape(ShapeKind.circle, x: 300, y: 230, w: 24, h: 44, fill: 0xFFFFFFFF, fillOp: 0.55, rotation: 0.6),
      _shape(ShapeKind.rect, x: 540, y: 380, w: 4, h: 130, fill: 0xFFB9B4CF),
      _shape(ShapeKind.circle, x: 540, y: 230, w: 150, h: 184, fill: 0xFFFFC531),
      _shape(ShapeKind.triangle, x: 540, y: 328, w: 30, h: 24, fill: 0xFFFFC531),
      _shape(ShapeKind.circle, x: 510, y: 190, w: 24, h: 44, fill: 0xFFFFFFFF, fillOp: 0.55, rotation: 0.6),
      _shape(ShapeKind.rect, x: 750, y: 420, w: 4, h: 130, fill: 0xFFB9B4CF),
      _shape(ShapeKind.circle, x: 750, y: 270, w: 150, h: 184, fill: 0xFF22B8B0),
      _shape(ShapeKind.triangle, x: 750, y: 368, w: 30, h: 24, fill: 0xFF22B8B0),
      _shape(ShapeKind.circle, x: 720, y: 230, w: 24, h: 44, fill: 0xFFFFFFFF, fillOp: 0.55, rotation: 0.6),
      _text("YOU'RE INVITED TO", x: 540, y: 560, size: 38, color: 0xFF2D2A5A, bold: true, letterSpacing: 8),
      _text("Aisha's", x: 540, y: 668, size: 150, color: 0xFFFF5C8A, bold: true, font: 'cursive'),
      _text('BIRTHDAY PARTY', x: 540, y: 800, size: 82, color: 0xFF2D2A5A, bold: true, letterSpacing: 2),
      _shape(ShapeKind.rect, x: 540, y: 955, w: 780, h: 150, fill: 0xFFFFFFFF, radius: 34, shadowBlur: 30),
      _text('SAT', x: 300, y: 955, size: 52, color: 0xFF22B8B0, bold: true),
      _shape(ShapeKind.rect, x: 420, y: 955, w: 4, h: 90, fill: 0xFFE8E4F2),
      _text('24', x: 540, y: 955, size: 92, color: 0xFFFF5C8A, bold: true),
      _shape(ShapeKind.rect, x: 660, y: 955, w: 4, h: 90, fill: 0xFFE8E4F2),
      _text('5 PM', x: 780, y: 955, size: 52, color: 0xFF22B8B0, bold: true),
      _text('Sunshine Garden Hall, 45 Lake Road', x: 540, y: 1100, size: 36, color: 0xFF2D2A5A),
      _shape(ShapeKind.rect, x: 540, y: 1220, w: 520, h: 96, fill: 0xFF2D2A5A, radius: 48),
      _text('RSVP: 0123 456 789', x: 540, y: 1220, size: 36, color: 0xFFFFFFFF, bold: true),
    ], bg: 0xFFFFF6EC);

Project _gymFitness() => _project('default2_gym_fitness', 'Gym Fitness', 1080, 1350, [
      _shape(ShapeKind.parallelogram, x: 760, y: 390, w: 760, h: 930, fill: 0xFFD7FF1E, fillOp: 0.95),
      _shape(ShapeKind.parallelogram, x: 480, y: 390, w: 300, h: 930, fill: 0xFFD7FF1E, fillOp: 0.18),
      _shape(ShapeKind.bolt, x: 815, y: 430, w: 340, h: 560, fill: 0xFF0E0F12),
      _text('IRON CORE FITNESS', x: 370, y: 90, size: 34, color: 0xFFD7FF1E, boxW: 600, bold: true, letterSpacing: 6),
      _text('NO\nPAIN\nNO\nGAIN', x: 330, y: 462, size: 150, color: 0xFFFFFFFF, boxW: 520, bold: true, italic: true, lineHeight: 1.02),
      _shape(ShapeKind.rect, x: 190, y: 822, w: 240, h: 12, fill: 0xFFD7FF1E),
      _text('Strength • Cardio • CrossFit', x: 520, y: 890, size: 40, color: 0xFFC9CBD1, boxW: 900),
      _shape(ShapeKind.rect, x: 220, y: 1020, w: 290, h: 150, fill: 0xFF1C1E24, radius: 24),
      _text('24/7', x: 220, y: 998, size: 62, color: 0xFFD7FF1E, bold: true),
      _text('OPEN', x: 220, y: 1062, size: 28, color: 0xFFFFFFFF, letterSpacing: 5),
      _shape(ShapeKind.rect, x: 540, y: 1020, w: 290, h: 150, fill: 0xFF1C1E24, radius: 24),
      _text('15+', x: 540, y: 998, size: 62, color: 0xFFD7FF1E, bold: true),
      _text('COACHES', x: 540, y: 1062, size: 28, color: 0xFFFFFFFF, letterSpacing: 5),
      _shape(ShapeKind.rect, x: 860, y: 1020, w: 290, h: 150, fill: 0xFF1C1E24, radius: 24),
      _text('50+', x: 860, y: 998, size: 62, color: 0xFFD7FF1E, bold: true),
      _text('MACHINES', x: 860, y: 1062, size: 28, color: 0xFFFFFFFF, letterSpacing: 5),
      _shape(ShapeKind.rect, x: 540, y: 1215, w: 930, h: 130, fill: 0xFFD7FF1E, radius: 20),
      _text('JOIN NOW  —  FIRST MONTH 50% OFF', x: 540, y: 1215, size: 40, color: 0xFF0E0F12, bold: true),
    ], bg: 0xFF0E0F12);

Project _travelEscape() => _project('default2_travel_escape', 'Travel Escape', 1080, 1920, [
      _shape(ShapeKind.circle, x: 760, y: 560, w: 360, h: 360, fill: 0xFFFFD27A),
      _shape(ShapeKind.circle, x: 760, y: 560, w: 480, h: 480, fill: 0xFFFFE3A6, fillOp: 0.25),
      _shape(ShapeKind.cloud, x: 220, y: 640, w: 300, h: 150, fill: 0xFFFFFFFF, fillOp: 0.85),
      _shape(ShapeKind.cloud, x: 930, y: 760, w: 220, h: 110, fill: 0xFFFFFFFF, fillOp: 0.6),
      _shape(ShapeKind.triangle, x: 280, y: 1150, w: 880, h: 620, fill: 0xFF5B6FB5),
      _shape(ShapeKind.triangle, x: 280, y: 905, w: 185, h: 130, fill: 0xFFFFFFFF, fillOp: 0.9),
      _shape(ShapeKind.triangle, x: 830, y: 1190, w: 820, h: 540, fill: 0xFF3E4C8A),
      _shape(ShapeKind.triangle, x: 830, y: 977, w: 170, h: 112, fill: 0xFFFFFFFF, fillOp: 0.9),
      _shape(ShapeKind.triangle, x: 520, y: 1290, w: 1000, h: 440, fill: 0xFF232F5E),
      _shape(ShapeKind.rect, x: 540, y: 1710, w: 1080, h: 520, fill: 0xFF17203F),
      _text('EXPLORE THE WORLD', x: 540, y: 140, size: 40, color: 0xFF2D2A5A, bold: true, letterSpacing: 10),
      _text('Wander', x: 540, y: 270, size: 210, color: 0xFF2D2A5A, bold: true, font: 'cursive'),
      _text('MOUNTAIN ESCAPE', x: 540, y: 420, size: 72, color: 0xFFE4572E, bold: true, letterSpacing: 4),
      _text('5 Days  •  4 Nights', x: 540, y: 1555, size: 58, color: 0xFFFFFFFF, bold: true),
      _text('Hotel, breakfast & guided hikes included', x: 540, y: 1635, size: 36, color: 0xFFB9C3E6),
      _shape(ShapeKind.rect, x: 540, y: 1750, w: 560, h: 120, fill: 0xFFFFD27A, radius: 60),
      _text('FROM \$499', x: 540, y: 1750, size: 52, color: 0xFF17203F, bold: true),
      _text('book@wandertrips.com', x: 540, y: 1865, size: 32, color: 0xFFB9C3E6),
    ], gradient: _vertical([0xFF9ED8F5, 0xFFFBE3CF, 0xFFF7B59B]));

Project _eidMubarak() => _project('default2_eid_mubarak', 'Eid Mubarak', 1080, 1350, [
      _shape(ShapeKind.circle, x: 540, y: 420, w: 760, h: 760, fill: 0x00000000, strokeW: 3, strokeColor: 0x55E7B84B),
      _shape(ShapeKind.circle, x: 540, y: 420, w: 640, h: 640, fill: 0x00000000, strokeW: 2, strokeColor: 0x33E7B84B),
      _shape(ShapeKind.crescent, x: 515, y: 405, w: 390, h: 390, fill: 0xFFE7B84B, rotation: -0.35),
      _shape(ShapeKind.star, x: 665, y: 360, w: 100, h: 100, fill: 0xFFFFE6A3),
      _shape(ShapeKind.rect, x: 130, y: 115, w: 3, h: 230, fill: 0xFFE7B84B),
      _shape(ShapeKind.octagon, x: 130, y: 282.5, w: 70, h: 91, fill: 0xFFE7B84B),
      _shape(ShapeKind.circle, x: 130, y: 282.5, w: 31.5, h: 49, fill: 0xFFFFE6A3),
      _shape(ShapeKind.rect, x: 130, y: 233.5, w: 49, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 130, y: 331.5, w: 49, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 245, y: 60, w: 3, h: 120, fill: 0xFFE7B84B),
      _shape(ShapeKind.octagon, x: 245, y: 154.5, w: 46, h: 59.8, fill: 0xFFE7B84B),
      _shape(ShapeKind.circle, x: 245, y: 154.5, w: 20.7, h: 32.2, fill: 0xFFFFE6A3),
      _shape(ShapeKind.rect, x: 245, y: 122.3, w: 32.2, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 245, y: 186.7, w: 32.2, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 835, y: 75, w: 3, h: 150, fill: 0xFFE7B84B),
      _shape(ShapeKind.octagon, x: 835, y: 187.5, w: 50, h: 65, fill: 0xFFE7B84B),
      _shape(ShapeKind.circle, x: 835, y: 187.5, w: 22.5, h: 35, fill: 0xFFFFE6A3),
      _shape(ShapeKind.rect, x: 835, y: 152.5, w: 35, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 835, y: 222.5, w: 35, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 950, y: 135, w: 3, h: 270, fill: 0xFFE7B84B),
      _shape(ShapeKind.octagon, x: 950, y: 325.5, w: 74, h: 96.2, fill: 0xFFE7B84B),
      _shape(ShapeKind.circle, x: 950, y: 325.5, w: 33.3, h: 51.8, fill: 0xFFFFE6A3),
      _shape(ShapeKind.rect, x: 950, y: 273.7, w: 51.8, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.rect, x: 950, y: 377.3, w: 51.8, h: 14, fill: 0xFFFFE6A3, radius: 7),
      _shape(ShapeKind.star4, x: 190, y: 560, w: 26, h: 26, fill: 0xFFFFE6A3),
      _shape(ShapeKind.star4, x: 900, y: 620, w: 34, h: 34, fill: 0xFFFFE6A3),
      _shape(ShapeKind.star4, x: 820, y: 470, w: 18, h: 18, fill: 0xFFFFE6A3),
      _shape(ShapeKind.star4, x: 230, y: 680, w: 22, h: 22, fill: 0xFFFFE6A3),
      _shape(ShapeKind.star4, x: 120, y: 900, w: 30, h: 30, fill: 0xFFFFE6A3),
      _shape(ShapeKind.star4, x: 960, y: 900, w: 22, h: 22, fill: 0xFFFFE6A3),
      _text('Eid Mubarak', x: 540, y: 790, size: 148, color: 0xFFFFE6A3, bold: true, font: 'cursive', shadowBlur: 18),
      _shape(ShapeKind.rect, x: 420, y: 895, w: 150, h: 3, fill: 0xFFE7B84B),
      _shape(ShapeKind.diamond, x: 540, y: 895, w: 30, h: 30, fill: 0xFFE7B84B),
      _shape(ShapeKind.rect, x: 660, y: 895, w: 150, h: 3, fill: 0xFFE7B84B),
      _text('May this blessed day bring you\npeace, joy and happiness', x: 540, y: 990, size: 40, color: 0xFFF3EBD5, lineHeight: 1.5),
      _text('— From our family to yours —', x: 540, y: 1110, size: 32, color: 0xFFE7B84B, italic: true),
      _shape(ShapeKind.semicircle, x: 540, y: 1300, w: 380, h: 170, fill: 0xFF0A3B34),
      _shape(ShapeKind.semicircle, x: 250, y: 1320, w: 230, h: 110, fill: 0xFF0A3B34),
      _shape(ShapeKind.semicircle, x: 830, y: 1320, w: 230, h: 110, fill: 0xFF0A3B34),
      _shape(ShapeKind.rect, x: 100, y: 1240, w: 40, h: 220, fill: 0xFF0A3B34),
      _shape(ShapeKind.rect, x: 980, y: 1240, w: 40, h: 220, fill: 0xFF0A3B34),
      _shape(ShapeKind.triangle, x: 100, y: 1105, w: 60, h: 60, fill: 0xFF0A3B34),
      _shape(ShapeKind.triangle, x: 980, y: 1105, w: 60, h: 60, fill: 0xFF0A3B34),
      _shape(ShapeKind.rect, x: 540, y: 1365, w: 1080, h: 70, fill: 0xFF0A3B34),
    ], gradient: _vertical([0xFF0E2A47, 0xFF12505A, 0xFF16705F]));

Project _musicNight() => _project('default2_music_night', 'Music Night', 1080, 1080, [
      _shape(ShapeKind.circle, x: 870, y: 190, w: 640, h: 640, fill: 0xFF7B3FF2, fillOp: 0.35),
      _shape(ShapeKind.circle, x: 150, y: 960, w: 560, h: 560, fill: 0xFFFF2E93, fillOp: 0.25),
      _shape(ShapeKind.circle, x: 790, y: 430, w: 500, h: 500, fill: 0xFF17132B),
      _shape(ShapeKind.circle, x: 790, y: 430, w: 400, h: 400, fill: 0x00000000, strokeW: 3, strokeColor: 0x66FFFFFF),
      _shape(ShapeKind.circle, x: 790, y: 430, w: 300, h: 300, fill: 0x00000000, strokeW: 3, strokeColor: 0x44FFFFFF),
      _shape(ShapeKind.circle, x: 790, y: 430, w: 190, h: 190, fill: 0xFFFF2E93),
      _shape(ShapeKind.circle, x: 790, y: 430, w: 40, h: 40, fill: 0xFF0D0A1C),
      _shape(ShapeKind.rect, x: 75, y: 880, w: 26, h: 50, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 130, y: 860, w: 26, h: 90, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 185, y: 835, w: 26, h: 140, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 240, y: 865, w: 26, h: 80, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 295, y: 820, w: 26, h: 170, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 350, y: 845, w: 26, h: 120, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 405, y: 875, w: 26, h: 60, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 460, y: 830, w: 26, h: 150, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 515, y: 805, w: 26, h: 200, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 570, y: 850, w: 26, h: 110, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 625, y: 870, w: 26, h: 70, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 680, y: 825, w: 26, h: 160, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 735, y: 860, w: 26, h: 90, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 790, y: 840, w: 26, h: 130, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 845, y: 877.5, w: 26, h: 55, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 900, y: 855, w: 26, h: 100, fill: 0xFFFF2E93, radius: 13),
      _shape(ShapeKind.rect, x: 955, y: 815, w: 26, h: 180, fill: 0xFF22E4F5, radius: 13),
      _shape(ShapeKind.rect, x: 1010, y: 867.5, w: 26, h: 75, fill: 0xFFFF2E93, radius: 13),
      _text('FRIDAY  •  9 PM', x: 370, y: 100, size: 36, color: 0xFF22E4F5, boxW: 600, bold: true, letterSpacing: 6),
      _text('LIVE\nMUSIC\nNIGHT', x: 330, y: 400, size: 138, color: 0xFFFFFFFF, boxW: 520, bold: true, lineHeight: 1.05, shadowBlur: 34, shadowColor: 0xFFFF2E93),
      _text('DJ Nova  •  The Echoes  •  Luna Ray', x: 520, y: 658, size: 36, color: 0xFFD9D4F5, boxW: 900),
      _shape(ShapeKind.rect, x: 540, y: 985, w: 940, h: 92, fill: 0xFFFFFFFF, radius: 46),
      _text('SKY LOUNGE  |  TICKETS \$15', x: 540, y: 985, size: 38, color: 0xFF0D0A1C, bold: true),
    ], bg: 0xFF0D0A1C);

Project _fashionSale() => _project('default2_fashion_sale', 'Fashion Sale', 1080, 1350, [
      _shape(ShapeKind.rect, x: 795, y: 675, w: 570, h: 1350, fill: 0xFFB5533C),
      _shape(ShapeKind.semicircle, x: 795, y: 330, w: 420, h: 210, fill: 0xFFEFE7DC),
      _shape(ShapeKind.rect, x: 795, y: 690, w: 420, h: 510, fill: 0xFFEFE7DC),
      _shape(ShapeKind.circle, x: 795, y: 345, w: 130, h: 130, fill: 0xFFD9A58F),
      _shape(ShapeKind.trapezoid, x: 795, y: 680, w: 300, h: 540, fill: 0xFF1F1D1B),
      _shape(ShapeKind.rect, x: 795, y: 420, w: 56, h: 70, fill: 0xFFD9A58F),
      _shape(ShapeKind.triangle, x: 795, y: 445, w: 110, h: 90, fill: 0xFFEFE7DC, rotation: 3.1416),
      _shape(ShapeKind.rect, x: 795, y: 615, w: 190, h: 22, fill: 0xFFB5533C),
      _shape(ShapeKind.star4, x: 960, y: 130, w: 90, h: 90, fill: 0xFFEFE7DC),
      _shape(ShapeKind.star4, x: 640, y: 1010, w: 60, h: 60, fill: 0xFFEFE7DC),
      _text('NEW SEASON', x: 270, y: 130, size: 32, color: 0xFFB5533C, boxW: 420, bold: true, letterSpacing: 8),
      _text('Urban\nStyle', x: 280, y: 290, size: 122, color: 0xFF1F1D1B, boxW: 440, bold: true, font: 'serif', lineHeight: 1.1),
      _shape(ShapeKind.rect, x: 150, y: 455, w: 180, h: 6, fill: 0xFF1F1D1B),
      _text('UP TO', x: 260, y: 545, size: 46, color: 0xFF1F1D1B, boxW: 400, letterSpacing: 10),
      _text('70%', x: 285, y: 680, size: 200, color: 0xFFB5533C, boxW: 460, bold: true),
      _text('OFF', x: 270, y: 840, size: 110, color: 0xFF1F1D1B, boxW: 420, bold: true, letterSpacing: 14),
      _text('Dresses, jackets,\nshoes & more', x: 270, y: 985, size: 36, color: 0xFF6E665E, boxW: 420, lineHeight: 1.45),
      _shape(ShapeKind.rect, x: 255, y: 1140, w: 390, h: 104, fill: 0xFF1F1D1B),
      _text('SHOP NOW  →', x: 255, y: 1140, size: 36, color: 0xFFEFE7DC, bold: true, letterSpacing: 3),
      _text('www.urbanstyle.shop', x: 270, y: 1270, size: 30, color: 0xFF1F1D1B, boxW: 420),
      _text('LIMITED TIME ONLY', x: 795, y: 1180, size: 40, color: 0xFFEFE7DC, bold: true, letterSpacing: 6),
    ], bg: 0xFFEFE7DC);

Project _weAreHiring() => _project('default2_we_are_hiring', "We're Hiring", 1080, 1350, [
      _shape(ShapeKind.rect, x: 540, y: 250, w: 1080, h: 500, fill: 0xFF1F5BFF),
      _shape(ShapeKind.circle, x: 960, y: 80, w: 420, h: 420, fill: 0xFFFFFFFF, fillOp: 0.1),
      _shape(ShapeKind.circle, x: 1040, y: 400, w: 260, h: 260, fill: 0xFFFFFFFF, fillOp: 0.08),
      _shape(ShapeKind.circle, x: 40, y: 480, w: 200, h: 200, fill: 0xFFFF9F1C),
      _text('NOVA TECH STUDIO', x: 430, y: 90, size: 34, color: 0xFFFFFFFF, boxW: 700, bold: true, letterSpacing: 6),
      _text("WE'RE\nHIRING!", x: 480, y: 290, size: 150, color: 0xFFFFFFFF, boxW: 800, bold: true, lineHeight: 1.05),
      _shape(ShapeKind.rect, x: 850, y: 500, w: 300, h: 84, fill: 0xFFFF9F1C, radius: 42),
      _text('APPLY TODAY', x: 850, y: 500, size: 32, color: 0xFF0B1B45, bold: true),
      _text('Open positions', x: 430, y: 615, size: 52, color: 0xFF0B1B45, boxW: 700, bold: true),
      _shape(ShapeKind.rect, x: 540, y: 740, w: 920, h: 124, fill: 0xFFFFFFFF, radius: 24, shadowBlur: 24),
      _shape(ShapeKind.circle, x: 155, y: 740, w: 76, h: 76, fill: 0xFF1F5BFF),
      _shape(ShapeKind.star, x: 155, y: 740, w: 40, h: 40, fill: 0xFFFFFFFF),
      _text('UI / UX Designer', x: 580, y: 718, size: 38, color: 0xFF0B1B45, boxW: 720, bold: true),
      _text('Full-time • Remote', x: 580, y: 770, size: 28, color: 0xFF5B6478, boxW: 720),
      _shape(ShapeKind.rect, x: 540, y: 890, w: 920, h: 124, fill: 0xFFFFFFFF, radius: 24, shadowBlur: 24),
      _shape(ShapeKind.circle, x: 155, y: 890, w: 76, h: 76, fill: 0xFFFF9F1C),
      _shape(ShapeKind.star, x: 155, y: 890, w: 40, h: 40, fill: 0xFFFFFFFF),
      _text('Mobile App Developer', x: 580, y: 868, size: 38, color: 0xFF0B1B45, boxW: 720, bold: true),
      _text('Full-time • Hybrid', x: 580, y: 920, size: 28, color: 0xFF5B6478, boxW: 720),
      _shape(ShapeKind.rect, x: 540, y: 1040, w: 920, h: 124, fill: 0xFFFFFFFF, radius: 24, shadowBlur: 24),
      _shape(ShapeKind.circle, x: 155, y: 1040, w: 76, h: 76, fill: 0xFF19B37B),
      _shape(ShapeKind.star, x: 155, y: 1040, w: 40, h: 40, fill: 0xFFFFFFFF),
      _text('Marketing Executive', x: 580, y: 1018, size: 38, color: 0xFF0B1B45, boxW: 720, bold: true),
      _text('Part-time • On-site', x: 580, y: 1070, size: 28, color: 0xFF5B6478, boxW: 720),
      _shape(ShapeKind.rect, x: 540, y: 1230, w: 920, h: 130, fill: 0xFF0B1B45, radius: 24),
      _text('Send your CV: careers@novatech.io', x: 540, y: 1230, size: 38, color: 0xFFFFFFFF, bold: true),
    ], bg: 0xFFF2F5FC);
