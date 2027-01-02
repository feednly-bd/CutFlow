import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';
import '../../core/models/project_model.dart';
import '../../core/services/font_service.dart';
import '../../core/services/storage_service.dart';
import '../../core/services/thumb_service.dart';
import '../../core/utils/id_generator.dart';
import 'default_templates.dart';
import 'template_crypto.dart';
import 'template_zip.dart';

/// One saved template. A template is a COMPLETE copy of a project:
/// `<documents>/templates/<id>/{template.json, project.json, thumb.png, assets/, fonts/}`.
class TemplateInfo {
  TemplateInfo({
    required this.id,
    required this.name,
    required this.created,
    required this.dir,
    required this.width,
    required this.height,
  });

  final String id;
  final String name;
  final DateTime created;
  final String dir;

  /// Canvas size of the template's project.
  final double width, height;

  String get thumb => '$dir/thumb.png';
}

/// Thrown with a readable message (shown to the user).
class TemplateException implements Exception {
  const TemplateException(this.message);
  final String message;

  @override
  String toString() => message;
}

/// The templates of the app. Everything a template needs lives inside its own
/// folder, so it is independent of the project it was made from: the project
/// can be edited or deleted later and the template stays exactly as it was.
class TemplateStore extends ChangeNotifier {
  TemplateStore._();
  static final TemplateStore instance = TemplateStore._();

  Directory? _root;

  /// Tests point the store at a temporary folder.
  @visibleForTesting
  set rootOverride(Directory? d) => _root = d;

  Future<Directory> root() async {
    final r = _root;
    if (r != null) {
      await r.create(recursive: true);
      return r;
    }
    final d = await getApplicationDocumentsDirectory();
    final dir = Directory('${d.path}/templates');
    await dir.create(recursive: true);
    // The old template system (built-in templates + custom_templates.json) is gone.
    try {
      final old = File('${d.path}/custom_templates.json');
      if (await old.exists()) await old.delete();
    } catch (_) {}
    return _root = dir;
  }

  // ---------------------------------------------------------------- list

  /// Every template, newest first.
  Future<List<TemplateInfo>> list() async {
    final r = await root();
    final out = <TemplateInfo>[];
    await for (final ent in r.list()) {
      if (ent is! Directory) continue;
      final info = await _read(ent.path);
      if (info != null) out.add(info);
    }
    out.sort((a, b) => b.created.compareTo(a.created));
    return out;
  }

  Future<TemplateInfo?> _read(String dir) async {
    try {
      final meta = File('$dir/$kTemplateMetaFile');
      if (!await meta.exists() || !await File('$dir/project.json').exists()) return null;
      final j = jsonDecode(await meta.readAsString()) as Map<String, dynamic>;
      return TemplateInfo(
        id: j['id'] as String,
        name: (j['name'] as String?) ?? 'Template',
        created: DateTime.tryParse(j['created'] as String? ?? '') ?? DateTime.now(),
        dir: dir,
        width: (j['w'] as num?)?.toDouble() ?? 0,
        height: (j['h'] as num?)?.toDouble() ?? 0,
      );
    } catch (_) {
      return null;
    }
  }

  /// A picture file inside `assets/` belongs to the design only when its name
  /// appears in `project.json` (layer, mask, texture or photo background).
  /// Pictures left behind by editing (replaced, erased, cropped copies) do not.
  static bool _isUsedAsset(String projectJson, String rel) =>
      !rel.startsWith('/assets/') || projectJson.contains(rel.substring('/assets/'.length));

  Future<void> _writeMeta(String dir, String id, String name, Project p) async {
    await File('$dir/$kTemplateMetaFile').writeAsString(jsonEncode({
      'id': id,
      'name': name,
      'created': DateTime.now().toIso8601String(),
      'w': p.cw,
      'h': p.ch,
    }));
  }

  // ---------------------------------------------------------------- defaults

