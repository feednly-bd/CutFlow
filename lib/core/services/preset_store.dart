import 'dart:convert';
import 'dart:io';
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';
import '../models/gradient_model.dart';
import '../utils/id_generator.dart';
import '../utils/preset_library.dart';

/// A colour or gradient the user saved for later.
class SavedPreset {
  SavedPreset({required this.id, required this.name, this.solid, this.gradient});
  final String id;
  String name;
  int? solid;
  GradientSpec? gradient;

  bool get isGradient => gradient != null;

  Map<String, dynamic> toJson() => {
        'id': id,
        'name': name,
        if (solid != null) 'solid': solid,
        if (gradient != null) 'gradient': gradient!.toJson(),
      };

  factory SavedPreset.fromJson(Map<String, dynamic> j) => SavedPreset(
        id: j['id'] as String,
        name: (j['name'] as String?) ?? '',
        solid: (j['solid'] as num?)?.toInt(),
        gradient: j['gradient'] == null
            ? null
            : GradientSpec.fromJson(Map<String, dynamic>.from(j['gradient'] as Map)),
      );
}

/// Saved presets + recently used colours / gradients, persisted in one JSON
/// file in the app documents folder (shared by every project).
class PresetStore extends ChangeNotifier {
  PresetStore._();
  static final PresetStore instance = PresetStore._();

  static const int maxRecent = 16;

  final List<SavedPreset> saved = [];
  final List<int> recentColors = [];

  /// Colours made in the Edit screen, oldest first (max [kMaxCustomColors]).
  final List<int> customColors = [];
  final List<GradientSpec> recentGradients = [];

  /// Gradients made in the Edit screen, oldest first (max [kMaxCustomColors]).
  /// Same rules as [customColors]: shown FIRST, newest at the very start.
  final List<GradientSpec> customGradients = [];
  bool _loaded = false;

  Future<File> _file() async {
    final d = await getApplicationDocumentsDirectory();
    return File('${d.path}/color_presets.json');
  }

  Future<void> ensureLoaded() async {
    if (_loaded) return;
    _loaded = true;
    try {
      final f = await _file();
      if (!await f.exists()) return;
      final j = jsonDecode(await f.readAsString()) as Map<String, dynamic>;
      saved
        ..clear()
        ..addAll(((j['saved'] as List?) ?? []).map((e) => SavedPreset.fromJson(Map<String, dynamic>.from(e as Map))));
      recentColors
        ..clear()
        ..addAll(((j['recentColors'] as List?) ?? []).map((e) => (e as num).toInt()));
      customColors
        ..clear()
        ..addAll(((j['customColors'] as List?) ?? []).map((e) => (e as num).toInt()).take(kMaxCustomColors));
      customGradients
        ..clear()
        ..addAll(((j['customGradients'] as List?) ?? [])
            .map((e) => GradientSpec.fromJson(Map<String, dynamic>.from(e as Map)))
            .take(kMaxCustomColors));
      recentGradients
        ..clear()
        ..addAll(((j['recentGradients'] as List?) ?? [])
            .map((e) => GradientSpec.fromJson(Map<String, dynamic>.from(e as Map))));
      notifyListeners();
    } catch (_) {
      // a corrupt file must never block the editor
    }
  }

  Future<void> _persist() async {
    try {
      final f = await _file();
      await f.writeAsString(jsonEncode({
        'saved': [for (final s in saved) s.toJson()],
        'recentColors': recentColors,
        'customColors': customColors,
        'customGradients': [for (final g in customGradients) g.toJson()],
        'recentGradients': [for (final g in recentGradients) g.toJson()],
      }));
    } catch (_) {}
  }

  void _changed() {
    notifyListeners();
    _persist();
  }

  SavedPreset addSolid(String name, int argb) {
    final p = SavedPreset(id: uid(), name: name, solid: argb);
    saved.insert(0, p);
    _changed();
    return p;
  }

  SavedPreset addGradient(String name, GradientSpec g) {
    final p = SavedPreset(id: uid(), name: name, gradient: g.copy());
    saved.insert(0, p);
    _changed();
    return p;
  }

  void rename(String id, String name) {
    for (final s in saved) {
      if (s.id == id) s.name = name;
    }
    _changed();
  }

  void delete(String id) {
    saved.removeWhere((s) => s.id == id);
    _changed();
  }

  /// Keeps a colour the user customised. Default colours and colours already
  /// kept are not added twice; the 11th colour pushes the first one out.
  void addCustomColor(int argb) {
    if (kDefaultColors.contains(argb) || customColors.contains(argb)) return;
    customColors.add(argb);
    while (customColors.length > kMaxCustomColors) {
      customColors.removeAt(0);
    }
    _changed();
  }

  /// Keeps a gradient the user customised. Default gradients and gradients
  /// already kept are not added twice; the 11th pushes the first one out.
  void addCustomGradient(GradientSpec g) {
    if (kQuickGradients.any((x) => x.sameAs(g)) || kGradientPresets.any((p) => p.spec.sameAs(g))) return;
    if (customGradients.any((x) => x.sameAs(g))) return;
    customGradients.add(g.copy());
    while (customGradients.length > kMaxCustomColors) {
      customGradients.removeAt(0);
    }
    _changed();
  }

  void pushRecentColor(int argb) {
    recentColors.remove(argb);
    recentColors.insert(0, argb);
    if (recentColors.length > maxRecent) recentColors.removeLast();
    _changed();
  }

  void pushRecentGradient(GradientSpec g) {
    recentGradients.removeWhere((x) => x.sameAs(g));
    recentGradients.insert(0, g.copy());
    if (recentGradients.length > maxRecent) recentGradients.removeLast();
    _changed();
  }
}
