import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/icons/icons.dart';
import 'layer_controller.dart';
import 'vector_to_image.dart';

/// One icon of the layer Edit popup.
class LayerMenuItem {
  const LayerMenuItem(this.id, this.icon, this.label);

  /// Direct actions ([kLayerDirectActions]) run inside the layer list; every
  /// other id is a toolbar tool id that the editor opens for the layer.
  final String id;
  final AppIconData icon;
  final String label;
}

const Set<String> kLayerDirectActions = {'copy', 'center', 'flip_h', 'flip_v', 'to_front', 'to_back'};

bool isDirectLayerAction(String id) => kLayerDirectActions.contains(id);

const _copy = LayerMenuItem('copy', AppIcons.copy, 'Duplicate');
const _center = LayerMenuItem('center', AppIcons.crosshair, 'Center on Canvas');
const _flipH = LayerMenuItem('flip_h', AppIcons.flipH, 'Flip Horizontal');
const _flipV = LayerMenuItem('flip_v', AppIcons.flipV, 'Flip Vertical');
const _toFront = LayerMenuItem('to_front', AppIcons.bringFront, 'Bring to Front');
const _toBack = LayerMenuItem('to_back', AppIcons.sendBack, 'Send to Back');
const _position = LayerMenuItem('position', AppIcons.moveIn, 'Relative Position');
const _rotate = LayerMenuItem('rotate', AppIcons.rotateRight, 'Rotate');
const _crop = LayerMenuItem('crop', AppIcons.crop, 'Crop');
const _perspective = LayerMenuItem('perspective', AppIcons.perspective, 'Perspective');

/// Only the options that make sense for this kind of layer, in the order
/// shown in the popup.
List<LayerMenuItem> layerMenuItems(EditorElement e) {
  switch (e.type) {
    case ElementType.text:
      return [
        const LayerMenuItem('edit', AppIcons.edit, 'Edit Text'),
        _copy,
        LayerMenuItem('font', AppIcons.type, 'Font'),
        _position,
        LayerMenuItem('size', AppIcons.size, 'Size'),
        _rotate,
        _center,
        LayerMenuItem('color', AppIcons.paintBucket, 'Color'),
        _perspective,
        LayerMenuItem('group', AppIcons.group, groupNameOf(e) == null ? 'Group' : 'Ungroup'),
        _toFront,
        _toBack,
      ];
    case ElementType.image:
      // A picture made from a Shape / Arrow has the picture popup EXACTLY, only its first
      // item differs: Edit (shape) or Type (arrow) instead of Change Image.
      final vec = vectorKindOf(e);
      return [
        if (vec == 'shape')
          const LayerMenuItem('edit', AppIcons.edit, 'Edit')
        else if (vec == 'arrow')
          const LayerMenuItem('type', AppIcons.shapes, 'Type')
        else
          const LayerMenuItem('replace', AppIcons.replace, 'Change Image'),
        _copy,
        _crop,
        LayerMenuItem('rel_size', AppIcons.relativeSize, 'Size'),
        _flipH,
        _flipV,
        _position,
        _rotate,
        _center,
        _perspective,
        LayerMenuItem('group', AppIcons.group, groupNameOf(e) == null ? 'Group' : 'Ungroup'),
        _toFront,
        _toBack,
      ];
    case ElementType.shape:
      return [
        const LayerMenuItem('edit', AppIcons.edit, 'Edit'),
        _copy,
        const LayerMenuItem('size', AppIcons.size, 'Size'),
        _position,
        _rotate,
        if (e.file.isNotEmpty) _crop,
        _center,
        const LayerMenuItem('color', AppIcons.palette, 'Color'),
        _perspective,
        LayerMenuItem('group', AppIcons.group, groupNameOf(e) == null ? 'Group' : 'Ungroup'),
        _toFront,
        _toBack,
      ];
    case ElementType.draw:
      return [
        _copy,
        LayerMenuItem('size', AppIcons.size, 'Size'),
        _flipH,
        _flipV,
        _position,
        _rotate,
        _center,
        LayerMenuItem('color', AppIcons.paintBucket, 'Color'),
        _perspective,
        LayerMenuItem('group', AppIcons.group, groupNameOf(e) == null ? 'Group' : 'Ungroup'),
        _toFront,
        _toBack,
      ];
    case ElementType.bezier:
      return [
        _copy,
        LayerMenuItem('size', AppIcons.size, 'Size'),
        _flipH,
        _flipV,
        _position,
        _rotate,
        _center,
        LayerMenuItem('fill', AppIcons.paintBucket, 'Fill'),
        LayerMenuItem('stroke', AppIcons.stroke, 'Stroke'),
        LayerMenuItem('path_editing', AppIcons.pathEdit, 'Edit Path'),
        _perspective,
        LayerMenuItem('group', AppIcons.group, groupNameOf(e) == null ? 'Group' : 'Ungroup'),
        _toFront,
        _toBack,
      ];
    case ElementType.arrow:
      return [
        _copy,
        LayerMenuItem('type', AppIcons.shapes, 'Type'),
        LayerMenuItem('size', AppIcons.size, 'Size'),
        _flipH,
        _flipV,
        _position,
        _rotate,
        _center,
        LayerMenuItem('color', AppIcons.paintBucket, 'Color'),
        _perspective,
        LayerMenuItem('group', AppIcons.group, groupNameOf(e) == null ? 'Group' : 'Ungroup'),
        _toFront,
        _toBack,
      ];
  }
}

