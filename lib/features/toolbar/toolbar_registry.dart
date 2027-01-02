import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/icons/icons.dart';

/// ---------------------------------------------------------------------------
/// All toolbars, icons and labels are defined in this file.
/// To change an icon, change it only here.
///
/// Icons come from `AppIcons` (lib/shared/icons/); where no exact icon exists, one with a similar
/// meaning is used (the original name is in the `// spec:` comment below).
/// ---------------------------------------------------------------------------

class ToolSpec {
  const ToolSpec(this.id, this.icon, this.label, {this.sepAfter = false});

  final String id;
  final AppIconData icon;
  final String label;

  /// Shows a thin divider after this item (to separate groups).
  final bool sepAfter;
}

// ───────────────────────── 1. Bottom navigation ─────────────────────────

enum NavTab { filter, text, elements, background, brush }

class NavSpec {
  const NavSpec(this.tab, this.icon, this.label);
  final NavTab tab;
  final AppIconData icon;
  final String label;
}

const List<NavSpec> kNavTabs = [
  NavSpec(NavTab.filter, AppIcons.sliders, 'Filter'),
  NavSpec(NavTab.text, AppIcons.type, 'Text'),
  NavSpec(NavTab.elements, AppIcons.layers, 'Elements'),
  NavSpec(NavTab.background, AppIcons.image, 'Background'),
  NavSpec(NavTab.brush, AppIcons.brush, 'Brush'),
];

// ───────────────────────── 2–6. Tab toolbars ─────────────────────────

const List<ToolSpec> kFilterTools = [
  // First item: opens the Template sheet (Upload File + the default templates).
  ToolSpec('template', AppIcons.template, 'Template'),
  ToolSpec('filters', AppIcons.sliders, 'Filters'),
  ToolSpec('recent', AppIcons.clock, 'Recent'),
  ToolSpec('favorites', AppIcons.heart, 'Favorites'),
];

const List<ToolSpec> kTextTools = [
  ToolSpec('add_text', AppIcons.addText, 'Add Text'),
];

const List<ToolSpec> kElementsTools = [
  ToolSpec('stickers', AppIcons.sticker, 'Stickers'),
  ToolSpec('import', AppIcons.imagePlus, 'Import'),
  ToolSpec('shapes', AppIcons.shapes, 'Shapes'),
  ToolSpec('bezier', AppIcons.bezier, 'Bezier'),
  // Arrows and shapes drawn by dragging a finger on the canvas (features/arrow/).
  ToolSpec('arrow', AppIcons.arrow, 'Arrow'),
];

const List<ToolSpec> kBackgroundTools = [
  ToolSpec('color', AppIcons.palette, 'Color'),
  ToolSpec('transparent', AppIcons.transparent, 'Transparent'),
  ToolSpec('image_size', AppIcons.expand, 'Image Size'),
  ToolSpec('crop', AppIcons.crop, 'Crop'),
  ToolSpec('image', AppIcons.image, 'Image'),
  ToolSpec('gallery', AppIcons.images, 'From Gallery'),
  ToolSpec('ambient', AppIcons.sparkles, 'Ambient'),
  // Grain over the whole background (features/noise/, shared/noise/).
  ToolSpec('noise', AppIcons.noise, 'Noise'),
];

const List<ToolSpec> kBrushTools = [
  ToolSpec('brush', AppIcons.brush, 'Brush'),
  ToolSpec('pencil', AppIcons.pencil, 'Pencil'),
  ToolSpec('marker', AppIcons.marker, 'Marker'),
  ToolSpec('eraser', AppIcons.eraser, 'Eraser'),
  // Non-destructive layer Mask with the Soft Round brush (features/mask/).
  ToolSpec('mask', AppIcons.mask, 'Mask'),
  ToolSpec('brush_size', AppIcons.brushSize, 'Brush Size'),
  ToolSpec('opacity', AppIcons.opacity, 'Opacity'),
  ToolSpec('color', AppIcons.palette, 'Color'),
  // Undo / Redo live in the app bar only, not in this toolbar.
  ToolSpec('clear', AppIcons.trash, 'Clear'),
];

List<ToolSpec> navTools(NavTab t) {
  switch (t) {
    case NavTab.filter:
      return kFilterTools;
    case NavTab.text:
      return kTextTools;
    case NavTab.elements:
      return kElementsTools;
    case NavTab.background:
      return kBackgroundTools;
    case NavTab.brush:
      return kBrushTools;
  }
}

// ───────────────────────── 7–12. Selection toolbars ─────────────────────────
// Key = ElementType.name (when a new type is added, only the list for its key is used).
// `edit`, `copy`, `delete`, `blend`, `lock` – these are outside the spec list, but the app
// already had these features, so they were not removed.

