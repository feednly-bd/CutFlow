import 'dart:convert';
import 'dart:io';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart' show ThemeMode;
import 'package:path_provider/path_provider.dart';

/// App-wide switches kept in `<documents>/settings.json`.
///
/// [toolbarToggle] is the Toggle of the Home screen's three-dot menu:
///  * OFF (default): the editor Canvas is LOCKED (its place and size never
///    change) and every toolbar option shows its sub-tools in the place of the
///    Toolbar + Navigation Bar (with Close / Done).
///  * ON: the classic layout - panels open above the toolbar.
class AppSettings extends ChangeNotifier {
  AppSettings._();
  static final AppSettings instance = AppSettings._();

  /// Dark / Light / System Default theme, kept across restarts.
  ThemeMode _themeMode = ThemeMode.system;
  ThemeMode get themeMode => _themeMode;

  bool _toolbarToggle = false;
  bool get toolbarToggle => _toolbarToggle;

  /// true = locked canvas + dynamic Toolbar / Navigation Bar (Toggle OFF).
  bool get lockedCanvas => !_toolbarToggle;

  bool _returning = false;

  /// false only during the very first run of the app ("Welcome" instead of
  /// "Welcome Back").
  bool get isReturningUser => _returning;

  Future<File> _file() async {
    final d = await getApplicationDocumentsDirectory();
    return File('${d.path}/settings.json');
  }

  Future<void> load() async {
    try {
      final f = await _file();
      if (!await f.exists()) {
        await _save(); // remember that the app has been opened
        return;
      }
      final j = jsonDecode(await f.readAsString()) as Map<String, dynamic>;
      _toolbarToggle = j['toolbarToggle'] == true;
      _returning = true;
      _themeMode = switch (j['themeMode']) {
        'dark' => ThemeMode.dark,
        'light' => ThemeMode.light,
        _ => ThemeMode.system,
      };
    } catch (_) {}
    notifyListeners();
  }

  Future<void> _save() async {
    try {
      final f = await _file();
      await f.writeAsString(jsonEncode({
        'toolbarToggle': _toolbarToggle,
        'themeMode': _themeMode.name
      }));
    } catch (_) {}
  }

  Future<void> setThemeMode(ThemeMode v) async {
    if (_themeMode == v) return;
    _themeMode = v;
    notifyListeners();
    await _save();
  }

  Future<void> setToolbarToggle(bool v) async {
    if (_toolbarToggle == v) return;
    _toolbarToggle = v;
    notifyListeners();
    await _save();
  }
}