/// Opens the icon-grid popup next to [anchor] (the Edit button, in global
/// coordinates). It is kept fully on screen: it opens upwards near the bottom
/// and scrolls if the screen is too small. Returns the tapped item, or null.
Future<LayerMenuItem?> showLayerEditMenu(BuildContext context, Rect anchor, List<LayerMenuItem> items) {
  return showGeneralDialog<LayerMenuItem>(
    context: context,
    barrierDismissible: true,
    barrierLabel: 'Close',
    barrierColor: Colors.transparent,
    transitionDuration: const Duration(milliseconds: 120),
    transitionBuilder: (ctx, anim, _, child) => FadeTransition(opacity: anim, child: child),
    pageBuilder: (ctx, _, __) => _LayerMenu(anchor: anchor, items: items),
  );
}

class _LayerMenu extends StatelessWidget {
  const _LayerMenu({required this.anchor, required this.items});

  final Rect anchor;
  final List<LayerMenuItem> items;

  static const double _cell = 56;
  static const double _pad = 8;
  static const double _margin = 8;

  @override
  Widget build(BuildContext context) {
    final mq = MediaQuery.of(context);
    final cs = Theme.of(context).colorScheme;
    final screen = mq.size;

    final cols = items.length > 8 ? 3 : 2;
    final rows = (items.length / cols).ceil();
    final w = cols * _cell + _pad * 2;
    final fullH = rows * _cell + _pad * 2;

    final minTop = mq.padding.top + _margin;
    final maxBottom = screen.height - mq.padding.bottom - _margin;
    final h = math.min(fullH, math.max(0.0, maxBottom - minTop));

    final left = anchor.left
        .clamp(_margin, math.max(_margin, screen.width - w - _margin))
        .toDouble();
    var top = anchor.center.dy;
    if (top + h > maxBottom) top = anchor.center.dy - h; // open upwards
    top = top.clamp(minTop, math.max(minTop, maxBottom - h)).toDouble();

    return Stack(
      children: [
        Positioned(
          left: left,
          top: top,
          width: w,
          height: h,
          child: Material(
            color: cs.surfaceContainerHighest,
            elevation: 8,
            borderRadius: BorderRadius.circular(8),
            clipBehavior: Clip.antiAlias,
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(_pad),
              child: Wrap(
                children: [
                  for (final it in items)
                    Tooltip(
                      message: it.label,
                      child: InkWell(
                        borderRadius: BorderRadius.circular(8),
                        onTap: () => Navigator.pop(context, it),
                        child: SizedBox(
                          width: _cell,
                          height: _cell,
                          child: AppIcon(it.icon),
                        ),
                      ),
                    ),
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }
}
