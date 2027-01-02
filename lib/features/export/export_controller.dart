import 'package:flutter/foundation.dart';
import 'package:gal/gal.dart';
import 'package:share_plus/share_plus.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/services/export_service.dart';
import 'export_settings.dart';

/// Gallery album every saved image goes to (created automatically on the first save).
const String kSaveAlbum = 'PixeLor';

enum ExportStatus { idle, saving, saved, sharing }

/// State + actions of the export dialog (save to gallery / share).
class ExportController extends ChangeNotifier {
  ExportController(this.host);

  final EditorHost host;
  final ExportSettings settings = ExportSettings();

  ExportStatus status = ExportStatus.idle;
  String? error;
  bool _closed = false;

  bool get busy =>
      status == ExportStatus.saving || status == ExportStatus.sharing;

  /// Call when the dialog is dismissed so late results do not notify.
  void close() => _closed = true;

  void _notify() {
    if (!_closed) notifyListeners();
  }

  /// A new choice is a new file: the tick goes away.
  void _changed() {
    status = ExportStatus.idle;
    error = null;
    _notify();
  }

  void setFormat(ExportFormat f) {
    if (busy) return;
    settings.format = f;
    _changed();
  }

  void setLongSide(double v) {
    if (busy) return;
    settings.longSide = v;
    _changed();
  }

  Future<String> _render() => ExportService.export(
        host.project,
        host.assets,
        format: settings.format,
        longSide: settings.longSide,
        quality: settings.quality,
      );

  Future<void> save() async {
    if (busy || status == ExportStatus.saved) return;
    status = ExportStatus.saving;
    error = null;
    _notify();
    try {
      final path = await _render();
      if (!await Gal.hasAccess(toAlbum: true)) {
        await Gal.requestAccess(toAlbum: true);
      }
      await Gal.putImage(path, album: kSaveAlbum);
      status = ExportStatus.saved;
    } catch (err) {
      status = ExportStatus.idle;
      error = 'Failed: $err';
    }
    _notify();
  }

  Future<void> share() async {
    if (busy) return;
    final before = status;
    status = ExportStatus.sharing;
    error = null;
    _notify();
    try {
      await Share.shareXFiles([XFile(await _render())]);
    } catch (err) {
      error = 'Failed: $err';
    }
    status = before;
    _notify();
  }
}