const List<ToolSpec> kTextSelection = [
  ToolSpec('edit', AppIcons.edit, 'Edit'),
  ToolSpec('copy', AppIcons.copy, 'Copy'),
  ToolSpec('delete', AppIcons.trash, 'Delete', sepAfter: true),
  ToolSpec('to_front', AppIcons.bringFront, 'To Front'),
  ToolSpec('to_back', AppIcons.sendBack, 'To Back'),
  ToolSpec('rel_position', AppIcons.move, 'Position'),
  ToolSpec('position', AppIcons.moveIn, 'Relative Position'),
  ToolSpec('size', AppIcons.size, 'Size'),
  ToolSpec('padding', AppIcons.padding, 'Padding'),
  ToolSpec('color', AppIcons.paintBucket, 'Color'),
    ToolSpec('texture', AppIcons.texture, 'Texture'),
  ToolSpec('opacity', AppIcons.opacity, 'Opacity'),
  ToolSpec('rotate', AppIcons.rotateRight, 'Rotate'),
  ToolSpec('font', AppIcons.type, 'Font'),
  ToolSpec('style', AppIcons.bold, 'Style'),
  ToolSpec('curve', AppIcons.curve, 'Curve'),
  ToolSpec('background', AppIcons.textBackground, 'Background'),
  ToolSpec('align', AppIcons.alignCenter, 'Align'),
    ToolSpec('spacing', AppIcons.letterSpacing, 'Spacing'),
  ToolSpec('line_spacing', AppIcons.lineSpacing, 'Line Spacing'),
  ToolSpec('stroke', AppIcons.stroke, 'Stroke'),
  ToolSpec('shadow', AppIcons.shadow, 'Shadow'),
  ToolSpec('inner_shadow', AppIcons.innerShadow, 'Inner Shadow'),
  ToolSpec('emboss', AppIcons.emboss, 'Emboss'),
  ToolSpec('perspective', AppIcons.perspective, 'Perspective'),
  ToolSpec('rotate_3d', AppIcons.rotate3d, '3D Rotate'),
  ToolSpec('text_3d', AppIcons.cube, '3D Text'),
    ToolSpec('shadow_3d', AppIcons.cubeShadow, '3D Shadow'),
  ToolSpec('reflection', AppIcons.reflection, 'Reflection'),
  ToolSpec('noise', AppIcons.noise, 'Noise'),
  ToolSpec('blend', AppIcons.blend, 'Blend'),
  ToolSpec('lock', AppIcons.lock, 'Lock'),
];

const List<ToolSpec> kImageSelection = [
  ToolSpec('replace', AppIcons.replace, 'Replace'),
  ToolSpec('delete', AppIcons.trash, 'Delete'),
  ToolSpec('crop', AppIcons.crop, 'Crop'),
  ToolSpec('copy', AppIcons.copy, 'Copy', sepAfter: true),
  ToolSpec('to_front', AppIcons.bringFront, 'To Front'),
  ToolSpec('to_back', AppIcons.sendBack, 'To Back'),
  ToolSpec('rel_position', AppIcons.move, 'Position'),
  ToolSpec('position', AppIcons.moveIn, 'Relative Position'),
  ToolSpec('rel_size', AppIcons.relativeSize, 'Relative Size'),
  ToolSpec('color', AppIcons.paintBucket, 'Color'),
  ToolSpec('opacity', AppIcons.opacity, 'Opacity'),
  ToolSpec('texture', AppIcons.texture, 'Texture'),
  ToolSpec('color_filters', AppIcons.sliders, 'Color Filters'),
  ToolSpec('stroke', AppIcons.stroke, 'Stroke'),
  ToolSpec('eraser', AppIcons.eraser, 'Eraser'),
  ToolSpec('erase_color', AppIcons.eraseColor, 'Erase Color'),
  ToolSpec('rotate', AppIcons.rotateRight, 'Rotate'),
  ToolSpec('perspective', AppIcons.perspective, 'Perspective'),
  ToolSpec('rotate_3d', AppIcons.rotate3d, '3D Rotate'),
  ToolSpec('shadow', AppIcons.shadow, 'Shadow'),
  ToolSpec('inner_shadow', AppIcons.innerShadow, 'Inner Shadow'),
  ToolSpec('emboss', AppIcons.emboss, 'Emboss'),
  ToolSpec('noise', AppIcons.noise, 'Noise'),
  ToolSpec('blend', AppIcons.blend, 'Blend'),
  ToolSpec('lock', AppIcons.lock, 'Lock'),
];

