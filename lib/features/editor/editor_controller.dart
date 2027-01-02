import 'dart:async';
import 'dart:math' as math;
import '../toolbar/toolbar_view.dart';
import 'package:flutter/foundation.dart';
import '../../core/history/editor_command.dart';
import '../../core/history/undo_redo_service.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/services/background_render.dart' show TransparentPreview;
import '../../core/services/image_service.dart';
import '../../core/services/render_service.dart';
import '../../core/services/storage_service.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../../core/utils/constants.dart';
import '../../core/utils/snap_guides.dart';

/// State of one open project: selection, undo/redo, auto-save.
///
/// Feature modules talk to it only through [EditorHost]; layer operations are
/// in `LayerController`, export in `ExportController`.
class EditorController extends ChangeNotifier implements EditorHost {
  EditorController(this.project, this.dir);

  @override
  Project project;
  final String dir;

  @override
  String get assets => '$dir/assets';

  String? _selectedId;
  String? get selectedId => _selectedId;
  set selectedId(String? v) {
    if (_selectedId == v) return;
    _selectedId = v;
    // A different layer (or none) is selected: layer toolbars restart at the first option.
    ToolbarScrollMemory.resetForLayerChange();
  }

  bool compareOriginal = false;

  /// Tab + panel the editor opens on (home > Filter opens Filter > Filters).
  String? openNav;
  String? openSub;

  /// How a transparent background looks on the canvas (preview only; never
  /// saved, never exported).
  TransparentPreview transparentPreview = TransparentPreview.defaultPreview;

  /// Dark (default) -> Gray -> Light checkerboard (pattern stays).
  void cycleTransparentPreview() {
    transparentPreview = transparentPreview.next;
    notifyListeners();
  }

  /// Alignment guides shown while a picture is being dragged (cleared when the
  /// finger lifts). Only a repaint trigger; never saved.
  SnapGuides guides = SnapGuides.none;

  @override
  void showGuides(SnapGuides g) => setGuides(g);

  void setGuides(SnapGuides g) {
    if (identical(g, guides)) return;
    if (g.isEmpty && guides.isEmpty) return;
    guides = g;
    notifyListeners();
  }

  /// Size / angle label shown beside the selection while a handle is dragged.
  String? transformHint;

  void setTransformHint(String? h) {
    if (transformHint == h) return;
    transformHint = h;
    notifyListeners();
  }

  /// true while the photo background itself is selected (Ambient Mode only).
  bool get bgPhotoSelected =>
      selectedId == kBgPhotoSelectionId && bgPhotoEditable(project);

  /// Set by the editor screen so panels can close themselves (Apply / Cancel).
  VoidCallback? closePanelHook;

  @override
  void closePanel() => closePanelHook?.call();

  /// Set by the editor screen: opens [toolId] of layer [layerId] exactly as if
  /// its toolbar button had been tapped (used by the Layers edit popup).
  void Function(String layerId, String toolId)? openToolHook;

  void openTool(String layerId, String toolId) {
    // A locked layer can be edited from the Layers panel (its Edit popup).
    selectedId = layerId;
    openToolHook?.call(layerId, toolId);
    notifyListeners();
  }

  final UndoRedoService _history = UndoRedoService();
  Timer? _timer;

  /// The selected layer. A LOCKED layer can only become selected from the
  /// Layers panel ([selectLayer]); then it has its toolbar and every tool, but
  /// only a grey outline on the canvas - no handles, and the canvas ignores
  /// every touch (see EditorGestures).
  EditorElement? get selected {
    for (final e in project.elements) {
      if (e.id == selectedId) return e;
    }
    return null;
  }

  bool _isLockedId(String? id) {
    if (id == null) return false;
    for (final e in project.elements) {
      if (e.id == id) return e.locked;
    }
    return false;
  }

  bool get canUndo => _history.canUndo;
  bool get canRedo => _history.canRedo;

  /// Call BEFORE mutating, so Undo returns to the state before the change.
  @override
  void checkpoint() {
    _history.record(takeSnapshot(project));
    notifyListeners();
  }

  @override
  void changed() {
    notifyListeners();
    _timer?.cancel();
    _timer = Timer(kAutosaveDelay, () {
      save();
    });
  }

  // ----- Close / Done sessions -----
  // An option panel changes the project live. Close must leave NO trace, so
  // the state at opening is kept: Close restores it, Done keeps the changes.

  String? _sessionSnap;
  int _sessionRecords = 0;

  bool get sessionOpen => _sessionSnap != null;

  void beginSession() {
    _sessionSnap = takeSnapshot(project);
    _sessionRecords = _history.recordCount;
  }

  /// Done: the changes stay (and keep their Undo steps).
  void commitSession() => _sessionSnap = null;

  /// Close: back to the state when the option was opened, no Undo step left.
  void cancelSession() {
    final s = _sessionSnap;
    if (s == null) return;
    _sessionSnap = null;
    _history.rollback(_history.recordCount - _sessionRecords);
    _restore(s);
  }

  void undo() {
    final s = _history.undo(takeSnapshot(project));
    if (s != null) _restore(s);
  }

  void redo() {
    final s = _history.redo(takeSnapshot(project));
    if (s != null) _restore(s);
  }

  void _restore(ProjectSnapshot s) {
    project = restoreSnapshot(s);
    if (selected == null && !bgPhotoSelected) selectedId = null;
    guides = SnapGuides.none;
    changed();
    // Edited pictures are evicted from the cache; bring back whatever the
    // restored state needs (Undo / Redo across Eraser / Erase Color steps).
    preloadImages(project, assets).then((_) {
      notifyListeners();
    });
  }

  @override
  void setCompare(bool v) {
    compareOriginal = v;
    notifyListeners();
  }

  // ----- persistence -----

  Future<void> save() => StorageService.writeProject(dir, project);

  Future<void> saveThumb() async {
    final p = project;
    final ps = kThumbSide / math.max(p.cw, p.ch);
    final r = await renderProject(p, assets, ps,
        transparentPreview: TransparentPreview.defaultPreview);
    final bytes = await encodePng(r);
    r.dispose();
    await StorageService.writeThumb(dir, bytes);
  }

  /// The editor was closed: no late auto-save may run afterwards.
  void cancelAutosave() => _timer?.cancel();

  Future<void> saveAll() async {
    _timer?.cancel();
    await save();
    try {
      await saveThumb();
    } catch (_) {}
  }

  // ----- selection / content -----

  /// Selection from the CANVAS: a locked layer can not be selected this way.
  void select(String? id) {
    if (_isLockedId(id)) id = null;
    if (selectedId == id) return;
    selectedId = id;
    notifyListeners();
  }

  /// Selection from the Layers panel: works for locked layers too.
  void selectLayer(String? id) {
    if (selectedId == id) return;
    selectedId = id;
    notifyListeners();
  }

  @override
  void add(EditorElement e) {
    checkpoint();
    project.elements.add(e);
    selectedId = e.id;
    // Only this new layer's toolbar starts from its first option.
    ToolbarScrollMemory.resetForNewLayer('el-${e.type.name}');
    changed();
  }

  void renameProject(String name) {
    checkpoint();
    project.name = name;
    changed();
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }
}