  /// The built-in templates (see `default_templates.dart`). Each one is written
  /// to `<documents>/default_templates/<id>/` the first time it is needed, in
  /// the same layout as a user template, so [createProject] works on it as is.
  /// They are kept apart from [list], so users can neither remove nor
  /// download-and-lose them.
  Future<List<TemplateInfo>> defaults() async {
    final base = '${(await root()).parent.path}/default_templates';
    await _removeRetiredDefaults(base);
    final out = <TemplateInfo>[];
    for (final d in kDefaultTemplates) {
      final dir = '$base/${d.id}';
      try {
        var info = await _read(dir);
        if (info == null) {
          await StorageService.delete(dir);
          await Directory('$dir/assets').create(recursive: true);
          final p = d.build();
          await File('$dir/project.json').writeAsString(jsonEncode(p.toJson()));
          await _ensureThumb(dir);
          await File('$dir/$kTemplateMetaFile').writeAsString(jsonEncode({
            'id': d.id,
            'name': d.name,
            'created': DateTime.fromMillisecondsSinceEpoch(0).toIso8601String(),
            'w': p.cw,
            'h': p.ch,
          }));
          info = await _read(dir);
        } else if (!await File('$dir/thumb.png').exists()) {
          // The preview could not be drawn the first time: try again now.
          await _ensureThumb(dir);
        }
        if (info != null) out.add(info);
      } catch (_) {
        // one default that cannot be built must not hide the others
      }
    }
    return out;
  }

  /// Deletes the written copies of built-in designs that no longer exist (an
  /// update replaced them). Projects made from them are separate and stay.
  Future<void> _removeRetiredDefaults(String base) async {
    try {
      final dir = Directory(base);
      if (!await dir.exists()) return;
      final ids = {for (final d in kDefaultTemplates) d.id};
      await for (final ent in dir.list()) {
        if (ent is! Directory) continue;
        final name = ent.path.replaceAll('\\', '/').split('/').last;
        if (!ids.contains(name)) await StorageService.delete(ent.path);
      }
    } catch (_) {
      // leftovers are harmless
    }
  }

  // ---------------------------------------------------------------- add

  /// Home > Project History > 3-dot > Add to Templates: saves a complete copy of
  /// the project in [projectDir] (canvas, background, every layer, pictures,
  /// custom fonts) as a new template.
  Future<TemplateInfo> addFromProject(String projectDir) async {
    final Project p;
    final String json;
    try {
      json = await File('$projectDir/project.json').readAsString();
      p = Project.fromJson(jsonDecode(json) as Map<String, dynamic>);
    } catch (_) {
      throw const TemplateException('This project could not be read');
    }
    final r = await root();
    final id = uid();
    final dir = '${r.path}/$id';
    try {
      await StorageService.copyDir(projectDir, dir, skip: (rel) =>
            rel.startsWith('/fonts') || rel == '/$kTemplateMetaFile' || rel == '/thumb.png' || !_isUsedAsset(json, rel));
      await Directory('$dir/assets').create(recursive: true);
      await _bundleFonts(dir, json);
      // The preview is drawn from the project as it is NOW (the project's own
      // thumb.png can be older than its last auto-save). Only when drawing
      // fails, the project's existing preview is used instead.
      await _ensureThumb(dir);
      if (!await File('$dir/thumb.png').exists()) {
        final old = File('$projectDir/thumb.png');
        if (await old.exists()) await old.copy('$dir/thumb.png');
      }
      await _writeMeta(dir, id, p.name, p);
    } catch (_) {
      await StorageService.delete(dir);
      throw const TemplateException('Could not add the project to Templates');
    }
    notifyListeners();
    return (await _read(dir))!;
  }

  // ---------------------------------------------------------------- remove

  Future<void> remove(TemplateInfo t) async {
    await StorageService.delete(t.dir);
    notifyListeners();
  }

  // ---------------------------------------------------------------- use

  /// Makes a NEW project from the template and returns its folder. The template
  /// itself is never touched, so it can be used again and again.
  Future<String> createProject(TemplateInfo t) async {
    await _ensureFonts(t.dir);
    final r = await StorageService.root();
    final id = uid();
    final nd = '${r.path}/$id';
    try {
      await StorageService.copyDir(
        t.dir,
        nd,
        skip: (rel) => rel == '/$kTemplateMetaFile' || rel.startsWith('/fonts'),
      );
      await Directory('$nd/assets').create(recursive: true);
      final f = File('$nd/project.json');
      final j = jsonDecode(await f.readAsString()) as Map<String, dynamic>;
      j['id'] = id;
      j['name'] = t.name;
      j['updated'] = DateTime.now().toIso8601String();
      j['created'] = DateTime.now().toIso8601String();
      j['saved'] = false;
      await f.writeAsString(jsonEncode(j));
    } catch (_) {
      await StorageService.delete(nd);
      throw const TemplateException('Could not open the template');
    }
    return nd;
  }