const List<ToolSpec> kStickerSelection = [
  ToolSpec('delete', AppIcons.trash, 'Delete'),
  ToolSpec('copy', AppIcons.copy, 'Copy'),
  ToolSpec('replace', AppIcons.replace, 'Replace', sepAfter: true),
  ToolSpec('to_front', AppIcons.bringFront, 'To Front'),
  ToolSpec('to_back', AppIcons.sendBack, 'To Back'),
  ToolSpec('rel_position', AppIcons.move, 'Position'),
  ToolSpec('position', AppIcons.moveIn, 'Relative Position'),
  ToolSpec('size', AppIcons.size, 'Size'),
  ToolSpec('rotate', AppIcons.rotateRight, 'Rotate'),
  ToolSpec('color', AppIcons.paintBucket, 'Color'),
  ToolSpec('opacity', AppIcons.opacity, 'Opacity'),
  ToolSpec('stroke', AppIcons.stroke, 'Stroke'),
  ToolSpec('shadow', AppIcons.shadow, 'Shadow'),
  ToolSpec('inner_shadow', AppIcons.innerShadow, 'Inner Shadow'),
  ToolSpec('perspective', AppIcons.perspective, 'Perspective'),
  ToolSpec('noise', AppIcons.noise, 'Noise'),
];

const List<ToolSpec> kBezierSelection = [
  ToolSpec('delete', AppIcons.trash, 'Delete'),
  ToolSpec('copy', AppIcons.copy, 'Copy', sepAfter: true),
  ToolSpec('position', AppIcons.moveIn, 'Relative Position'),
  ToolSpec('size', AppIcons.size, 'Size'),
  ToolSpec('rotate', AppIcons.rotateRight, 'Rotate'),
  ToolSpec('anchor', AppIcons.anchor, 'Anchor Point'),
  ToolSpec('control_handle', AppIcons.controlHandle, 'Control Handle'),
  ToolSpec('path_editing', AppIcons.pathEdit, 'Path Editing'),
  ToolSpec('fill', AppIcons.paintBucket, 'Fill'),
  ToolSpec('stroke', AppIcons.stroke, 'Stroke'),
  ToolSpec('stroke_width', AppIcons.strokeWidth, 'Stroke Width'),
  ToolSpec('opacity', AppIcons.opacity, 'Opacity'),
  ToolSpec('shadow', AppIcons.shadow, 'Shadow'),
  ToolSpec('perspective', AppIcons.perspective, 'Perspective'),
  ToolSpec('noise', AppIcons.noise, 'Noise'),
];

/// Drawing layer (made by Brush / Pencil / Marker): only layer-level options;
/// the strokes themselves are edited in Brush tab (Eraser, Clear).
const List<ToolSpec> kDrawSelection = [
  ToolSpec('delete', AppIcons.trash, 'Delete'),
  ToolSpec('copy', AppIcons.copy, 'Copy', sepAfter: true),
  ToolSpec('to_front', AppIcons.bringFront, 'To Front'),
  ToolSpec('to_back', AppIcons.sendBack, 'To Back'),
  ToolSpec('rel_position', AppIcons.move, 'Position'),
  ToolSpec('position', AppIcons.moveIn, 'Relative Position'),
  ToolSpec('rotate', AppIcons.rotateRight, 'Rotate'),
  ToolSpec('opacity', AppIcons.opacity, 'Opacity'),
  ToolSpec('perspective', AppIcons.perspective, 'Perspective'),
  ToolSpec('noise', AppIcons.noise, 'Noise'),
  ToolSpec('blend', AppIcons.blend, 'Blend'),
  ToolSpec('lock', AppIcons.lock, 'Lock'),
];

/// ElementType.name → toolbar. Shapes and Arrows have NO toolbar of their own: after
/// Apply they are picture layers and use the 'image' toolbar (same options as any PIP picture).
const Map<String, List<ToolSpec>> kSelectionTools = {
  'text': kTextSelection,
  'image': kImageSelection,
  'sticker': kStickerSelection,
  'bezier': kBezierSelection,
  'draw': kDrawSelection,
};

/// Selection toolbar of [e]. A picture made from a shape / arrow has EXACTLY the picture
/// toolbar; only the first button differs: Edit (shape) or Type (arrow) instead of Replace.
List<ToolSpec> toolsForElement(EditorElement e) {
  final base = kSelectionTools[e.type.name] ?? const <ToolSpec>[];
  if (e.type != ElementType.image) return base;
  final m = e.ext['vec'];
  final k = m is Map ? m['k'] : null;
  if (k != 'shape' && k != 'arrow') return base;
  final swap = k == 'shape' ? const ToolSpec('edit', AppIcons.edit, 'Edit') : const ToolSpec('type', AppIcons.shapes, 'Type');
  return [for (final s in base) s.id == 'replace' ? swap : s];
}

ToolSpec? findSpec(List<ToolSpec> list, String id) {
  for (final s in list) {
    if (s.id == id) return s;
  }
  return null;
}
