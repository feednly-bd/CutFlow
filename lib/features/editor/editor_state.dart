import 'dart:ui' show Rect;
import '../shapes/setup/shape_setup_session.dart';
import '../toolbar/toolbar_registry.dart';

/// UI-only state of the editor screen (which toolbar / panel is open).
class EditorUiState {
  /// The editor ALWAYS opens on the Elements tab (new or existing project).
  NavTab nav = NavTab.elements;

  /// Active sub-option id (the open panel), or null.
  String? sub;

  /// true = the selected element's toolbar is shown instead of a tab toolbar.
  bool elementBar = false;

  /// Last selection id seen by the screen (to detect selection changes).
  String? selSeen;

  /// Open Custom Size & Position setup (new or existing shape), or null.
  ShapeSetupSession? shapeSetup;

  void toggleSub(String id) => sub = sub == id ? null : id;

  /// true while the Tools line toolbar is open over the top of the canvas.
  bool toolsOpen = false;

  // ── Marquee (mark an area to group its layers) ──
  /// true while the user is marking an area on the canvas.
  bool marquee = false;

  /// The area being marked right now (canvas units), or null.
  Rect? marqueeRect;

  /// Layers inside the last marked area, waiting to be grouped.
  final Set<String> marqueeIds = {};

  void startMarquee() {
    marquee = true;
    marqueeRect = null;
    marqueeIds.clear();
    sub = null;
  }

  void stopMarquee() {
    marquee = false;
    marqueeRect = null;
    marqueeIds.clear();
  }
}
