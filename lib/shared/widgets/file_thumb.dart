import 'dart:io';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' show FilterQuality, Size;
import 'package:flutter/widgets.dart';
import '../../core/services/thumb_service.dart';

/// A preview picture read from a file (project / template `thumb.png`).
///
/// Why not `Image.file`: Flutter caches a file picture by its PATH, and a
/// thumbnail is rewritten in place every time a project is saved. The old
/// picture stayed alive in the image cache, so the preview was stale or stayed
/// empty. This widget reads the bytes itself, so it always shows what is on
/// disk right now. Pass a changing [version] (e.g. the save time) to make it
/// read the file again.
///
/// The picture FILLS the slot it is given edge to edge: no border, no margin,
/// no padding. Give it a slot that has the design's own shape and it is shown
/// exactly as the canvas looks. With a bounded width and an unbounded height
/// (a card in a scrolling column) the height follows the picture's own ratio.
/// When the file changes to ANOTHER path the old picture is dropped at once,
/// so a slot never shows the preview of a different design.
class FileThumb extends StatefulWidget {
  const FileThumb({
    super.key,
    required this.path,
    required this.placeholder,
    this.version,
    this.radius = 0,
  });

  final String path;
  final Widget placeholder;
  final Object? version;

  /// Corner radius the picture is clipped to (0 = square corners).
  final double radius;

  @override
  State<FileThumb> createState() => _FileThumbState();
}

class _FileThumbState extends State<FileThumb> {
  Uint8List? _bytes;
  Size? _px; // pixel size of the PNG (null = unknown)
  int _gen = 0;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void didUpdateWidget(FileThumb old) {
    super.didUpdateWidget(old);
    if (old.path != widget.path) {
      // another design: never keep showing the previous one while reading
      _bytes = null;
      _px = null;
      _load();
    } else if (old.version != widget.version) {
      _load();
    }
  }

  Future<void> _load() async {
    final gen = ++_gen;
    Uint8List? b;
    Size? px;
    try {
      final f = File(widget.path);
      if (await f.exists()) {
        final read = await f.readAsBytes();
        if (read.isNotEmpty) {
          b = read;
          final d = ThumbService.pngSizeOf(read);
          if (d != null) px = Size(d.w.toDouble(), d.h.toDouble());
        }
      }
    } catch (_) {}
    if (!mounted || gen != _gen) return;
    setState(() {
      _bytes = b;
      _px = px;
    });
  }

  @override
  Widget build(BuildContext context) {
    final b = _bytes;
    if (b == null) return widget.placeholder;
    final px = _px;
    return LayoutBuilder(builder: (context, box) {
      Widget broken() => widget.placeholder;
      final dpr = MediaQuery.maybeOf(context)?.devicePixelRatio ?? 1.0;
      final aspect = (px == null || px.height <= 0) ? null : px.width / px.height;

      // Size of the slot: the given one; an unbounded height follows the
      // picture's own ratio.
      double? w = box.hasBoundedWidth && box.maxWidth > 0 ? box.maxWidth : null;
      double? h = box.hasBoundedHeight && box.maxHeight > 0 ? box.maxHeight : null;
      if (w != null && h == null && aspect != null) h = w / aspect;
      if (w == null && h != null && aspect != null) w = h * aspect;

      if (w == null || h == null) {
        return ClipRRect(
          borderRadius: BorderRadius.circular(widget.radius),
          child: Image.memory(
            b,
            fit: BoxFit.cover,
            gaplessPlayback: true,
            filterQuality: FilterQuality.medium,
            errorBuilder: (_, __, ___) => broken(),
          ),
        );
      }
      // Decode no more pixels than the screen can show.
      final want = math.max(1, (w * dpr).ceil());
      return SizedBox(
        width: w,
        height: h,
        child: ClipRRect(
          borderRadius: BorderRadius.circular(widget.radius),
          child: Image.memory(
            b,
            width: w,
            height: h,
            fit: BoxFit.cover, // slot has the design's shape, so nothing is cut
            gaplessPlayback: true,
            filterQuality: FilterQuality.medium,
            cacheWidth: px != null && want < px.width ? want : null,
            errorBuilder: (_, __, ___) => broken(),
          ),
        ),
      );
    });
  }
}
