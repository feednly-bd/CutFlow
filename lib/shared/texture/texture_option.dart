import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/element_resolver.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../crop/freeform_crop_page.dart';
import '../gallery/gallery_picker.dart';
import '../widgets/property_slider.dart';
import 'texture_spec.dart';
import '../../shared/icons/icons.dart';

/// Texture option (toolbar id `texture`). The same option is used by Text,
/// Import / PIP picture and Shapes, so all three work the same way:
///
/// 1. "Image from Gallery" opens the gallery,
/// 2. the picture opens straight in the crop editor,
/// 3. "Done" puts it into the layer (back / ✕ cancels, nothing changes),
/// 4. the Spread toggle and the Scale / Opacity sliders customise it.
class TextureOption extends PropertyDefinition {
  const TextureOption();

  @override
  String get toolId => 'texture';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      TexturePanel(host: host, element: element);
}

/// Panel body of [TextureOption].
class TexturePanel extends StatelessWidget {
  const TexturePanel({super.key, required this.host, required this.element});

  final EditorHost host;
  final EditorElement element;

  @override
  Widget build(BuildContext context) {
    final t = TextureSpec.of(element);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Expanded(
              child: FilledButton.tonalIcon(
                onPressed: () => pickTexture(context, host, element),
                icon: const AppIcon(AppIcons.images),
                label: Text(t == null ? 'Image from Gallery' : 'Change Image'),
              ),
            ),
            if (t != null) ...[
              const SizedBox(width: 8),
              IconButton(
                tooltip: 'Remove texture',
                icon: const AppIcon(AppIcons.trash),
                onPressed: () => clearTexture(host, element),
              ),
            ],
          ],
        ),
        if (t != null) ...[
          const SizedBox(height: 4),
          SwitchListTile(
            dense: true,
            contentPadding: EdgeInsets.zero,
            title: const Text('Spread'),
            value: t.spread,
            onChanged: (v) {
              host.checkpoint();
              _mutate(element, (s) => s.spread = v);
              host.changed();
            },
          ),
          PropertySlider(
            host: host,
            label: 'Scale',
            value: t.scale,
            min: 10,
            max: 300,
            step: 5,
            stepButtons: true,
            fmt: (v) => '${v.round()}%',
            onSet: (v) => _mutate(element, (s) => s.scale = v),
          ),
          PropertySlider(
            host: host,
            label: 'Opacity',
            value: t.opacity,
            min: 0,
            max: 100,
            step: 5,
            stepButtons: true,
            fmt: (v) => '${v.round()}%',
            onSet: (v) => _mutate(element, (s) => s.opacity = v),
          ),
        ],
      ],
    );
  }
}

/// Changes the stored texture of [e] (slider drags record their own Undo step).
void _mutate(EditorElement e, void Function(TextureSpec s) change) {
  final s = TextureSpec.of(e);
  if (s == null) return;
  change(s);
  s.commit(e);
}

EditorElement? _findById(EditorHost host, String id) {
  if (host is ElementResolver) {
    final r = (host as ElementResolver).resolveElement(id);
    if (r != null) return r;
  }
  for (final x in host.project.elements) {
    if (x.id == id) return x;
  }
  return null;
}

/// Gallery -> crop (button "Done") -> stored as the layer's texture.
Future<void> pickTexture(BuildContext context, EditorHost host, EditorElement e) async {
  final id = e.id;
  final theme = Theme.of(context);
  final picked = await pickGalleryImage();
  if (picked == null || !context.mounted) return;
  final img = await ImageStore.load(picked);
  if (img == null || !context.mounted) return;
  final r = await showFreeformCrop(context, image: img, theme: theme, confirmLabel: 'Done');
  if (r == null) {
    ImageStore.evict(picked);
    return;
  }
  // Copied into the project only after Done, so a cancelled pick leaves nothing behind.
  final imported = await importImageFile(picked, host.assets);
  ImageStore.evict(picked);
  final target = _findById(host, id);
  if (imported == null || target == null) return;

  final prev = TextureSpec.of(target);
  host.checkpoint();
  TextureSpec(
    file: imported.fileName,
    cropL: r.left,
    cropT: r.top,
    cropR: r.right,
    cropB: r.bottom,
    flipH: r.flipH,
    flipV: r.flipV,
    turns: r.turns % 4,
    spread: prev?.spread ?? true,
    scale: prev?.scale ?? 100,
    opacity: prev?.opacity ?? 100,
  ).commit(target);
  host.changed();
  ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));
}

/// Removes the texture of [e] (one Undo step).
void clearTexture(EditorHost host, EditorElement e) {
  host.checkpoint();
  TextureSpec.clear(e);
  host.changed();
  ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));
}