  // ---------------------------------------------------------------- ZIP out

  /// The whole template as a SECURE package (`.pixelor`, AES-256-GCM): design,
  /// every layer and setting, pictures and custom fonts. Nothing is simplified
  /// or left out, and nothing in the file can be opened or extracted outside
  /// the app (see `template_crypto.dart`).
  Future<Uint8List> exportPackage(TemplateInfo t) async =>
      sealTemplatePackage(await exportZip(t));

  /// The plain ZIP payload that [exportPackage] encrypts. It is only held in
  /// memory and is never written to the device's storage.
  @visibleForTesting
  Future<Uint8List> exportZip(TemplateInfo t) async {
    String projectJson = '';
    try {
      projectJson = await File('${t.dir}/project.json').readAsString();
      await _bundleFonts(t.dir, projectJson);
    } catch (_) {}
    // Only what rebuilds the design: project.json (every layer, colour, text
    // and setting), the pictures it uses and its custom fonts. No preview
    // picture (drawn again on upload), no unused pictures, no editing history.
    final files = <String, String>{};
    final base = t.dir.replaceAll('\\', '/');
    await for (final ent in Directory(t.dir).list(recursive: true)) {
      if (ent is! File) continue;
      final rel = ent.path.replaceAll('\\', '/').substring(base.length + 1);
      if (isAllowedTemplatePath(rel) && _isUsedAsset(projectJson, '/$rel')) files[rel] = ent.path;
    }
    final marker = utf8.encode(jsonEncode({
      'pixelor_template': true,
      'name': t.name,
      'w': t.width,
      'h': t.height,
    }));
    return zipFiles(files, {kTemplateMarkerFile: Uint8List.fromList(marker)});
  }

  // ---------------------------------------------------------------- ZIP in

  /// Whether an old, unencrypted template ZIP (made before the secure format)
  /// may still be uploaded. It is converted to a normal template on upload and
  /// downloaded as a secure package from then on. Set to false to accept
  /// `.pixelor` packages only.
  static const bool allowLegacyZipUpload = true;

  /// Uploads a template package. The template is added exactly as it was
  /// saved: same canvas, background, layers, pictures and fonts.
  Future<TemplateInfo> importPackage(Uint8List bytes) async {
    if (bytes.length > kMaxTemplateZipBytes) {
      throw const TemplateException('This template file is too large');
    }
    if (isTemplatePackage(bytes)) {
      try {
        return await importZip(await openTemplatePackage(bytes));
      } on TemplatePackageException catch (e) {
        throw TemplateException(e.error == TemplatePackageError.unsupportedVersion
            ? 'This template needs a newer version of PixeLor'
            : 'This template file is damaged or has been changed');
      }
    }
    if (!allowLegacyZipUpload) {
      throw const TemplateException('This is not a PixeLor template file');
    }
    return importZip(bytes);
  }

  /// Unpacks a plain ZIP payload into a new template (used by [importPackage]).
  @visibleForTesting
  Future<TemplateInfo> importZip(Uint8List bytes) async {
    if (bytes.length > kMaxTemplateZipBytes) {
      throw const TemplateException('This template file is too large');
    }
    final r = await root();
    final id = uid();
    final dir = '${r.path}/$id';
    final res = await unzipTemplate(bytes, dir);
    if (!res.ok) {
      await StorageService.delete(dir);
      throw TemplateException(res.error!);
    }
    try {
      final p = Project.fromJson(
        jsonDecode(await File('$dir/project.json').readAsString()) as Map<String, dynamic>,
      );
      var name = p.name;
      final mf = File('$dir/$kTemplateMarkerFile');
      if (await mf.exists()) {
        try {
          final m = jsonDecode(await mf.readAsString());
          final n = (m is Map ? m['name'] : null);
          if (n is String && n.trim().isNotEmpty) name = n.trim();
        } catch (_) {}
        await mf.delete();
      }
      await Directory('$dir/assets').create(recursive: true);
      await _ensureFonts(dir);
      await _ensureThumb(dir);
      await _writeMeta(dir, id, name, p);
    } catch (_) {
      await StorageService.delete(dir);
      throw const TemplateException('The project data inside this ZIP is damaged');
    }
    notifyListeners();
    return (await _read(dir))!;
  }

