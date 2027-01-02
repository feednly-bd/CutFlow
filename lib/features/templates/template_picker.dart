import 'dart:io';
import 'dart:math' as math;
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';
import 'template_crypto.dart' show kTemplateExtension;
import 'template_store.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/file_thumb.dart';

/// Home > Template: a bottom sheet with "Upload File" and every saved template.
///
/// * Tap a template -> the sheet closes and [onPick] is called (the caller opens
///   a new project made from it).
/// * Long-press a template -> Download / Remove.
/// * Upload File -> a secure `.pixelor` file made earlier is added back, exactly as it was.
///
/// From the editor (Filter > Template) [includeDefaults] adds the built-in
/// templates right after the Upload tile. [uploadLabel] is the tile's text.
Future<void> showTemplatePicker(
  BuildContext context, {
  required void Function(TemplateInfo t) onPick,
  bool includeDefaults = false,
  String uploadLabel = 'Upload File',
}) {
  return showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    isScrollControlled: true,
    builder: (ctx) => _TemplatePicker(
      parent: context,
      onPick: onPick,
      includeDefaults: includeDefaults,
      uploadLabel: uploadLabel,
    ),
  );
}

const double _tileW = 112, _thumbH = 132;

class _TemplatePicker extends StatefulWidget {
  const _TemplatePicker({
    required this.parent,
    required this.onPick,
    required this.includeDefaults,
    required this.uploadLabel,
  });

  /// The home page's context (the sheet's own context is gone once it closes).
  final BuildContext parent;
  final void Function(TemplateInfo t) onPick;
  final bool includeDefaults;
  final String uploadLabel;

  @override
  State<_TemplatePicker> createState() => _TemplatePickerState();
}

class _TemplatePickerState extends State<_TemplatePicker> {
  List<TemplateInfo>? _items;
  List<TemplateInfo> _defaults = const [];
  Map<String, int> _stamps = const {}; // preview last written, per template id
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    TemplateStore.instance.addListener(_load);
    _load();
  }

  @override
  void dispose() {
    TemplateStore.instance.removeListener(_load);
    super.dispose();
  }

  Future<void> _load() async {
    final l = await TemplateStore.instance.list();
    final d = widget.includeDefaults ? await TemplateStore.instance.defaults() : const <TemplateInfo>[];
    PaintingBinding.instance.imageCache.clear();
    if (!mounted) return;
    setState(() {
      _items = l;
      _defaults = d;
    });
    // Previews that are damaged, of another canvas size or older than their
    // design are drawn again from the design, then shown.
    final stamps = await TemplateStore.instance.prepareThumbs([...l, ...d]);
    if (mounted) setState(() => _stamps = stamps);
  }

  void _msg(String text) {
    final c = widget.parent;
    if (!c.mounted) return;
    ScaffoldMessenger.of(c)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(text), duration: const Duration(seconds: 3)));
  }

  // ---------------------------------------------------------------- upload

  Future<void> _upload() async {
    if (_busy) return;
    try {
      final res = await FilePicker.platform.pickFiles(
        // Any file: Android has no file type for `.pixelor`, so the picker would
        // grey it out. The file's own header is checked on import instead.
        type: FileType.any,
        withData: false,
      );
      final path = (res == null || res.files.isEmpty) ? null : res.files.first.path;
      if (path == null) return;
      setState(() => _busy = true);
      final bytes = await File(path).readAsBytes();
      final t = await TemplateStore.instance.importPackage(bytes);
      _msg('“${t.name}” added to Templates');
    } on TemplateException catch (e) {
      _msg(e.message);
    } catch (_) {
      _msg('Could not read the template file');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  // ---------------------------------------------------------------- long press

  void _manage(TemplateInfo t) {
    showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      builder: (c) => SafeArea(
        top: false,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ListTile(
              dense: true,
              title: Text(t.name, style: const TextStyle(fontWeight: FontWeight.w700)),
            ),
            ListTile(
              leading: const AppIcon(AppIcons.download),
              title: const Text('Download template'),
              subtitle: const Text('Protected file: opens only inside PixeLor'),
              onTap: () {
                Navigator.pop(c);
                _download(t);
              },
            ),
            ListTile(
              leading: AppIcon(AppIcons.trash, color: Theme.of(c).colorScheme.error),
              title: Text('Remove from Templates', style: TextStyle(color: Theme.of(c).colorScheme.error)),
              onTap: () {
                Navigator.pop(c);
                _remove(t);
              },
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _download(TemplateInfo t) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final bytes = await TemplateStore.instance.exportPackage(t);
      final safe = t.name.replaceAll(RegExp(r'[^A-Za-z0-9_\-]+'), '_');
      final fileName = 'pixelor_template_${safe.isEmpty ? 'template' : safe}.$kTemplateExtension';
      String? saved;
      try {
        // System "save as" dialog: the protected file goes where the user picks (e.g. Downloads).
        saved = await FilePicker.platform.saveFile(
          dialogTitle: 'Save protected template',
          fileName: fileName,
          type: FileType.any,
          bytes: bytes,
        );
        if (saved == null) return; // cancelled
        _msg('Template saved');
      } catch (_) {
        // No save dialog on this device: hand the file to the share sheet instead.
        final dir = await getTemporaryDirectory();
        final f = File('${dir.path}/$fileName');
        await f.writeAsBytes(bytes, flush: true);
        await Share.shareXFiles([XFile(f.path, mimeType: 'application/octet-stream')]);
      }
    } on TemplateException catch (e) {
      _msg(e.message);
    } catch (_) {
      _msg('Could not create the template file');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _remove(TemplateInfo t) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (d) => AlertDialog(
        title: const Text('Remove template?'),
        content: Text('“${t.name}” will be removed from Templates. Projects made from it are not changed.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(d, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(d, true), child: const Text('Remove')),
        ],
      ),
    );
    if (ok == true) await TemplateStore.instance.remove(t);
  }

  // ---------------------------------------------------------------- build

  @override
  Widget build(BuildContext context) {
    final items = _items;
    return SafeArea(
      top: false,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Padding(
            padding: EdgeInsets.fromLTRB(20, 0, 20, 4),
            child: Text('Template', style: TextStyle(fontSize: 20, fontWeight: FontWeight.w700)),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 10),
            child: Text(
              (items != null && items.isEmpty && _defaults.isEmpty)
                  ? 'No templates yet. Use “Add to Templates” in a project’s 3-dot menu (Project History > See All), or upload a template file.'
                  : (widget.includeDefaults
                      ? 'Tap to start a new project from it. Long-press one of yours to download it.'
                      : 'Tap to use. Long-press to download.'),
              style: TextStyle(fontSize: 12.5, color: Theme.of(context).colorScheme.onSurfaceVariant),
            ),
          ),
          SizedBox(
            height: _thumbH + 86,
            child: items == null
                ? const Center(child: CircularProgressIndicator())
                : ListView(
                    scrollDirection: Axis.horizontal,
                    padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
                    children: [
                      _UploadTile(busy: _busy, label: widget.uploadLabel, onTap: _upload),
                      // Uploaded / saved templates first (newest first), built-ins last.
                      for (final t in items)
                        _TemplateTile(
                          key: ValueKey('tpl_${t.id}'),
                          info: t,
                          stamp: _stamps[t.id],
                          onTap: () {
                            if (_busy) return;
                            Navigator.pop(context);
                            widget.onPick(t);
                          },
                          onLongPress: () => _manage(t),
                        ),
                      // The built-in templates: tap to use, nothing to manage.
                      for (final t in _defaults)
                        _TemplateTile(
                          key: ValueKey('tpl_${t.id}'),
                          info: t,
                          stamp: _stamps[t.id],
                          onTap: () {
                            if (_busy) return;
                            Navigator.pop(context);
                            widget.onPick(t);
                          },
                          onLongPress: () {},
                        ),
                    ],
                  ),
          ),
        ],
      ),
    );
  }
}

