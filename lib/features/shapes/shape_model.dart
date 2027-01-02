import 'package:flutter/widgets.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/icons/icons.dart';

/// A shape the user can add or switch to (kind + icon + Bangla label).
///
/// Shape data itself is stored on `EditorElement` (`shape`, `fill`, `radius`,
/// `strokeW`, ...) so saved projects stay compatible.
class ShapeChoice {
  const ShapeChoice(this.kind, this.icon, this.label);
  final ShapeKind kind;
  final AppIconData icon;
  final String label;
}

const List<ShapeChoice> kShapeChoices = [
  ShapeChoice(ShapeKind.rect, AppIcons.square, 'Rectangle'),
  ShapeChoice(ShapeKind.circle, AppIcons.ring, 'Circle'),
  ShapeChoice(ShapeKind.triangle, AppIcons.triangle, 'Triangle'),
  ShapeChoice(ShapeKind.star, AppIcons.star, 'Star'),
  ShapeChoice(ShapeKind.diamond, AppIcons.shapes, 'Diamond'),
  ShapeChoice(ShapeKind.pentagon, AppIcons.shapes, 'Pentagon'),
  ShapeChoice(ShapeKind.hexagon, AppIcons.shapes, 'Hexagon'),
  ShapeChoice(ShapeKind.octagon, AppIcons.shapes, 'Octagon'),
  ShapeChoice(ShapeKind.rightTriangle, AppIcons.shapes, 'Right Triangle'),
  ShapeChoice(ShapeKind.parallelogram, AppIcons.shapes, 'Parallelogram'),
  ShapeChoice(ShapeKind.trapezoid, AppIcons.shapes, 'Trapezoid'),
  ShapeChoice(ShapeKind.star4, AppIcons.shapes, '4-Point Star'),
  ShapeChoice(ShapeKind.star6, AppIcons.shapes, '6-Point Star'),
  ShapeChoice(ShapeKind.heart, AppIcons.shapes, 'Heart'),
  ShapeChoice(ShapeKind.arrow, AppIcons.shapes, 'Arrow'),
  ShapeChoice(ShapeKind.cross, AppIcons.shapes, 'Plus'),
  ShapeChoice(ShapeKind.semicircle, AppIcons.shapes, 'Semicircle'),
  ShapeChoice(ShapeKind.ring, AppIcons.shapes, 'Ring'),
  ShapeChoice(ShapeKind.crescent, AppIcons.shapes, 'Crescent'),
  ShapeChoice(ShapeKind.chevron, AppIcons.shapes, 'Chevron'),
  ShapeChoice(ShapeKind.bubble, AppIcons.shapes, 'Speech Bubble'),
  ShapeChoice(ShapeKind.cloud, AppIcons.shapes, 'Cloud'),
  ShapeChoice(ShapeKind.bolt, AppIcons.shapes, 'Lightning Bolt'),
];

/// The choice for [kind] (always found: every kind is listed above).
ShapeChoice shapeChoiceFor(ShapeKind kind) =>
    kShapeChoices.firstWhere((c) => c.kind == kind, orElse: () => kShapeChoices.first);