  // ---------------------------------------------------------------- fonts

  static final RegExp _fontFamily = RegExp(r'myfont_[0-9a-f]{16}');

  /// Copies every custom font used in [projectJson] into `<dir>/fonts/` and
  /// keeps their names in `fonts/index.json`.
  Future<void> _bundleFonts(String dir, String projectJson) async {
    final families = {for (final m in _fontFamily.allMatches(projectJson)) m.group(0)!};
    if (families.isEmpty) return;
    final fontsDir = Directory('$dir/fonts');
    final idx = File('${fontsDir.path}/index.json');
    final names = <String, String>{};
    if (await idx.exists()) {
      try {
        final raw = jsonDecode(await idx.readAsString());
        if (raw is Map) raw.forEach((k, v) => names['$k'] = '$v');
      } catch (_) {}
    }
    var changed = false;
    for (final fam in families) {
      final font = FontService.instance.byFamily(fam);
      if (font == null) continue;
      final dest = File('${fontsDir.path}/${font.file}');
      if (await dest.exists()) continue;
      final src = File(await FontService.instance.filePathOf(font));
      if (!await src.exists()) continue;
      await fontsDir.create(recursive: true);
      await src.copy(dest.path);
      names[font.file] = font.name;
      changed = true;
    }
    if (changed) await idx.writeAsString(jsonEncode(names));
  }

  /// Registers the fonts packed in `<dir>/fonts/` (uploading the same font
  /// twice just returns the existing one, so this is safe to repeat).
  Future<void> _ensureFonts(String dir) async {
    final fontsDir = Directory('$dir/fonts');
    if (!await fontsDir.exists()) return;
    final names = <String, String>{};
    final idx = File('${fontsDir.path}/index.json');
    if (await idx.exists()) {
      try {
        final raw = jsonDecode(await idx.readAsString());
        if (raw is Map) raw.forEach((k, v) => names['$k'] = '$v');
      } catch (_) {}
    }
    Directory? tmp;
    await for (final ent in fontsDir.list()) {
      if (ent is! File) continue;
      final file = ent.path.replaceAll('\\', '/').split('/').last;
      final lower = file.toLowerCase();
      final ext = lower.endsWith('.otf') ? '.otf' : (lower.endsWith('.ttf') ? '.ttf' : null);
      if (ext == null) continue;
      try {
        tmp ??= await (await getTemporaryDirectory()).createTemp('pixelor_font_');
        final shown = (names[file] ?? file).replaceAll(RegExp(r'[\\/:*?"<>|]'), '_');
        final tmpFile = File('${tmp.path}/$shown${shown.toLowerCase().endsWith(ext) ? '' : ext}');
        await ent.copy(tmpFile.path);
        await FontService.instance.importFile(tmpFile.path);
      } catch (_) {
        // a font that cannot be loaded must not block the template
      }
    }
    if (tmp != null) {
      try {
        await tmp.delete(recursive: true);
      } catch (_) {}
    }
  }

  // ---------------------------------------------------------------- thumb

  /// A template needs a preview picture; draw one when there is none.
  Future<void> _ensureThumb(String dir) async {
    if (await File('$dir/thumb.png').exists()) return;
    await ThumbService.regenerate(dir);
  }

  /// Before the template list is shown: every preview that is damaged, of the
  /// wrong size (another canvas) or older than its design is drawn again from
  /// the design itself. Returns, per template id, when its preview was last
  /// written, so a redrawn one is read again by the screen.
  Future<Map<String, int>> prepareThumbs(List<TemplateInfo> items) async {
    final out = <String, int>{};
    for (final t in items) {
      try {
        if (!await ThumbService.isCurrent(t.dir)) {
          await _ensureFonts(t.dir); // custom fonts must be known to draw the text
          await ThumbService.regenerate(t.dir);
        }
        final f = File(t.thumb);
        if (await f.exists()) out[t.id] = (await f.lastModified()).millisecondsSinceEpoch;
      } catch (_) {
        // one preview that cannot be drawn must not hide the others
      }
    }
    return out;
  }
}
