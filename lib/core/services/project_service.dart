import 'dart:io';
import 'dart:math' as math;
import '../models/project_model.dart';
import '../utils/constants.dart';
import '../utils/id_generator.dart';
import 'image_service.dart';
import 'storage_service.dart';
import 'thumb_service.dart';

/// A project together with the folder it lives in.
typedef OpenedProject = ({Project project, String dir});

/// Project management: create, open, list, duplicate, delete.
class ProjectService {
  ProjectService._();

  /// Folders of the projects that are open right now: never removed, even
  /// while they are still blank.
  static final Set<String> _inUse = {};

  static void hold(String dir) => _inUse.add(dir);

  static void release(String dir) => _inUse.remove(dir);

  /// Project History: blank canvases are never listed, and those no longer
  /// open are deleted. Also keeps the limit of unsaved projects.
  static Future<List<ProjectInfo>> history() async {
    final out = <ProjectInfo>[];
    for (final i in await StorageService.list()) {
      if (!i.blank || i.saved) {
        out.add(i);
      } else if (!_inUse.contains(i.dir)) {
        await _tryDelete(i.dir);
      }
    }
    final removed = await _trim(out);
    out.removeWhere((i) => removed.contains(i.dir));
    if (await _nameApart(out)) return _visible();
    return out;
  }

  static Future<List<ProjectInfo>> _visible() async =>
      (await StorageService.list()).where((i) => !i.blank || i.saved).toList();

  /// Gives every project in [items] its own name: old "New Project" entries get
  /// a number, and of two equal names the newer one gets " 2", " 3"...
  /// Returns true when something was renamed.
  static Future<bool> _nameApart(List<ProjectInfo> items) async {
    final taken = {for (final i in items) i.name};
    final seen = <String>{};
    var changed = false;
    final oldestFirst = [...items]..sort((a, b) => a.created.compareTo(b.created));
    for (final i in oldestFirst) {
      final legacy = i.name == 'New Project';
      if (seen.add(i.name) && !legacy) continue;
      if (_inUse.contains(i.dir)) continue;
      final name = legacy ? numberedName('Project', taken) : freeName(i.name, taken);
      try {
        await StorageService.setName(i.dir, name);
        taken.add(name);
        seen.add(name);
        changed = true;
      } catch (_) {}
    }
    return changed;
  }

  /// "[base] N" with N one above the highest number in use.
  static String numberedName(String base, Iterable<String> taken) {
    final pattern = RegExp('^${RegExp.escape(base)} (\\d{1,9})\$');
    var top = 0;
    for (final n in taken) {
      final m = pattern.firstMatch(n);
      if (m != null) top = math.max(top, int.parse(m.group(1)!));
    }
    return '$base ${top + 1}';
  }

  /// [name] itself when free, else "name 2", "name 3"...
  static String freeName(String name, Iterable<String> taken) {
    final used = taken.toSet();
    if (!used.contains(name)) return name;
    var n = 2;
    while (used.contains('$name $n')) {
      n++;
    }
    return '$name $n';
  }

  /// The user's manual save: bookmarks the project under the chosen name.
  static Future<void> saveAs(String dir, String name) async {
    final others = [
      for (final i in await StorageService.list())
        if (i.dir != dir) i.name
    ];
    await StorageService.setName(dir, freeName(name, others));
    await StorageService.setSaved(dir, true);
  }

  static Future<void> _tryDelete(String dir) async {
    try {
      await StorageService.delete(dir);
    } catch (_) {} // already gone
  }

  /// Keeps at most [kMaxUnsavedProjects] unsaved projects: the one made first
  /// is removed when there are more. Saved projects are never touched, and
  /// blank canvases do not count. Returns true when something was removed.
  static Future<bool> enforceLimit() async => (await _trim(
          (await StorageService.list()).where((i) => !i.blank).toList()))
      .isNotEmpty;

  static Future<Set<String>> _trim(List<ProjectInfo> items) async {
    final unsaved = items.where((i) => !i.saved).toList()
      ..sort((a, b) => a.created.compareTo(b.created));
    final extra = unsaved.length - kMaxUnsavedProjects;
    final removed = <String>{};
    if (extra <= 0) return removed;
    for (final i in unsaved.take(extra)) {
      await _tryDelete(i.dir);
      removed.add(i.dir);
    }
    return removed;
  }

  /// Saves / un-saves a project (the bookmark icon of Project History).
  static Future<void> setSaved(String dir, bool saved) => StorageService.setSaved(dir, saved);

  static Future<OpenedProject> create(String name, double w, double h) async {
    final id = uid();
    final dir = await StorageService.createProjectDir(id);
    // A blank canvas starts transparent; photo projects replace this with
    // their picture.
    // Every automatically saved project has its own name: "Project 1", ...
    final taken = [for (final i in await StorageService.list()) i.name];
    final project = Project(
        id: id,
        name: numberedName(name, taken),
        cw: w,
        ch: h,
        bgKind: kBgTransparent);
    hold(dir);
    await StorageService.writeProject(dir, project);
    await enforceLimit();
    return (project: project, dir: dir);
  }

  static Future<OpenedProject> open(String dir) async {
    final project = await StorageService.readProject(dir);
    await preloadImages(project, '$dir/assets');
    return (project: project, dir: dir);
  }

  static Future<void> delete(String dir) => StorageService.delete(dir);

  static Future<void> duplicate(String dir) async {
    await StorageService.duplicate(dir);
    await enforceLimit();
  }

  /// Draws the preview (`thumb.png`) of every project in [items] whose preview
  /// is missing, damaged, of the wrong size, or older than its last save
  /// (auto-save writes the project but the preview is only drawn when the
  /// editor closes, so a crash or a closed app left it missing / outdated).
  /// Returns true when one was written.
  static Future<bool> ensureThumbs(List<ProjectInfo> items) async {
    var wrote = false;
    for (final i in items) {
      if (await ThumbService.ensure(i.dir)) wrote = true;
    }
    return wrote;
  }
}
