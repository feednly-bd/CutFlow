import 'dart:async';

/// One-at-a-time gate for every offscreen render (export, project preview,
/// template preview, editor preview).
///
/// Why: two `Picture.toImage` renders that run at the same time share the
/// GPU's temporary textures. When they overlap, parts of one picture can end
/// up holes (transparent blocks) or filled with pieces of ANOTHER picture
/// (this is what produced the broken, shuffled previews / exports). Running
/// them strictly one after another removes that completely.
class RenderGate {
  RenderGate._();

  static Future<void> _tail = Future<void>.value();

  /// Runs [job] after every job that was queued before it has finished.
  /// A failing job never blocks the ones behind it.
  static Future<T> run<T>(Future<T> Function() job) {
    final done = Completer<void>();
    final previous = _tail;
    _tail = done.future;
    return previous.then((_) => job()).whenComplete(done.complete);
  }
}
