import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/font_service.dart';
import '../../shared/widgets/option_tile.dart';
import '../../shared/icons/icons.dart';

/// "My Fonts": upload your own .ttf / .otf fonts (several at once) and use them in text layers.
///
/// One row of chips: back to the built-in fonts, "Upload font", then every
/// uploaded font (shown in its own typeface; tap = use it, x = remove it).
/// A freshly uploaded font is applied to the selected text straight away.
class MyFontsPanel extends StatefulWidget {
  const MyFontsPanel({super.key, required this.host, required this.element, required this.onBack});
  final EditorHost host;
  final EditorElement element;
  final VoidCallback onBack;

  @override
  State<MyFontsPanel> createState() => _MyFontsPanelState();
}

class _MyFontsPanelState extends State<MyFontsPanel> {
  bool _busy = false;

  void _msg(String m) {
    if (!mounted) return;
    ScaffoldMessenger.maybeOf(context)
      ?..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(m), duration: const Duration(seconds: 2)));
  }

  void _use(UserFont f) {
    final e = widget.element;
    if (e.font != f.family) {
      widget.host.checkpoint();
      e.font = f.family;
      widget.host.changed();
    }
    if (mounted) setState(() {});
  }

  Future<void> _upload() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final res = await FilePicker.platform.pickFiles(type: FileType.any, withData: false, allowMultiple: true);
      final paths = <String>[
        if (res != null)
          for (final pf in res.files)
            if (pf.path != null) pf.path!,
      ];
      if (paths.isEmpty) return;
      // Every chosen file is tried; one bad file never stops the others.
      final added = <UserFont>[];
      String? firstError;
      var failed = 0;
      for (final path in paths) {
        try {
          added.add(await FontService.instance.importFile(path));
        } on FontImportException catch (e) {
          failed++;
          firstError ??= e.message;
        } catch (_) {
          failed++;
          firstError ??= 'Could not add the font';
        }
      }
      if (added.isNotEmpty) _use(added.last);
      if (paths.length == 1) {
        _msg(added.isNotEmpty ? '"${added.first.name}" added' : firstError!);
      } else if (failed == 0) {
        _msg('${added.length} fonts added');
      } else if (added.isEmpty) {
        _msg(firstError!);
      } else {
        _msg('${added.length} fonts added, $failed could not be added');
      }
    } catch (_) {
      _msg('Could not add the font');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _remove(UserFont f) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Delete font?'),
        content: Text('"${f.name}" will be deleted. Text that uses it will fall back to the default font.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Delete')),
        ],
      ),
    );
    if (ok != true) return;
    final e = widget.element;
    if (e.font == f.family) {
      widget.host.checkpoint();
      e.font = 'default';
      widget.host.changed();
    }
    await FontService.instance.remove(f);
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: FontService.instance,
      builder: (context, _) {
        final fonts = FontService.instance.fonts;
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            OptionChipRow(chips: [
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ActionChip(
                  avatar: const AppIcon(AppIcons.back),
                  label: const Text('Fonts'),
                  onPressed: widget.onBack,
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ActionChip(
                  avatar: _busy
                      ? const SizedBox(width: 16, height: 16, child: CircularProgressIndicator(strokeWidth: 2))
                      : const AppIcon(AppIcons.upload),
                  label: const Text('Upload font'),
                  onPressed: _busy ? null : _upload,
                ),
              ),
              for (final f in fonts)
                Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: InputChip(
                    label: Text(f.name, style: TextStyle(fontFamily: f.family)),
                    selected: widget.element.font == f.family,
                    showCheckmark: false,
                    onSelected: (_) => _use(f),
                    deleteIcon: const AppIcon(AppIcons.close),
                    deleteButtonTooltipMessage: 'Remove',
                    onDeleted: () => _remove(f),
                  ),
                ),
            ]),
            if (fonts.isEmpty) const OptionHint('No fonts yet. Tap "Upload font" and choose one or more .ttf or .otf files.'),
          ],
        );
      },
    );
  }
}
