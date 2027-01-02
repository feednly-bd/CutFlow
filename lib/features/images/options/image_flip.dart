import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/icons/icons.dart';

/// Horizontal / vertical flip buttons (shown in the crop panel).
class ImageFlip {
  ImageFlip._();

  static Widget horizontalButton(EditorHost host, EditorElement e) => IconButton(
        tooltip: 'Flip Horizontal',
        icon: const AppIcon(AppIcons.flipH),
        onPressed: () {
          host.checkpoint();
          e.flipH = !e.flipH;
          host.changed();
        },
      );

  static Widget verticalButton(EditorHost host, EditorElement e) => IconButton(
        tooltip: 'Flip Vertical',
        icon: const AppIcon(AppIcons.flipV),
        onPressed: () {
          host.checkpoint();
          e.flipV = !e.flipV;
          host.changed();
        },
      );
}
