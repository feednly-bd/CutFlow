import 'dart:convert';
import 'dart:io';
import 'package:flutter/foundation.dart' show visibleForTesting;
import 'package:path_provider/path_provider.dart';
import '../models/project_model.dart';
import '../utils/id_generator.dart';
import '../utils/legacy_names.dart';

/// Projects are stored as editable JSON + copied source images (non-destructive).
///
/// Layout: `<documents>/projects/<id>/{project.json, thumb.png, assets/}`.
class StorageService {
  StorageService._();

  static Directory? _root;

  /// Tests point the projects folder at a temporary directory.
  @visibleForTesting
  static set rootOverride(Directory? d) => _root = d;

  static Future<Directory> root() async {
    if (_root != null) return _root!;
    final d = await getApplicationDocumentsDirectory();
    final r = Directory('${d.path}/projects');
    await r.create(recursive: true);
    _root = r;
    return r;
  }

  /// Creates a new empty project folder and returns its path.
  static Future<String> createProjectDir(String id) async {
    final r = await root();
    final dir = '${r.path}/$id';
    await Directory('$dir/assets').create(recursive: true);
    return dir;
  }

  static Future<List<ProjectInfo>> list() async {
    final r = await root();
    final out = <ProjectInfo>[];
    await for (final ent in r.list()) {
      if (ent is! Directory) continue;
      final f = File('${ent.path}/project.json');
      if (!await f.exists()) continue;
      try {
        final j = jsonDecode(await f.readAsString()) as Map<String, dynamic>;
        var stamp = 0;
        try {
          final t = File('${ent.path}/thumb.png');
          if (await t.exists()) stamp = (await t.lastModified()).millisecondsSinceEpoch;
        } catch (_) {}
        var blank = false;
        try {
          blank = Project.fromJson(j).isBlank;
        } catch (_) {}
        out.add(ProjectInfo(
          blank: blank,
          id: j['id'] as String,
          name: modernizeLegacyName(j['name'] as String),
          updated: DateTime.parse(j['updated'] as String),
          dir: ent.path,
          thumbStamp: stamp,
          saved: (j['saved'] as bool?) ?? false,
          created: DateTime.tryParse(j['created'] as String? ?? ''),
        ));
      } catch (_) {}
    }
    // One entry per project: if several folders carry the same project id
    // (a stray copy), only the most recently edited one is shown.
    final byId = <String, ProjectInfo>{};
    for (final i in out) {
      final old = byId[i.id];
      if (old == null || i.updated.isAfter(old.updated)) byId[i.id] = i;
    }
    final unique = byId.values.toList()..sort((a, b) => b.updated.compareTo(a.updated));
    return unique;
  }

  static Future<Project> readProject(String dir) async {
    final j = jsonDecode(await File('$dir/project.json').readAsString()) as Map<String, dynamic>;
    return Project.fromJson(j);
  }

  // Saves of one folder run one after the other (auto-save + Back/Exit can
  // overlap), so a project file is never written by two saves at once.
  static final Map<String, Future<void>> _writing = {};

  /// Writes `project.json` (also bumps `updated`). Saving ALWAYS updates the
  /// project in its own folder - it never creates another project.
  static Future<void> writeProject(String dir, Project project) {
    final prev = _writing[dir] ?? Future<void>.value();
    final next = prev.catchError((_) {}).then((_) async {
      project.updated = DateTime.now();
      final tmp = File('$dir/project.json.tmp');
      await tmp.writeAsString(jsonEncode(project.toJson()), flush: true);
      await tmp.rename('$dir/project.json');
    });
    _writing[dir] = next;
    return next.whenComplete(() {
      if (identical(_writing[dir], next)) _writing.remove(dir);
    });
  }

  /// Marks a project saved / not saved without touching its `updated` time
  /// (the order of the history stays as it is).
  static Future<void> setSaved(String dir, bool saved) => _patch(dir, {'saved': saved});

  /// Renames a project without touching its `updated` time.
  static Future<void> setName(String dir, String name) => _patch(dir, {'name': name});

  static Future<void> _patch(String dir, Map<String, dynamic> values) {
    final prev = _writing[dir] ?? Future<void>.value();
    final next = prev.catchError((_) {}).then((_) async {
      final f = File('$dir/project.json');
      final j = jsonDecode(await f.readAsString()) as Map<String, dynamic>;
      j.addAll(values);
      final tmp = File('$dir/project.json.tmp');
      await tmp.writeAsString(jsonEncode(j), flush: true);
      await tmp.rename('$dir/project.json');
    });
    _writing[dir] = next;
    return next.whenComplete(() {
      if (identical(_writing[dir], next)) _writing.remove(dir);
    });
  }

  static Future<void> writeThumb(String dir, List<int> pngBytes) async {
    // Written to a temporary file first: a preview is never read half-written.
    final tmp = File('$dir/thumb.png.tmp');
    await tmp.writeAsBytes(pngBytes, flush: true);
    await tmp.rename('$dir/thumb.png');
  }

  static Future<void> delete(String dir) async {
    final d = Directory(dir);
    if (await d.exists()) await d.delete(recursive: true);
  }

  /// Copies every file under [from] into [to] (folders are created as needed).
  /// [skip] gets the path relative to [from] (starting with `/`); true = leave it out.
  static Future<void> copyDir(String from, String to, {bool Function(String rel)? skip}) async {
    await Directory(to).create(recursive: true);
    await for (final ent in Directory(from).list(recursive: true)) {
      final rel = ent.path.substring(from.length).replaceAll('\\', '/');
      if (skip != null && skip(rel)) continue;
      if (ent is Directory) {
        await Directory('$to$rel').create(recursive: true);
      } else if (ent is File) {
        await File('$to$rel').parent.create(recursive: true);
        await ent.copy('$to$rel');
      }
    }
  }

  static Future<void> duplicate(String dir) async {
    final r = await root();
    final id = uid();
    final nd = '${r.path}/$id';
    await copyDir(dir, nd);
    final f = File('$nd/project.json');
    final j = jsonDecode(await f.readAsString()) as Map<String, dynamic>;
    j['id'] = id;
    j['name'] = '${j['name']} (copy)';
    j['updated'] = DateTime.now().toIso8601String();
    j['created'] = DateTime.now().toIso8601String();
    j['saved'] = false; // a copy starts unsaved
    await f.writeAsString(jsonEncode(j));
  }

  /// Folder where exported images are written.
  static Future<Directory> exportsDir() async {
    final docs = await getApplicationDocumentsDirectory();
    final out = Directory('${docs.path}/exports');
    await out.create(recursive: true);
    return out;
  }
}
