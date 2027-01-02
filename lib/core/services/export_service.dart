import 'dart:io';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import 'package:flutter/foundation.dart';
import 'package:flutter_image_compress/flutter_image_compress.dart';
import 'package:image/image.dart' as imglib;
import '../models/project_model.dart';
import '../utils/constants.dart';
import 'render_service.dart';
import 'storage_service.dart';

enum ExportFormat { png, jpg, webp }

Uint8List _encodeJpg(Map<String, dynamic> a) {
  // rawRgba is premultiplied: adding (255 - alpha) puts the picture on white,
  // as JPG has no transparency.
  final px = a['bytes'] as Uint8List;
  for (var i = 0; i < px.length; i += 4) {
    final add = 255 - px[i + 3];
    if (add == 0) continue;
    for (var c = 0; c < 3; c++) {
      final v = px[i + c] + add;
      px[i + c] = v > 255 ? 255 : v;
    }
    px[i + 3] = 255;
  }
  final image = imglib.Image.fromBytes(
    width: a['w'] as int,
    height: a['h'] as int,
    bytes: (a['bytes'] as Uint8List).buffer,
    numChannels: 4,
  );
  return Uint8List.fromList(imglib.encodeJpg(image, quality: a['q'] as int));
}

/// Renders a project to PNG / JPG / WEBP and writes it to the exports folder.
class ExportService {
  ExportService._();

  /// Pixel scale for a [longSide] choice (0 = canvas size), within the limit.
  static double scaleFor(Project p, double longSide) {
    final side = math.max(p.cw, p.ch);
    final ps = longSide > 0 ? longSide / side : 1.0;
    return side * ps > kMaxExportSide ? kMaxExportSide / side : ps;
  }

  /// longSide = 0 keeps the canvas size (1x). Returns the written file path.
  static Future<String> export(
    Project p,
    String assetsDir, {
    required ExportFormat format,
    required double longSide,
    int quality = 90,
  }) async {
    final rendered = await renderProject(p, assetsDir, scaleFor(p, longSide));
    Uint8List bytes;
    if (format == ExportFormat.jpg) {
      final raw = await rendered.toByteData(format: ui.ImageByteFormat.rawRgba);
      bytes = await compute(_encodeJpg, <String, dynamic>{
        'bytes': raw!.buffer.asUint8List(),
        'w': rendered.width,
        'h': rendered.height,
        'q': quality,
      });
    } else {
      bytes = await encodePng(rendered);
      if (format == ExportFormat.webp) {
        // minWidth / minHeight = the full size, so nothing is scaled down.
        bytes = await FlutterImageCompress.compressWithList(
          bytes,
          format: CompressFormat.webp,
          quality: quality,
          minWidth: rendered.width,
          minHeight: rendered.height,
        );
      }
    }
    rendered.dispose();
    final out = await StorageService.exportsDir();
    final stamp = DateTime.now().millisecondsSinceEpoch;
    final path = '${out.path}/pixelor_$stamp.${format.name}';
    await File(path).writeAsBytes(bytes);
    return path;
  }
}