// ---------------------------------------------------------------- tiles

class _TemplateTile extends StatelessWidget {
  const _TemplateTile({super.key, required this.info, required this.onTap, required this.onLongPress, this.stamp});
  final TemplateInfo info;
  final int? stamp;
  final VoidCallback onTap, onLongPress;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(right: 12),
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: onTap,
        onLongPress: onLongPress,
        child: SizedBox(
          width: _tileW,
          child: Column(
            children: [
              // The slot has the template's own shape and the picture fills it
              // completely: no border, no inner margin.
              SizedBox(
                width: _tileW,
                height: (info.width > 0 && info.height > 0)
                    ? (_tileW * info.height / info.width).clamp(_tileW * 0.6, _thumbH).toDouble()
                    : _thumbH,
                child: FileThumb(
                  path: info.thumb,
                  version: stamp,
                  radius: 16,
                  placeholder: DecoratedBox(
                    decoration: BoxDecoration(
                      color: cs.surfaceContainerHighest.withValues(alpha: 0.35),
                      borderRadius: BorderRadius.circular(16),
                    ),
                    child: Center(child: AppIcon(AppIcons.image)),
                  ),
                ),
              ),
              const SizedBox(height: 8),
              Text(
                info.name,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontSize: 13.5, fontWeight: FontWeight.w600),
              ),
              if (info.width > 0 && info.height > 0)
                Text(
                  '${info.width.round()} × ${info.height.round()}',
                  maxLines: 1,
                  style: TextStyle(fontSize: 11, color: cs.onSurfaceVariant),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _UploadTile extends StatelessWidget {
  const _UploadTile({required this.onTap, required this.busy, required this.label});
  final VoidCallback onTap;
  final bool busy;
  final String label;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(right: 12),
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: busy ? null : onTap,
        child: SizedBox(
          width: _tileW,
          child: Column(
            children: [
              CustomPaint(
                painter: _DashedBorder(cs.primary),
                child: SizedBox(
                  width: _tileW,
                  height: _thumbH,
                  child: Center(
                    child: busy
                        ? const SizedBox(width: 28, height: 28, child: CircularProgressIndicator(strokeWidth: 3))
                        : AppIcon(AppIcons.fileUp),
                  ),
                ),
              ),
              const SizedBox(height: 8),
              // Scaled down instead of wrapped: with one line only, a wrap
              // (large system font, long label) would hide the last word.
              SizedBox(
                width: _tileW,
                child: FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Text(
                    label,
                    maxLines: 1,
                    softWrap: false,
                    style: TextStyle(fontSize: 13.5, fontWeight: FontWeight.w700, color: cs.primary),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _DashedBorder extends CustomPainter {
  _DashedBorder(this.color);
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final rr = RRect.fromRectAndRadius(Offset.zero & size, const Radius.circular(16)).deflate(1);
    final path = Path()..addRRect(rr);
    final paint = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.8
      ..color = color;
    for (final m in path.computeMetrics()) {
      var d = 0.0;
      while (d < m.length) {
        canvas.drawPath(m.extractPath(d, math.min(d + 7, m.length)), paint);
        d += 12;
      }
    }
  }

  @override
  bool shouldRepaint(_DashedBorder old) => old.color != color;
}
