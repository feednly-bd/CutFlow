import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart' show FontLoader;
import 'package:path_provider/path_provider.dart';

/// Every uploaded font is registered under `myfont_<id>`; that string is what
/// `EditorElement.font` stores, so projects, Undo / Redo, Duplicate, auto-save
/// and Export keep working exactly like for the built-in fonts.
const String kUserFontPrefix = 'myfont_';

/// Biggest font file accepted (bytes).
const int kMaxUserFontBytes = 30 * 1024 * 1024;

/// One font the user uploaded ("My Fonts").
class UserFont {
  const UserFont({required this.id, required this.name, required this.file});

  /// Stable id made from the file CONTENT: uploading the same font again gives
  /// the same family, so layers that used it find it again.
  final String id;

  /// Name shown in the UI (taken from the file name).
  final String name;

  /// File name inside the `fonts` folder.
  final String file;

  /// Value stored in `EditorElement.font` and used as `TextStyle.fontFamily`.
  String get family => '$kUserFontPrefix$id';

  Map<String, dynamic> toJson() => {'id': id, 'name': name, 'file': file};

  static UserFont? fromJson(dynamic j) {
    if (j is! Map) return null;
    final id = j['id'], name = j['name'], file = j['file'];
    if (id is! String || name is! String || file is! String) return null;
    return UserFont(id: id, name: name, file: file);
  }
}

/// Thrown by [FontService.importFile]; [message] is shown to the user.
class FontImportException implements Exception {
  const FontImportException(this.message);
  final String message;

  @override
  String toString() => message;
}

/// True when [family] is the family of an uploaded font.
bool isUserFontFamily(String family) => family.startsWith(kUserFontPrefix);

/// `TextStyle.fontFamily` for an element's stored font: `null` = app default.
/// A font that was removed from "My Fonts" falls back to the default font.
String? resolveFontFamily(String font) {
  if (font == 'default') return null;
  if (isUserFontFamily(font) && !FontService.instance.hasFamily(font)) return null;
  return font;
}

/// Checks the first bytes: TrueType (`0x00010000` / `true`) or OpenType (`OTTO`).
bool looksLikeFont(Uint8List b) {
  if (b.length < 12) return false;
  final tag = (b[0] << 24) | (b[1] << 16) | (b[2] << 8) | b[3];
  return tag == 0x00010000 || tag == 0x4F54544F || tag == 0x74727565;
}

/// 16-hex-digit id made from the file content.
String fontIdFor(Uint8List bytes) {
  var h1 = 0x811c9dc5;
  var h2 = 0x050c5d1f;
  for (final v in bytes) {
    h1 = ((h1 ^ v) * 0x01000193) & 0xFFFFFFFF;
    h2 = ((h2 * 31) + v) & 0xFFFFFFFF;
  }
  String hex(int n) => n.toRadixString(16).padLeft(8, '0');
  return '${hex(h1)}${hex(h2)}';
}

/// "My_Cool-Font.ttf" -> "My Cool Font".
String fontDisplayName(String path) {
  var n = path.split(RegExp(r'[\\/]')).last;
  final dot = n.lastIndexOf('.');
  if (dot > 0) n = n.substring(0, dot);
  n = n.replaceAll(RegExp(r'[_\-]+'), ' ').trim();
  return n.isEmpty ? 'Font' : n;
}

/// The user's own fonts: copied into `<documents>/fonts/`, listed in
/// `fonts/index.json` and registered with Flutter's [FontLoader] at start-up.
class FontService extends ChangeNotifier {
  /// Goes up whenever the fonts change, so cached text drawings are made again.
  int revision = 0;

  @override
  void notifyListeners() {
    revision++;
    super.notifyListeners();
  }

  FontService._();
  static final FontService instance = FontService._();

  final List<UserFont> _fonts = [];
  List<UserFont> get fonts => List.unmodifiable(_fonts);

  bool hasFamily(String family) => _fonts.any((f) => f.family == family);

  UserFont? byFamily(String family) {
    for (final f in _fonts) {
      if (f.family == family) return f;
    }
    return null;
  }

  Future<Directory> _dir() async {
    final d = await getApplicationDocumentsDirectory();
    final fonts = Directory('${d.path}/fonts');
    await fonts.create(recursive: true);
    return fonts;
  }

  /// Full path of the file of [font] (used when a template is packed into a ZIP).
  Future<String> filePathOf(UserFont font) async => '${(await _dir()).path}/${font.file}';

  Future<void> _saveIndex(Directory dir) async {
    await File('${dir.path}/index.json')
        .writeAsString(jsonEncode([for (final f in _fonts) f.toJson()]));
  }

  Future<bool> _register(UserFont f, Uint8List bytes) async {
    try {
      final loader = FontLoader(f.family)..addFont(Future.value(ByteData.sublistView(bytes)));
      await loader.load();
      return true;
    } catch (_) {
      return false;
    }
  }

  /// Registers every saved font. Call once before `runApp`. Never throws.
  Future<void> load() async {
    try {
      final dir = await _dir();
      final idx = File('${dir.path}/index.json');
      if (!await idx.exists()) return;
      final raw = jsonDecode(await idx.readAsString());
      if (raw is! List) return;
      _fonts.clear();
      for (final j in raw) {
        final f = UserFont.fromJson(j);
        if (f == null) continue;
        final file = File('${dir.path}/${f.file}');
        if (!await file.exists()) continue;
        if (await _register(f, await file.readAsBytes())) _fonts.add(f);
      }
      notifyListeners();
    } catch (_) {}
  }

  /// Copies the font file at [srcPath] into the app and registers it.
  /// Uploading a font that is already there returns the existing one.
  /// Throws [FontImportException] with a readable message.
  Future<UserFont> importFile(String srcPath) async {
    final lower = srcPath.toLowerCase();
    final ext = lower.endsWith('.otf') ? '.otf' : (lower.endsWith('.ttf') ? '.ttf' : null);
    if (ext == null) {
      throw const FontImportException('Only .ttf or .otf font files are supported');
    }
    final src = File(srcPath);
    if (!await src.exists()) {
      throw const FontImportException('File not found');
    }
    if (await src.length() > kMaxUserFontBytes) {
      throw const FontImportException('Font file is too large (max 30 MB)');
    }
    final bytes = await src.readAsBytes();
    if (!looksLikeFont(bytes)) {
      throw const FontImportException('This is not a valid font file');
    }
    final id = fontIdFor(bytes);
    for (final f in _fonts) {
      if (f.id == id) return f;
    }
    final dir = await _dir();
    final font = UserFont(id: id, name: fontDisplayName(srcPath), file: '$id$ext');
    final dest = File('${dir.path}/${font.file}');
    await dest.writeAsBytes(bytes, flush: true);
    if (!await _register(font, bytes)) {
      try {
        await dest.delete();
      } catch (_) {}
      throw const FontImportException('Could not load the font');
    }
    _fonts.add(font);
    await _saveIndex(dir);
    notifyListeners();
    return font;
  }

  /// Removes [font] from My Fonts. Text that used it shows the default font.
  Future<void> remove(UserFont font) async {
    _fonts.removeWhere((f) => f.id == font.id);
    notifyListeners();
    try {
      final dir = await _dir();
      final file = File('${dir.path}/${font.file}');
      if (await file.exists()) await file.delete();
      await _saveIndex(dir);
    } catch (_) {}
  }
}
