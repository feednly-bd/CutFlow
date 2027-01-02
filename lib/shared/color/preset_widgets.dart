import 'package:flutter/material.dart';
import '../../core/models/gradient_model.dart';
import '../../core/services/preset_store.dart';
import '../../core/utils/preset_library.dart';
import '../widgets/property_input.dart';
import 'paint_thumb.dart';
import 'paint_value.dart';
import '../../shared/icons/icons.dart';

/// Rename / delete menu for a saved preset.
Future<void> showSavedPresetMenu(BuildContext context, SavedPreset p) async {
  final action = await showModalBottomSheet<String>(
    context: context,
    useRootNavigator: true,
    builder: (ctx) => SafeArea(
      child: Column(mainAxisSize: MainAxisSize.min, children: [
        ListTile(
          leading: PaintThumb(solid: p.solid, gradient: p.gradient, size: 36, circle: true),
          title: Text(p.name.isEmpty ? 'Preset' : p.name),
        ),
        ListTile(leading: const AppIcon(AppIcons.edit), title: const Text('Rename'), onTap: () => Navigator.pop(ctx, 'rename')),
        ListTile(leading: const AppIcon(AppIcons.trash), title: const Text('Delete'), onTap: () => Navigator.pop(ctx, 'delete')),
      ]),
    ),
  );
  if (action == 'delete') {
    PresetStore.instance.delete(p.id);
  } else if (action == 'rename' && context.mounted) {
    final t = await askText(context, 'Rename', p.name);
    if (t != null && t.trim().isNotEmpty) PresetStore.instance.rename(p.id, t.trim());
  }
}

/// Asks for a name and saves the current colour / gradient as a preset.
Future<void> savePresetDialog(BuildContext context, {int? solid, GradientSpec? gradient}) async {
  final t = await askText(context, 'Save preset', gradient != null ? 'Gradient' : 'Color', hint: 'Name');
  if (t == null) return;
  final name = t.trim().isEmpty ? (gradient != null ? 'Gradient' : 'Color') : t.trim();
  if (gradient != null) {
    PresetStore.instance.addGradient(name, gradient);
  } else if (solid != null) {
    PresetStore.instance.addSolid(name, solid);
  }
  if (context.mounted) {
    ScaffoldMessenger.maybeOf(context)
      ?..clearSnackBars()
      ..showSnackBar(const SnackBar(content: Text('Preset saved'), duration: Duration(seconds: 1)));
  }
}

/// Horizontal strip of presets (recent, saved, library) + save + open library.
class PresetStrip extends StatelessWidget {
  const PresetStrip({
    super.key,
    required this.gradientMode,
    required this.onSolid,
    required this.onGradient,
    required this.onSave,
    required this.onLibrary,
  });

  final bool gradientMode;
  final ValueChanged<int> onSolid;
  final ValueChanged<GradientSpec> onGradient;
  final VoidCallback onSave;
  final VoidCallback onLibrary;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return AnimatedBuilder(
      animation: PresetStore.instance,
      builder: (context, _) {
        final store = PresetStore.instance;
        final items = <Widget>[];
        Widget tile(Widget thumb, VoidCallback tap, {VoidCallback? hold}) => Padding(
              padding: const EdgeInsets.only(right: 8),
              child: GestureDetector(onTap: tap, onLongPress: hold, child: thumb),
            );
        if (gradientMode) {
          for (final g in store.customGradients.reversed) {
            items.add(tile(PaintThumb(gradient: g, size: 44, circle: true), () => onGradient(g.copy())));
          }
          for (final s in store.saved.where((s) => s.isGradient)) {
            items.add(tile(PaintThumb(gradient: s.gradient, size: 44, circle: true), () => onGradient(s.gradient!.copy()),
                hold: () => showSavedPresetMenu(context, s)));
          }
          for (final g in store.recentGradients) {
            items.add(tile(PaintThumb(gradient: g, size: 44, circle: true), () => onGradient(g.copy())));
          }
          for (final p in kGradientPresets) {
            items.add(tile(PaintThumb(gradient: p.spec, size: 44, circle: true), () => onGradient(p.spec.copy())));
          }
        } else {
          for (final c in store.customColors.reversed) {
            items.add(tile(PaintThumb(solid: c, size: 44, circle: true), () => onSolid(c)));
          }
          for (final s in store.saved.where((s) => !s.isGradient)) {
            items.add(tile(PaintThumb(solid: s.solid, size: 44, circle: true), () => onSolid(s.solid!),
                hold: () => showSavedPresetMenu(context, s)));
          }
          for (final c in store.recentColors) {
            items.add(tile(PaintThumb(solid: c, size: 44, circle: true), () => onSolid(c)));
          }
          for (final c in kSolidCollection) {
            items.add(tile(PaintThumb(solid: c, size: 44, circle: true), () => onSolid(c)));
          }
        }
        return SizedBox(
          height: 56,
          child: Row(children: [
            IconButton(
              tooltip: 'Preset library',
              onPressed: onLibrary,
              icon: const AppIcon(AppIcons.gridView),
            ),
            Expanded(
              child: ListView(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(vertical: 6),
                children: items,
              ),
            ),
            IconButton.filledTonal(
              tooltip: 'Save to presets',
              onPressed: onSave,
              icon: AppIcon(AppIcons.bookmarkAdd),
            ),
          ]),
        );
      },
    );
  }
}

