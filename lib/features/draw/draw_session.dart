import 'dart:ui' show Offset;
import 'draw_data.dart';

/// Temporary state of a stroke that is being drawn (never saved): the live
/// stroke is shown while the finger moves and becomes part of the layer's data
/// when the finger lifts.
class DrawSession {
  DrawStroke? live;
  Offset? cursor; // canvas coords
  double cursorR = 0; // canvas units
  DrawTool cursorTool = DrawTool.brush;
}

class DrawSessions {
  DrawSessions._();
  static final Map<String, DrawSession> _m = {};

  static DrawSession of(String id) => _m.putIfAbsent(id, DrawSession.new);
  static DrawSession? peek(String id) => _m[id];
  static Iterable<MapEntry<String, DrawSession>> get all => _m.entries;
  static void drop(String id) => _m.remove(id);

  /// The stroke being drawn on layer [id], or null.
  static DrawStroke? liveFor(String id) => _m[id]?.live;
}
