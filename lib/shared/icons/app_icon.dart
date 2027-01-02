import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';
import 'app_icons.dart';
import 'icon_tokens.dart';
import 'svg_path.dart';

/// One icon of the central registry (`AppIcons`): a unique [id] (snake_case), a readable [name] and
/// SVG path data on a 24x24 grid. [stroke] is outlined, [fill] holds the solid shapes (drawn
/// even-odd when [evenOdd] is set, so holes in the shape stay open).
///
/// [faded] holds see-through solid shapes (soft shadow steps): each is filled with the icon colour
/// at its own opacity.
@immutable
class AppIconData {
  const AppIconData(this.id, this.name, this.stroke, [this.fill = '', this.evenOdd = false, this.faded = const <IconFade>[]]);
  final String id;
  final String name;
  final String stroke;
  final String fill;
  final bool evenOdd;
  final List<IconFade> faded;
}

/// One see-through solid shape of an icon: [path] filled at [opacity] (0..1) of the icon colour.
@immutable
class IconFade {
  const IconFade(this.opacity, this.path);
  final double opacity;
  final String path;
}

/// Draws an [AppIconData] at the app's icon size / colour (38px; #5F5F5F in light mode, #FFFFFF in
/// dark mode), so it works unchanged in `IconButton`, `ListTile`, chips and buttons.
///
/// Proportions are never distorted: the glyph is scaled by ONE factor (the shorter side of
/// whatever box it receives) and centred, even if a parent forces a non-square box.
class AppIcon extends StatelessWidget {
  const AppIcon(this.icon, {super.key, this.size, this.color, this.semanticLabel});

  final AppIconData icon;
  final double? size;
  final Color? color;
  final String? semanticLabel;

  @override
  Widget build(BuildContext context) {
    final theme = IconTheme.of(context);
    // One size, one colour for the whole app (icon_tokens.dart / AppColors.iconFor). Only an
    // explicit argument overrides them; the surrounding IconTheme does not, so every icon
    // looks the same in buttons, tiles, chips and list rows.
    final s = size ?? kIconDefaultSize;
    var c = color ?? AppColors.iconFor(Theme.of(context).brightness);
    // A disabled button hands its icon a see-through colour: keep that dimming.
    final dim = theme.color?.a;
    if (color == null && dim != null && dim < 1.0) c = c.withValues(alpha: c.a * dim);
    final o = theme.opacity;
    if (o != null && o != 1.0) c = c.withValues(alpha: c.a * o);
    final glyph = SizedBox(
      width: s,
      height: s,
      child: CustomPaint(painter: IconPainter(icon, c)),
    );
    if (semanticLabel == null) return ExcludeSemantics(child: glyph);
    return Semantics(label: semanticLabel, image: true, child: glyph);
  }
}

/// Paints one icon into any [Size] without stretching it.
class IconPainter extends CustomPainter {
  const IconPainter(this.icon, this.color);
  final AppIconData icon;
  final Color color;

  /// Pixels per grid unit for a box of [size] (one value for both axes).
  static double unitFor(Size size) {
    final side = size.shortestSide;
    return side / kIconGrid * kIconGlyphScale;
  }

  @override
  void paint(Canvas canvas, Size size) {
    final u = unitFor(size);
    if (u <= 0) return;
    final extent = kIconGrid * u;
    canvas.save();
    canvas.translate((size.width - extent) / 2, (size.height - extent) / 2);
    canvas.scale(u);
    if (icon.stroke.isNotEmpty) {
      final px = (kIconStroke * u) < kIconMinStrokePx ? kIconMinStrokePx : kIconStroke * u;
      canvas.drawPath(
        iconPathFor(icon.stroke),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = px / u
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round
          ..isAntiAlias = true
          ..color = color,
      );
    }
    if (icon.fill.isNotEmpty) {
      canvas.drawPath(
        iconPathFor(icon.fill, evenOdd: icon.evenOdd),
        Paint()
          ..style = PaintingStyle.fill
          ..isAntiAlias = true
          ..color = color,
      );
    }
    for (final f in icon.faded) {
      canvas.drawPath(
        iconPathFor(f.path, evenOdd: icon.evenOdd),
        Paint()
          ..style = PaintingStyle.fill
          ..isAntiAlias = true
          ..color = color.withValues(alpha: color.a * f.opacity),
      );
    }
    canvas.restore();
  }

  @override
  bool shouldRepaint(IconPainter old) => old.icon != icon || old.color != color;
}

/// Back arrow in the app's icon style (instead of Material's `BackButton`). Pops the current route.
class AppBackButton extends StatelessWidget {
  const AppBackButton({super.key});

  @override
  Widget build(BuildContext context) => IconButton(
        tooltip: MaterialLocalizations.of(context).backButtonTooltip,
        icon: const AppIcon(AppIcons.back),
        onPressed: () => Navigator.maybePop(context),
      );
}
