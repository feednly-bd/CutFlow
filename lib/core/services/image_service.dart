import 'dart:io';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import '../interfaces/element_extension.dart';
import '../models/editor_element_model.dart';
import '../models/project_model.dart';
import '../utils/id_generator.dart';

/// Decoded image cache. Original files are never modified.
class ImageStore {
  static final Map<String, ui.Image> _cache = {};

  static ui.Image? get(String path) => _cache[path];

  /// Forgets one cached picture (e.g. a gallery file that was only previewed).
  static void evict(String path) => _cache.remove(path);

  /// Registers an image that was produced in memory (Eraser / Erase Color).
  static void put(String path, ui.Image image) => _cache[path] = image;

  /// Drops every cached image except [keep]. Edited images are large, so the
  /// cache must not grow with every step; images needed again (Undo) are
  /// reloaded from disk by [preloadImages].
  static void retainOnly(Set<String> keep) => _cache.removeWhere((k, _) => !keep.contains(k));

  static Future<ui.Image?> load(String path, {int maxSide = 2560}) async {
    final cached = _cache[path];
    if (cached != null) return cached;
    final f = File(path);
    if (!await f.exists()) return null;
    final bytes = await f.readAsBytes();
    final buffer = await ui.ImmutableBuffer.fromUint8List(bytes);
    final desc = await ui.ImageDescriptor.encoded(buffer);
    final longest = math.max(desc.width, desc.height);
    int? tw;
    int? th;
    if (longest > maxSide) {
      final k = maxSide / longest;
      tw = (desc.width * k).round();
      th = (desc.height * k).round();
    }
    final codec = await desc.instantiateCodec(targetWidth: tw, targetHeight: th);
    final frame = await codec.getNextFrame();
    desc.dispose();
    buffer.dispose();
    _cache[path] = frame.image;
    return frame.image;
  }
}

/// Image layers always have a file; a shape has one only when a picture was
/// put inside it (Shape > Crop).
bool _usesFile(EditorElement e) =>
    e.type == ElementType.image || (e.type == ElementType.shape && e.file.isNotEmpty);

Future<void> preloadImages(Project p, String assetsDir) async {
  for (final e in p.elements) {
    if (_usesFile(e)) {
      await ImageStore.load('$assetsDir/${e.file}');
    }
    // Files owned by add-ons (the Mask tool's mask picture).
    for (final f in ElementExtensionRegistry.filesFor(e)) {
      await ImageStore.load('$assetsDir/$f');
    }
  }
  if (p.bgKind == kBgPhoto && p.bgRef != null) {
    await ImageStore.load('$assetsDir/${p.bgRef}');
  }
}

/// Result of copying a picked photo into a project's assets folder.
class ImportedImage {
  const ImportedImage({required this.fileName, required this.width, required this.height});
  final String fileName;
  final int width;
  final int height;
}

/// Copies [srcPath] into [assetsDir] (originals are never modified) and
/// decodes it. Returns null when the file cannot be decoded.
Future<ImportedImage?> importImageFile(String srcPath, String assetsDir) async {
  await Directory(assetsDir).create(recursive: true);
  final dot = srcPath.lastIndexOf('.');
  var ext = dot >= 0 ? srcPath.substring(dot) : '.jpg';
  if (ext.length > 6) ext = '.jpg';
  final name = '${uid()}$ext';
  final dest = '$assetsDir/$name';
  await File(srcPath).copy(dest);
  final img = await ImageStore.load(dest);
  if (img == null) return null;
  return ImportedImage(fileName: name, width: img.width, height: img.height);
}

/// Paths of every image the project currently needs (layers + photo background).
Set<String> referencedImagePaths(Project p, String assetsDir) {
  final out = <String>{};
  for (final e in p.elements) {
    if (_usesFile(e)) out.add('$assetsDir/${e.file}');
    for (final f in ElementExtensionRegistry.filesFor(e)) {
      out.add('$assetsDir/$f');
    }
  }
  if (p.bgKind == kBgPhoto && p.bgRef != null) out.add('$assetsDir/${p.bgRef}');
  return out;
}

/// Encodes [image] as PNG (keeps transparency) and writes it to [path].
Future<void> writePngImage(ui.Image image, String path) async {
  final data = await image.toByteData(format: ui.ImageByteFormat.png);
  if (data == null) throw StateError('PNG encode failed');
  await File(path).writeAsBytes(Uint8List.view(data.buffer, data.offsetInBytes, data.lengthInBytes));
}