/// Full library: Saved, Recent and every category. Returns the chosen value.
Future<PaintValue?> showPresetLibrary(BuildContext context, {required bool gradientMode}) {
  return showModalBottomSheet<PaintValue>(
    context: context,
    useRootNavigator: true,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (ctx) => _Library(gradientMode: gradientMode),
  );
}

class _Library extends StatefulWidget {
  const _Library({required this.gradientMode});
  final bool gradientMode;

  @override
  State<_Library> createState() => _LibraryState();
}

class _LibraryState extends State<_Library> {
  String _tab = 'saved';

  @override
  Widget build(BuildContext context) {
    final gm = widget.gradientMode;
    final tabs = <(String, String)>[
      ('saved', 'Saved'),
      ('recent', 'Recent'),
      if (gm) ...[for (final c in kGradientCategories) (c.id, c.label)] else ('solid', 'Solid'),
    ];
    if (!tabs.any((t) => t.$1 == _tab)) _tab = 'saved';
    final h = MediaQuery.of(context).size.height * 0.7;
    return SizedBox(
      height: h,
      child: AnimatedBuilder(
        animation: PresetStore.instance,
        builder: (context, _) {
          final store = PresetStore.instance;
          final tiles = <Widget>[];
          Widget tile(Widget thumb, String name, VoidCallback tap, {VoidCallback? hold}) => GestureDetector(
                onTap: tap,
                onLongPress: hold,
                child: Column(mainAxisSize: MainAxisSize.min, children: [
                  thumb,
                  const SizedBox(height: 4),
                  Text(name, maxLines: 1, overflow: TextOverflow.ellipsis, style: const TextStyle(fontSize: 11)),
                ]),
              );
          if (_tab == 'saved') {
            for (final s in store.saved.where((s) => s.isGradient == gm)) {
              tiles.add(tile(
                PaintThumb(solid: s.solid, gradient: s.gradient, size: 56),
                s.name,
                () => Navigator.pop(context, gm ? PaintValue.gradient(s.gradient!.copy()) : PaintValue.solid(s.solid!)),
                hold: () => showSavedPresetMenu(context, s),
              ));
            }
          } else if (_tab == 'recent') {
            if (gm) {
              for (final g in store.recentGradients) {
                tiles.add(tile(PaintThumb(gradient: g, size: 56), '', () => Navigator.pop(context, PaintValue.gradient(g.copy()))));
              }
            } else {
              for (final c in store.recentColors) {
                tiles.add(tile(PaintThumb(solid: c, size: 56), '', () => Navigator.pop(context, PaintValue.solid(c))));
              }
            }
          } else if (_tab == 'solid') {
            for (final c in kSolidCollection) {
              tiles.add(tile(PaintThumb(solid: c, size: 56), '', () => Navigator.pop(context, PaintValue.solid(c))));
            }
          } else {
            for (final p in presetsIn(_tab)) {
              tiles.add(tile(PaintThumb(gradient: p.spec, size: 56), p.name,
                  () => Navigator.pop(context, PaintValue.gradient(p.spec.copy()))));
            }
          }
          return Column(children: [
            SizedBox(
              height: 44,
              child: ListView(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(horizontal: 12),
                children: [
                  for (final t in tabs)
                    Padding(
                      padding: const EdgeInsets.only(right: 8),
                      child: ChoiceChip(label: Text(t.$2), selected: _tab == t.$1, onSelected: (_) => setState(() => _tab = t.$1)),
                    ),
                ],
              ),
            ),
            Expanded(
              child: tiles.isEmpty
                  ? Center(
                      child: Text(
                        _tab == 'saved' ? 'Nothing saved yet — tap + to save' : 'Nothing here',
                        style: TextStyle(color: Theme.of(context).colorScheme.onSurfaceVariant),
                      ),
                    )
                  : GridView.count(
                      crossAxisCount: 4,
                      mainAxisSpacing: 12,
                      crossAxisSpacing: 8,
                      childAspectRatio: 0.95,
                      padding: const EdgeInsets.all(16),
                      children: tiles,
                    ),
            ),
            if (_tab == 'saved')
              Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: Text('Rename / Delete: long press',
                    style: TextStyle(fontSize: 11, color: Theme.of(context).colorScheme.onSurfaceVariant)),
              ),
          ]);
        },
      ),
    );
  }
}
