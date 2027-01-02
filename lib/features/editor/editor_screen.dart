import 'dart:ui' as dart_ui;
import '../../app/theme/colors.dart';
import 'package:flutter/material.dart';
import '../images/options/image_crop.dart' show openImageCrop;
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/services/app_settings.dart';
import '../../core/services/background_render.dart' show TransparentPreview;
import '../../core/services/project_service.dart';
import '../../shared/color/paint_field.dart';
import '../../shared/widgets/option_tile.dart';
import '../../shared/widgets/panel_actions.dart';
import '../../shared/widgets/property_input.dart';
import '../arrow/arrow_geometry.dart';
import '../arrow/arrow_kind.dart';
import '../arrow/arrow_panel.dart';
import '../arrow/arrow_settings.dart';
import '../bezier/bezier_panel.dart';
import '../background/background_controller.dart';
import '../background/background_crop.dart';
import '../background/background_panel.dart';
import '../draw/draw_controller.dart';
import '../draw/draw_panel.dart';
import '../draw/draw_settings.dart';
import '../export/export_panel.dart';
import '../filters/filter_panel.dart';
import '../images/erase_color_session.dart';
import '../images/image_controller.dart';
import '../images/image_toolbar.dart';
import 'picked_color.dart';
import '../images/image_geometry.dart';
import '../../core/services/image_service.dart';
import '../../core/interfaces/element_extension.dart';
import '../../core/services/render_service.dart' show paintElement, paintProject;
import '../layers/layer_controller.dart';
import '../layers/layer_panel.dart';
import '../layers/vector_to_image.dart';
import '../mask/mask_panel.dart';
import '../shapes/setup/shape_setup_panel.dart';
import '../templates/template_picker.dart';
import '../templates/template_store.dart';
import '../shapes/setup/shape_setup_session.dart';
import '../shapes/shape_controller.dart';
import '../shapes/shape_toolbar.dart';
import '../text/text_selection.dart';
import '../text/text_range_scope.dart';
import '../text/text_toolbar.dart';
import '../toolbar/bottom_navigation.dart';
import '../toolbar/dynamic_bar.dart';
import '../toolbar/side_dock.dart';
import '../toolbar/toolbar_registry.dart';
import '../toolbar/toolbar_view.dart';
import 'editor_bar_toggles.dart';
import 'editor_tools_bar.dart';
import 'editor_canvas.dart';
import 'editor_controller.dart';
import 'editor_gestures.dart';
import 'editor_state.dart';
import 'feature_registry.dart';
import '../../shared/icons/icons.dart';

/// The main workspace: canvas + panel + toolbar + bottom navigation.
/// Feature-specific UI is reached through toolbars / `FeatureRegistry`.
class EditorScreen extends StatefulWidget {
  const EditorScreen({super.key, required this.c});
  final EditorController c;

  @override
  State<EditorScreen> createState() => _EditorScreenState();
}

class _EditorScreenState extends State<EditorScreen> {
  EditorController get c => widget.c;

  final EditorUiState ui = EditorUiState();
  late final EditorGestures gestures = EditorGestures(
    c,
    ui,
    onUiChanged: () => setState(() {}),
  );
  late final LayerController layers = LayerController(c);

  @override
  void initState() {
    super.initState();
    if (c.openNav != null) {
      ui.nav = NavTab.values
          .firstWhere((t) => t.name == c.openNav, orElse: () => ui.nav);
      ui.sub = c.openSub;
      ui.elementBar = false;
    }
    gestures.onAutoGrouped =
        (name) => _toast('$name created — Ungroup in Layers');
    c.closePanelHook = () {
      if (mounted) setState(() => ui.sub = null);
    };
    c.openToolHook = _openLayerTool;
    // Old projects / templates: shape and arrow layers become picture layers (one editing system).
    WidgetsBinding.instance.addPostFrameCallback(
      (_) => convertVectorLayersToImages(c),
    );
    // Double-tap on a text opens the text editor directly.
    gestures.onEditText = (e) {
      if (mounted) editTextDialog(context, c, e);
    };
  }

  /// Layers edit popup -> the same tool the toolbar button would open.
  void _openLayerTool(String layerId, String toolId) {
    if (!mounted) return;
    EditorElement? e;
    for (final x in c.project.elements) {
      if (x.id == layerId) e = x;
    }
    if (e == null) return;
    final spec = findSpec(toolsForElement(e), toolId) ??
        (toolId == 'group'
            ? const ToolSpec('group', AppIcons.group, 'Group')
            : null);
    if (spec == null) return;
    setState(() {
      ui.selSeen =
          layerId; // so build() does not reset the panel for this selection
      ui.elementBar = true;
      ui.sub = null;
    });
    _onElementTool(e, spec);
  }

  @override
  void dispose() {
    ArrowSettings.draft = null;
    gestures.dispose();
    TextLetterSelection.instance.clear();
    c.closePanelHook = null;
    c.openToolHook = null;
    super.dispose();
  }

  Future<void> _exit() async {
    await c.saveAll();
    if (mounted) Navigator.pop(context);
  }

  /// Filter > Template: Upload File + the default templates (+ saved ones).
  /// Picking one saves this project, then replaces this editor with a NEW
  /// project made from the template, so nothing is lost and Home is not needed.
  void _openTemplates() {
    setState(() => ui.sub = null);
    showTemplatePicker(
      context,
      includeDefaults: true,
      uploadLabel: 'Upload File',
      onPick: _startFromTemplate,
    );
  }

  Future<void> _startFromTemplate(TemplateInfo t) async {
    if (!mounted) return;
    final messenger = ScaffoldMessenger.of(context);
    void toast(String text) => messenger
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(content: Text(text), duration: const Duration(seconds: 3)),
      );
    try {
      await c.saveAll();
      final dir = await TemplateStore.instance.createProject(t);
      final o = await ProjectService.open(dir);
      if (!mounted) return;
      Navigator.pop(context, EditorController(o.project, o.dir));
    } on TemplateException catch (e) {
      toast(e.message);
    } catch (_) {
      toast('Could not open the template');
    }
  }

  // ignore: unused_element
  Future<void> _rename() async {
    final t = await askText(context, 'Project name', c.project.name);
    if (t != null && t.trim().isNotEmpty) c.renameProject(t.trim());
  }

  // ---------------- locked canvas / dynamic bars ----------------

  /// Toggle OFF: the Canvas is locked and options open in the place of the
  /// Toolbar + Navigation Bar.
  ///
  /// Large screens (PC mode) are always locked: the side dock never moves the
  /// canvas, whatever the toggle says.
  /// Selective Color Eraser panel of the selected picture is open.
  bool get _eraseColorOpen {
    final sel = c.selected;
    return ui.elementBar &&
        ui.sub == 'erase_color' &&
        sel != null &&
        sel.type == ElementType.image;
  }

  /// Erase Color has a colour picked: the header's Done reads Remove.
  bool get _eraseColorPicked {
    final sel = c.selected;
    if (!_eraseColorOpen || sel == null) return false;
    return ColorEraseSession.peek(sel.id)?.color != null;
  }

  bool get _lockedCanvas => AppSettings.instance.lockedCanvas || _wide;

  /// Large-screen layout in use (set at the start of every build).
  bool _wide = false;

  /// Identifies the open option; a change starts a new Close / Done session.
  String? _sessionKey;
  static const _arrowSessionKey = 't:elements:arrow';

  void _syncSession(EditorElement? es) {
    String? key;
    final sub = ui.sub;
    // The Color panel has its own Close / Done, so it gets a session (Close =
    // nothing stays) whatever the Locked Canvas toggle says.
    final paintPanel = sub != null &&
        !_selfConfirming.contains(sub) &&
        ((es != null ? _elementParts(es) : _tabParts(es))?.bare ?? false);
    if ((_lockedCanvas || paintPanel) &&
        sub != null &&
        ui.shapeSetup == null &&
        !_selfConfirming.contains(sub)) {
      // Text layers share ONE session per option: with an option open you may tap
      // other texts, and Close / Done then covers all of them.
      key = es != null
          ? (es.type == ElementType.text ? 'e:text:$sub' : 'e:${es.id}:$sub')
          : 't:${ui.nav.name}:$sub';
    }
    if (key == _sessionKey) return;
    // The Arrow panel closed any other way (another tool / tab): the arrow stays, as a picture.
    if (_sessionKey == _arrowSessionKey && ArrowSettings.draft != null)
      _applyArrowDraft();
    c.commitSession(); // an option closed any other way keeps its changes
    _sessionKey = key;
    if (key != null) c.beginSession();
  }

  /// Close: nothing of this option stays.
  void _closeOption() {
    _picked?.cancel();
    _dropPicked();
    ArrowSettings.draft = null; // Close: the arrow being set is thrown away
    c.cancelSession();
    setState(() {
      _sessionKey = null;
      ui.sub = null;
    });
  }

  /// Done: the chosen settings stay.
  void _doneOption() {
    _dropPicked();
    final arrowOpen =
        !ui.elementBar && ui.nav == NavTab.elements && ui.sub == 'arrow';
    c.commitSession();
    setState(() {
      _sessionKey = null;
      ui.sub = null;
    });
    if (arrowOpen) _applyArrowDraft();
  }

  void _toast(String text) => ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(content: Text(text), duration: const Duration(seconds: 3)),
    );

  /// Apply of the Arrow: the arrow set on the canvas becomes a normal picture layer
  /// (ONE Undo step) that has exactly the editing options of an imported picture.
  Future<void> _applyArrowDraft() async {
    final d = ArrowSettings.draft;
    ArrowSettings.draft = null;
    if (d == null) return;
    final img = await bakeVectorToImage(c, d, name: ArrowData.kindOf(d).label);
    if (img == null) {
      if (mounted) _toast('Could not apply the arrow');
      return;
    }
    c.add(img);
  }

  // ---------------- header Close / Done ----------------

  bool _removingColor = false;

  String get _doneLabel => _eraseColorPicked ? 'Remove' : 'Done';

  void _onPanelClose() {
    if (_removingColor) return;
    if (_eraseColorOpen) {
      // drop the preview and the picker from the canvas at once
      ColorEraseSession.peek(c.selected!.id)?.reset();
      c.changed();
    }
    _closeOption();
  }

  void _onPanelDone() {
    if (_removingColor) return;
    if (_eraseColorPicked) {
      _removePickedColor();
    } else {
      _doneOption();
    }
  }

  /// Erase Color > Remove.
  Future<void> _removePickedColor() async {
    final id = c.selected?.id;
    if (id == null) return;
    _removingColor = true;
    final ok = await ImageController.applyColorErase(c, id);
    _removingColor = false;
    if (!mounted) return;
    if (!ok) {
      _toast('Could not remove the color, please try again');
    } else if (ui.sub == 'erase_color') {
      setState(() => ui.sub = null); // mode off, the canvas is free again
    }
  }

  // ---------------- panel frame ----------------

  /// Panels with their own ✓ / ✕ column: no header, no side padding.
  static const _selfConfirming = {'position', 'rel_position'};

  Widget _panelFrame(ToolSpec spec, Widget body, {bool bare = false}) {
    final cs = Theme.of(context).colorScheme;
    if (bare) {
      return Container(
        width: double.infinity,
        clipBehavior: Clip.antiAlias,
        decoration: toolbarDecoration(cs, cs.surfaceContainerHighest),
        child: PanelActions(
          onClose: _closeOption,
          onDone: _doneOption,
          child: body,
        ),
      );
    }
    return Container(
      width: double.infinity,
      constraints: const BoxConstraints(maxHeight: 320),
      decoration: BoxDecoration(
        color: cs.surfaceContainerHighest,
        borderRadius: const BorderRadius.vertical(
          top: Radius.circular(kToolbarTopRadius),
        ),
      ),
      padding: const EdgeInsets.fromLTRB(16, 2, 8, 0),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          // Same header as every other option: title on the left, Close and
          // Done on the right.
          PanelActionBar(
            icon: spec.icon,
            title: spec.label,
            onClose: _onPanelClose,
            onDone: _onPanelDone,
            doneLabel: _doneLabel,
            padding: EdgeInsets.zero,
          ),
          Flexible(
            child: SingleChildScrollView(
              child: Padding(
                padding: const EdgeInsets.only(right: 8, bottom: 8),
                child: body,
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// The open option of the selected element: its spec, body and whether it
  /// brings its own ✓ / ✕ (then no header is added).
  ({ToolSpec spec, Widget body, bool bare})? _elementParts(EditorElement e) {
    final id = ui.sub;
    if (id == null) return null;
    final spec = findSpec(toolsForElement(e), id);
    if (spec == null) return null;
    Widget? body;
    if (id == 'type' && vectorKindOf(e) == 'arrow') {
      final src = vectorSource(e);
      if (src != null) {
        body = ArrowTypeBody(
          selected: ArrowData.kindOf(src),
          color: Color(src.color),
          onPick: (k) => _changeArrowType(e, k),
        );
      }
    }
    // Letter options with some letters picked on the canvas: the option edits
    // only those letters.
    if (body == null &&
        e.type == ElementType.text &&
        id != 'color' &&
        id != 'background' &&
        kTextLetterToolIds.contains(id)) {
      final scope = TextRangeScope.of(e);
      if (scope != null) {
        body = scope.panel(
          c,
          (h, el) => FeatureRegistry.buildElementPanel(context, h, el, id),
          toolId: id,
        );
      } else {
        // Whole layer: what the option changes also reaches letters that had their own style.
        final whole = TextRangeScope.wholeHost(c, e);
        if (whole != null)
          body = FeatureRegistry.buildElementPanel(context, whole, e, id);
      }
    }
    if (_picked != null && _picked!.layerId == e.id && id == 'color') {
      body = _pickedField(_picked!);
    }
    body ??= FeatureRegistry.buildElementPanel(context, c, e, id);
    return (
      spec: spec,
      body: body ?? ComingSoonBody(icon: spec.icon),
      bare:
          body != null && (_selfConfirming.contains(id) || _isPaintPanel(body)),
    );
  }

  /// The Color panel (a stand-alone [PaintField]) brings its own Close / Done.
  bool _isPaintPanel(Widget body) =>
      (body is PaintField && body.standalone) ||
      body is BezierPenBody ||
      body is ArrowToolBody;

  Widget? _elementPanel(EditorElement e) {
    final p = _elementParts(e);
    return p == null ? null : _panelFrame(p.spec, p.body, bare: p.bare);
  }

  ({ToolSpec spec, Widget body, bool bare})? _tabParts(EditorElement? sel) {
    final id = ui.sub;
    if (id == null) return null;
    final spec = findSpec(navTools(ui.nav), id);
    if (spec == null) return null;
    Widget? body;
    if (ui.nav == NavTab.filter && id == 'filters') {
      body = FilterPanel.tabBody(c, sel);
    } else if (ui.nav == NavTab.background && id == 'color') {
      body = BackgroundPanel.colorBody(c);
    } else if (ui.nav == NavTab.background && id == 'image') {
      body = BackgroundPanel.imageBody(context, c);
    } else if (ui.nav == NavTab.background && id == 'ambient') {
      body = BackgroundPanel.ambientBody(c);
    } else if (ui.nav == NavTab.background && id == 'noise') {
      body = BackgroundPanel.noiseBody(c);
    } else if (ui.nav == NavTab.brush && id == 'mask') {
      // The layer being masked is the one selected on the canvas.
      // The Mask exists only here (Brush > Mask).
      body = MaskPanel.tabBody(
        host: c,
        selectedId: sel?.id,
      );
    } else if (ui.nav == NavTab.brush && DrawSettings.toolOfId(id) != null) {
      // Brush / Pencil / Marker / Eraser: which tool draws on the canvas.
      body = DrawPanel.toolBody(
        host: c,
        tool: DrawSettings.toolOfId(id)!,
        selected: sel,
      );
    } else if (ui.nav == NavTab.elements && id == 'arrow') {
      // Arrows and shapes: pick one here, drag a finger on the canvas, then Apply.
      body = ArrowToolBody(host: c);
    } else if (ui.nav == NavTab.elements && id == 'bezier') {
      // Bezier pen: tap / drag to place anchors, then Done adds the path.
      body = BezierPanel.penBody(c);
    } else if (ui.nav == NavTab.brush && id == 'brush_size') {
      body = DrawPanel.sizeBody();
    } else if (ui.nav == NavTab.brush && id == 'opacity') {
      body = DrawPanel.opacityBody();
    } else if (ui.nav == NavTab.brush && id == 'color') {
      body = DrawPanel.colorBody(c);
    }
    if (_picked != null && _picked!.layerId == null && ui.nav == NavTab.background && id == 'color') {
      body = _pickedField(_picked!);
    }
    return (
      spec: spec,
      body: body ?? ComingSoonBody(icon: spec.icon),
      bare: body != null && _isPaintPanel(body),
    );
  }

  Widget? _tabPanel(EditorElement? sel) {
    final p = _tabParts(sel);
    return p == null ? null : _panelFrame(p.spec, p.body, bare: p.bare);
  }

  // ---------------- tool taps ----------------

  static const _elementActions = {
    'delete',
    'copy',
    'to_front',
    'to_back',
    'lock',
    'edit',
    'group',
  };

  bool _elementReady(EditorElement e, String id) {
    if (id == 'edit')
      return e.type == ElementType.text || vectorKindOf(e) == 'shape';
    if (id == 'type') return vectorKindOf(e) == 'arrow';
    if (id == 'replace') return e.type == ElementType.image;
    if (_elementActions.contains(id)) return true;
    return FeatureRegistry.isElementToolReady(e, id);
  }

  bool _tabReady(String id) {
    switch (ui.nav) {
      case NavTab.filter:
        return id == 'filters' || id == 'template';
      case NavTab.text:
        return id == 'add_text';
      case NavTab.elements:
        return id == 'import' ||
            id == 'shapes' ||
            FeatureRegistry.hasTabTool('elements', id);
      case NavTab.background:
        return id == 'color' ||
            id == 'image_size' ||
            id == 'crop' ||
            id == 'transparent' ||
            id == 'image' ||
            id == 'gallery' ||
            id == 'ambient' ||
            id == 'noise';
      case NavTab.brush:
        return id == 'clear' || FeatureRegistry.hasTabTool('brush', id);
    }
  }

  void _toggleSub(String id) => setState(() => ui.toggleSub(id));

  // ---------------- shape size & position setup ----------------

  void _openShapeSetup(ShapeSetupSession session) => setState(() {
        ui.sub = null;
        ui.shapeSetup = session;
      });

  bool _applyingShape = false;
  bool _changingArrow = false;

  /// Type of an applied arrow: the picture is made again with the other arrow.
  Future<void> _changeArrowType(EditorElement e, ArrowKind k) async {
    if (_changingArrow) return;
    final src = vectorSource(e);
    if (src == null || ArrowData.kindOf(src) == k) return;
    _changingArrow = true;
    try {
      ArrowGeometry.reflow(src, kind: k);
      ArrowSettings.kind = k;
      if (!await updateVectorImage(c, e.id, src) && mounted)
        _toast('Could not change the arrow');
    } finally {
      _changingArrow = false;
    }
  }

  /// Apply: the set-up shape becomes a normal picture layer (ONE Undo step), so it has
  /// exactly the editing options of an imported picture.
  Future<void> _applyShapeSetup() async {
    final s = ui.shapeSetup;
    if (s == null || _applyingShape) return;
    _applyingShape = true;
    try {
      if (s.isEditing) {
        // Edit: the same picture layer gets the changed shape (its other settings stay).
        final ok = await updateVectorImage(c, s.editId!, s.preview);
        if (!mounted || ui.shapeSetup != s) return;
        setState(() => ui.shapeSetup = null);
        if (!ok) _toast('Could not apply the shape');
        return;
      }
      final img = await bakeVectorToImage(c, s.preview, name: s.preview.name);
      if (!mounted || ui.shapeSetup != s) return; // cancelled meanwhile
      setState(() => ui.shapeSetup = null);
      if (img == null) {
        _toast('Could not apply the shape');
        return;
      }
      c.add(img);
    } finally {
      _applyingShape = false;
    }
  }

  void _cancelShapeSetup() => setState(() => ui.shapeSetup = null);

  void _onElementTool(EditorElement e, ToolSpec s) {
    _dropPicked();
    if (!_elementReady(e, s.id)) return; // Disabled tool: nothing to open
    switch (s.id) {
      case 'delete':
        layers.remove(e.id);
        return;
      case 'copy':
        layers.duplicate(e.id);
        return;
      case 'to_front':
        layers.moveLayer(e.id, 1 << 20);
        return;
      case 'to_back':
        layers.moveLayer(e.id, -(1 << 20));
        return;
      case 'lock':
        layers.toggleLock(e);
        return;
      case 'group':
        if (groupMembers(c.project, e).length > 1) {
          layers.ungroup(e);
          _toast('Ungrouped');
        } else {
          // Mark an area on the canvas: layers inside it group automatically.
          setState(() {
            ui.toolsOpen = true; // its Group button shows / cancels the marking
            ui.startMarquee();
          });
          _toast('Drag on the canvas to mark the layers to group');
        }
        return;
      case 'edit':
        if (e.type == ElementType.text) editTextDialog(context, c, e);
        if (vectorKindOf(e) == 'shape') {
          final src = vectorSource(e);
          if (src != null)
            _openShapeSetup(ShapeSetupSession.forEdit(c.project, src));
        }
        return;
      case 'crop':
        // An image's Crop goes STRAIGHT into the freeform 8-point editor (no
        // bottom panel); Corner Radius, rotate and flip are inside it.
        if (e.type == ElementType.image) {
          setState(() => ui.sub = null);
          openImageCrop(context, c, e);
          return;
        }
        break;
      case 'replace':
        // Opens the gallery straight away; the picked photo takes this layer's place.
        if (e.type == ElementType.image) {
          setState(() => ui.sub = null);
          ImageController.replaceFromGallery(c, e);
        }
        return;
    }
    _toggleSub(s.id);
  }

  /// Background > Transparent, double tap: cycles the canvas preview
  /// Dark (default) -> Gray -> Light checkerboard (always a checkerboard,
  /// never flat white). Preview only - the saved project and PNG export keep
  /// real transparency. If the background is not transparent yet, the first
  /// double tap makes it transparent (Dark Checkerboard).
  void _onTabToolDoubleTap(ToolSpec s) {
    if (ui.nav != NavTab.background || s.id != 'transparent') return;
    setState(() => ui.sub = null);
    if (!c.project.isTransparentBg) {
      c.transparentPreview = TransparentPreview.defaultPreview;
      BackgroundController.setTransparent(c);
    } else {
      c.cycleTransparentPreview();
    }
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text('Preview: ${c.transparentPreview.label}'),
          duration: const Duration(milliseconds: 1200),
        ),
      );
  }

  void _onTabTool(ToolSpec s) {
    _dropPicked();
    if (!_tabReady(s.id)) return; // Disabled tool: nothing to open
    switch (ui.nav) {
      case NavTab.filter:
        if (s.id == 'template') {
          _openTemplates();
          return;
        }
        break;
      case NavTab.text:
        if (s.id == 'add_text') addTextWithDialog(context, c);
        return;
      case NavTab.elements:
        if (s.id == 'import') {
          addPhoto(context, c);
          return;
        }
        if (s.id == 'shapes') {
          showShapePicker(
            context,
            (choice) => _openShapeSetup(ShapeController.beginSetup(c, choice)),
          );
          return;
        }
        break;
      case NavTab.background:
        if (s.id == 'transparent') {
          setState(() => ui.sub = null);
          // Default preview: Dark Checkerboard (never plain white).
          c.transparentPreview = TransparentPreview.defaultPreview;
          BackgroundController.setTransparent(c);
          return;
        }
        if (s.id == 'gallery') {
          setState(() => ui.sub = null);
          BackgroundPanel.pickPhoto(context, c);
          return;
        }
        if (s.id == 'image_size') {
          // A dialog (OK / Cancel), not a bottom panel.
          setState(() => ui.sub = null);
          BackgroundPanel.showSizeDialog(context, c);
          return;
        }
        if (s.id == 'crop') {
          setState(() => ui.sub = null);
          openBackgroundCrop(context, c);
          return;
        }
        break;
      case NavTab.brush:
        {
          // Brush / Pencil / Marker / Eraser: choose the drawing tool, then the
          // normal toggle opens / closes its panel (the canvas draws while open).
          final drawTool = DrawSettings.toolOfId(s.id);
          if (drawTool != null) {
            DrawSettings.tool = drawTool;
            break;
          }
          if (s.id == 'clear') {
            _clearDrawing();
            return;
          }
          break;
        }
      default:
        break;
    }
    _toggleSub(s.id);
  }

  /// Brush > Clear: removes the strokes of the drawing layer (one Undo step).
  void _clearDrawing() {
    final r = DrawController.clear(c, c.selected);
    final m = ScaffoldMessenger.of(context)..hideCurrentSnackBar();
    switch (r) {
      case DrawClearResult.cleared:
        m.showSnackBar(
          SnackBar(
            content: const Text('Drawing cleared'),
            action: SnackBarAction(label: 'Undo', onPressed: c.undo),
          ),
        );
        break;
      case DrawClearResult.nothing:
        m.showSnackBar(const SnackBar(content: Text('Nothing to erase')));
        break;
      case DrawClearResult.locked:
        m.showSnackBar(
          const SnackBar(
            content: Text('Drawing layer is locked — unlock it first'),
          ),
        );
        break;
    }
  }

  void _onNavTap(NavTab t) => setState(() {
        gestures.onPick = null;
        _dropPicked();
        // Coming from another option: that option's toolbar starts at the
        // beginning. Re-tapping the current option keeps its scroll position.
        if (t != ui.nav || ui.elementBar)
          ToolbarScrollMemory.resetForTab(t.name);
        ui.nav = t;
        ui.sub = null;
        ui.elementBar = false;
      });

  /// Toggle state of a toolbar button (Lock on; Brush tool being adjusted).
  bool _toolOn(EditorElement? es, ToolSpec s) {
    if (es != null) return s.id == 'lock' && es.locked;
    // Brush tab: while Size / Opacity / Color is open, the tool being adjusted
    // stays highlighted.
    return ui.nav == NavTab.brush &&
        (ui.sub == 'brush_size' || ui.sub == 'opacity' || ui.sub == 'color') &&
        s.id == DrawSettings.tool.name;
  }

  /// A tool is usable only when it has a working feature / option / action
  /// behind it (and its own conditions hold). Otherwise it is Disabled
  /// automatically and becomes active as soon as something usable exists.
  bool _toolEnabled(
    EditorElement? es,
    ToolSpec s,
    EditorElement? sel,
    bool locked,
  ) {
    final hasFeature = es != null ? _elementReady(es, s.id) : _tabReady(s.id);
    if (!hasFeature) return false; // no usable option or action: Disabled
    return _toolConditionsMet(es, s, sel, locked);
  }

  bool _toolConditionsMet(
    EditorElement? es,
    ToolSpec s,
    EditorElement? sel,
    bool locked,
  ) {
    // Canvas locked by the Selective Color Eraser: only its own button (to
    // switch the mode off again) stays usable.
    if (locked && es != null && s.id != 'erase_color') return false;
    // Background Crop is available for every background (photo, colour,
    // gradient, design, transparent).
    if (es == null && ui.nav == NavTab.background && s.id == 'crop') {
      return BackgroundController.canCropBackground(c.project);
    }
    // The background photo in Ambient Mode cannot be removed: "Transparent"
    // (remove the whole background) is off then.
    if (es == null && ui.nav == NavTab.background && s.id == 'transparent') {
      return !BackgroundController.canEditPhoto(c.project);
    }
    // Mask works only on a selected layer.
    if (es == null && ui.nav == NavTab.brush && s.id == 'mask') {
      return sel != null;
    }
    if (es == null && ui.nav == NavTab.brush && s.id == 'clear') {
      return DrawController.canClear(c.project, sel);
    }
    return true;
  }

  /// true when the open option should stay open because the selection moved
  /// from one text layer ([prevId]) to another one ([sel]) that has the option too.
  bool _keepOptionOnText(String? prevId, EditorElement? sel) {
    final sub = ui.sub;
    if (sub == null || !ui.elementBar || sel == null || prevId == null)
      return false;
    if (sel.type != ElementType.text) return false;
    EditorElement? prev;
    for (final x in c.project.elements) {
      if (x.id == prevId) prev = x;
    }
    if (prev == null || prev.type != ElementType.text) return false;
    return findSpec(toolsForElement(sel), sub) != null &&
        _elementReady(sel, sub);
  }

  // ---------------- Tools line toolbar ----------------

  void _toggleTools() => setState(() {
        gestures.onPick = null;
        ui.toolsOpen = !ui.toolsOpen;
        if (!ui.toolsOpen) ui.stopMarquee();
      });

  void _toggleMarquee() {
    setState(() => ui.marquee ? ui.stopMarquee() : ui.startMarquee());
    if (ui.marquee) _toast('Drag on the canvas to mark the layers to group');
  }

  /// The colour picked with the Picker, while its Color panel is open.
  PickedColor? _picked;

  void _dropPicked() {
    _picked = null;
  }

  /// The usual Color / Gradient panel, bound to the picked colour only.
  Widget _pickedField(PickedColor pick) => PaintField(
        key: ObjectKey(pick),
        host: c,
        value: pick.value,
        standalone: true,
        allowNone: true, // "none" makes the picked colour invisible
        apply: pick.apply,
        restore: pick.restore,
      );

  /// Picker: the next touch on the main canvas opens the normal Color panel
  /// of whatever is there (a layer, or the background).
  void _startPicker() {
    setState(() {
      ui.toolsOpen = false;
      ui.stopMarquee();
      ui.sub = null;
      gestures.onPick = _pickAt;
    });
    _toast('Touch a color on the canvas');
  }

  /// Background colour at [point] (null when it is transparent there).
  Future<int?> _canvasColorAt(Offset point) async {
    final rec = dart_ui.PictureRecorder();
    final canvas = Canvas(rec)..translate(-point.dx, -point.dy);
    paintProject(canvas, c.project, c.assets);
    final picture = rec.endRecording();
    final image = await picture.toImage(1, 1);
    final d = await image.toByteData(format: dart_ui.ImageByteFormat.rawStraightRgba);
    image.dispose();
    picture.dispose();
    if (d == null || d.getUint8(3) < 8) return null;
    return (d.getUint8(0) << 16) | (d.getUint8(1) << 8) | d.getUint8(2);
  }

  Future<void> _pickAt(Offset point) async {
    gestures.onPick = null;
    final p = c.project;
    EditorElement? hit;
    var color = 0;
    // Topmost layer that really has a visible pixel at this point.
    for (final e in p.elements.reversed.toList()) {
      if (!ElementExtensionRegistry.isVisible(e)) continue;
      final rec = dart_ui.PictureRecorder();
      final canvas = Canvas(rec)..translate(-point.dx, -point.dy);
      paintElement(canvas, e, c.assets);
      final picture = rec.endRecording();
      final image = await picture.toImage(1, 1);
      final data = await image.toByteData(format: dart_ui.ImageByteFormat.rawStraightRgba);
      image.dispose();
      picture.dispose();
      if (data != null && data.getUint8(3) > 24) {
        hit = e;
        color = (data.getUint8(0) << 16) | (data.getUint8(1) << 8) | data.getUint8(2);
        break;
      }
    }
    if (!mounted) return;
    final e = hit;
    if (e == null) {
      // Background: its own Color / Gradient panel.
      c.select(null);
      setState(() {
        ui.selSeen = null;
        ui.nav = NavTab.background;
        ui.elementBar = false;
        ui.sub = null;
      });
      final rgb = await _canvasColorAt(point);
      if (!mounted || rgb == null) return;
      final spec = findSpec(navTools(NavTab.background), 'color');
      if (spec == null) return;
      _onTabTool(spec);
      setState(() => _picked = PickedColor(c, null, rgb));
      return;
    }
    c.select(e.id);
    setState(() {
      ui.selSeen = e.id;
      ui.elementBar = true;
      ui.sub = null;
    });
    if (e.locked) {
      _toast('This layer is locked');
      return;
    }
    if (e.type == ElementType.image && e.file.isNotEmpty) {
      final img = await ImageStore.load('${c.assets}/${e.file}');
      final bd = await img?.toByteData(format: dart_ui.ImageByteFormat.rawStraightRgba);
      if (!mounted) return;
      if (img != null && bd != null) {
        final n = canvasToImageNorm(e, point);
        final x = (n.dx * img.width).floor().clamp(0, img.width - 1);
        final y = (n.dy * img.height).floor().clamp(0, img.height - 1);
        final i = (y * img.width + x) * 4;
        color = (bd.getUint8(i) << 16) | (bd.getUint8(i + 1) << 8) | bd.getUint8(i + 2);
      }
    }
    final spec = findSpec(toolsForElement(e), 'color');
    if (spec == null) return;
    _onElementTool(e, spec);
    setState(() => _picked = PickedColor(c, e.id, color));
  }

  // A tap on the canvas (not a drag, not a zoom) hides the Tools toolbar.
  int _fingers = 0;
  Offset? _tapStart;

  void _canvasDown(PointerDownEvent e) {
    _fingers++;
    _tapStart =
        (_fingers == 1 && ui.toolsOpen && !ui.marquee) ? e.position : null;
  }

  void _canvasUp(PointerUpEvent e) {
    if (_fingers > 0) _fingers--;
    final start = _tapStart;
    _tapStart = null;
    if (start != null && (e.position - start).distance < 18) _toggleTools();
  }

  /// Buttons of the Tools toolbar. They act on the selected layer; a grouped
  /// layer stands for its whole group.
  List<EditorToolItem> _toolItems() {
    final sel = c.selected;
    // the selected layer when it may be changed / when it belongs to a group
    final free = (sel != null && !sel.locked) ? sel : null;
    final group = (sel != null && groupMembers(c.project, sel).length > 1)
        ? sel
        : null;
    final flip =
        (free != null && group == null && LayerController.canFlip(free))
            ? free
            : null;
    final canGroup =
        c.project.elements.where((x) => x.visible && !x.locked).length >= 2;
    return [
      // One button: Group, or Ungroup while a grouped layer is selected.
      EditorToolItem(
        icon: group == null ? AppIcons.group : AppIcons.unlink,
        label: group == null ? 'Group' : 'Ungroup',
        selected: ui.marquee,
        onTap: group != null
            ? () {
                ui.stopMarquee();
                layers.ungroup(group);
                _toast('Ungrouped');
              }
            : (ui.marquee || canGroup)
                ? _toggleMarquee
                : null,
      ),
      EditorToolItem(
        icon: AppIcons.pipette,
        label: 'Picker',
        onTap: _startPicker,
        sepAfter: true,
      ),
      EditorToolItem(
        icon: AppIcons.copy,
        label: 'Duplicate',
        onTap: free == null
            ? null
            : () {
                if (group != null) {
                  layers.duplicateGroup(free);
                } else {
                  layers.duplicate(free.id);
                }
              },
      ),
      EditorToolItem(
        icon: AppIcons.crosshair,
        label: 'Center',
        onTap: free == null ? null : () => layers.centerWithGroup(free),
      ),
      EditorToolItem(
        icon: AppIcons.flipH,
        label: 'Flip H',
        onTap: flip == null
            ? null
            : () => layers.flip(flip.id, horizontal: true),
      ),
      EditorToolItem(
        icon: AppIcons.flipV,
        label: 'Flip V',
        onTap: flip == null
            ? null
            : () => layers.flip(flip.id, horizontal: false),
      ),
      EditorToolItem(
        icon: AppIcons.bringFront,
        label: 'To Front',
        onTap: free == null
            ? null
            : () => layers.moveWithGroup(free, toFront: true),
      ),
      EditorToolItem(
        icon: AppIcons.sendBack,
        label: 'To Back',
        onTap: free == null
            ? null
            : () => layers.moveWithGroup(free, toFront: false),
      ),
      EditorToolItem(
        icon: AppIcons.lock,
        label: 'Lock',
        onTap: free == null
            ? null
            : () {
                if (group != null) {
                  layers.lockGroup(free);
                } else {
                  layers.toggleLock(free);
                }
                _toast('Locked — unlock it in Layers');
              },
      ),
      EditorToolItem(
        icon: AppIcons.trash,
        label: 'Delete',
        onTap: free == null
            ? null
            : () => layers.removeMany([
                  for (final m in groupMembers(c.project, free))
                    if (!m.locked) m.id,
                ]),
      ),
    ];
  }

  /// The canvas with the Tools toolbar floating over its top edge. The canvas
  /// itself is never resized or moved by it.
  Widget _withTools(Widget canvas, {required bool show}) => Stack(
        fit: StackFit.expand,
        children: [
          Listener(
            onPointerDown: _canvasDown,
            onPointerUp: _canvasUp,
            onPointerCancel: (_) {
              if (_fingers > 0) _fingers--;
              _tapStart = null;
            },
            child: canvas,
          ),
          if (show)
            Positioned(
              left: 8,
              right: 8,
              top: 6,
              child: Align(
                alignment: Alignment.topCenter,
                child: EditorToolsBar(items: _toolItems()),
              ),
            ),
        ],
      );

  // ---------------- build ----------------

  @override
  Widget build(BuildContext context) {
    _wide = isWideLayout(context);
    final dock = _wide ? SideDockMetrics.of(context) : null;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        if (ui.shapeSetup != null) {
          _cancelShapeSetup(); // Back closes the setup first
        } else if ((_lockedCanvas || _eraseColorOpen) && ui.sub != null) {
          _onPanelClose(); // Back = Close of the open option
        } else if (ui.toolsOpen &&
            !gestures.canvasLocked &&
            !c.sessionOpen) {
          _toggleTools(); // Back closes the Tools toolbar
        } else {
          _exit();
        }
      },
      child: ListenableBuilder(
        // The Canvas Lock setting (Home menu) is followed live.
        listenable: Listenable.merge([c, AppSettings.instance]),
        builder: (context, _) {
          final sel = c.selected;

          // Letters picked by a long press only live while a letter option (Color,
          // Texture, Opacity, Font, Style, Size, Spacing) of that same text is
          // open: any other option / layer / Close / Done ends it.
          final letters = TextLetterSelection.instance;
          if (letters.elementId != null &&
              (sel?.id != letters.elementId ||
                  !kTextLetterToolIds.contains(ui.sub))) {
            letters.clear();
          }

          // When the selection changes, fix the toolbar mode (stay in the tab if Filters is open)
          // (the photo background in Ambient Mode counts as a selection too: the
          // gesture already opened its Background > Ambient panel)
          final selKey =
              sel?.id ?? (c.bgPhotoSelected ? kBgPhotoSelectionId : null);
          if (selKey != ui.selSeen) {
            final prev = ui.selSeen;
            ui.selSeen = selKey;
            final stayInFilters = !ui.elementBar &&
                ui.nav == NavTab.filter &&
                ui.sub == 'filters';
            // Brush tab: choosing / releasing a layer to mask - or a drawing tool
            // creating its own drawing layer - keeps the open panel
            // (Elements > Arrow does the same: each drag makes a new arrow layer.)
            final stayInMask = !ui.elementBar &&
                ui.sub != null &&
                // Mask closes when its layer is deselected.
                !(ui.sub == 'mask' && sel == null) &&
                (ui.nav == NavTab.brush ||
                    (ui.nav == NavTab.elements &&
                        (ui.sub == 'arrow' || ui.sub == 'bezier')));
            // keep the Ambient panel open when the photo is just deselected
            // (or Ambient Mode was switched off from that panel)
            final bgOnly = selKey == kBgPhotoSelectionId ||
                (selKey == null && prev == kBgPhotoSelectionId);
            if (!stayInFilters && !stayInMask && !bgOnly) {
              if (_keepOptionOnText(prev, sel)) {
                // An option is open and another TEXT was tapped: the same option
                // now works on that text (no need to open it again).
                ui.elementBar = true;
              } else {
                ui.sub = null;
                ui.elementBar = sel != null;
              }
            }
          }

          // Drawing layers stay drawing layers forever (never baked into a
          // picture), so Brush work can always be erased / edited again.

          final setup = ui.shapeSetup;
          final EditorElement? es = ui.elementBar ? sel : null;
          final items = es != null ? toolsForElement(es) : navTools(ui.nav);
          final lockedCanvas = _lockedCanvas;
          final parts = lockedCanvas
              ? (es != null ? _elementParts(es) : _tabParts(sel))
              : null;
          final panel = lockedCanvas
              ? null
              : (es != null ? _elementPanel(es) : _tabPanel(sel));
          _syncSession(es);
          final sessionOpen = c.sessionOpen;
          final barsH = barsHeight(context);
          // Selective Color Eraser: everything else is locked while its panel is
          // open (derived from the open panel, so it can never stay stuck).
          final locked = gestures.canvasLocked;
          // Selective Color Eraser open: its own toolbar (Close / Remove, inside
          // the panel) replaces the normal Toolbar + Navigation Bar.
          final eraseMode = es != null &&
              es.type == ElementType.image &&
              ui.sub == 'erase_color';

          final showTools = ui.toolsOpen && !locked && !sessionOpen;

          return Scaffold(
            // Locked canvas: not even the keyboard may move it.
            resizeToAvoidBottomInset: !lockedCanvas,
            appBar: AppBar(
              scrolledUnderElevation: 0,
              surfaceTintColor: Colors.transparent,
              leading: IconButton(
                iconSize: kEditorBarIconSize,
                icon: AppIcon(setup != null ? AppIcons.close : AppIcons.back),
                onPressed: setup != null ? _cancelShapeSetup : _exit,
              ),
              title: setup != null
                  ? Text(
                      setup.isEditing
                          ? 'Edit Size & Position'
                          : 'Set Size & Position',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    )
                  : const SizedBox.shrink(),
              titleSpacing: 0,
              // No Maintain Ratio in the top bar: it lives only inside the
              // Relative Size panel (default off).
              actions: setup != null
                  ? const <Widget>[SizedBox(width: 8)]
                  : [
                      IconButton(
                        iconSize: kEditorBarIconSize,
                        tooltip: 'Layers',
                        icon: const AppIcon(AppIcons.layers),
                        onPressed: (locked || sessionOpen)
                            ? null
                            : () => showLayerPanel(context, c),
                      ),
                      IconButton(
                        iconSize: kEditorBarIconSize,
                        tooltip: 'Undo',
                        icon: const AppIcon(AppIcons.undo),
                        onPressed: (c.canUndo && !locked && !sessionOpen)
                            ? c.undo
                            : null,
                      ),
                      IconButton(
                        iconSize: kEditorBarIconSize,
                        tooltip: 'Redo',
                        icon: const AppIcon(AppIcons.redo),
                        onPressed: (c.canRedo && !locked && !sessionOpen)
                            ? c.redo
                            : null,
                      ),
                      IconButton(
                        iconSize: kEditorBarIconSize,
                        tooltip: 'Export',
                        icon: const AppIcon(AppIcons.share),
                        onPressed: (locked || sessionOpen)
                            ? null
                            : () => showExportPanel(context, c),
                      ),
                      IconButton(
                        iconSize: kEditorBarIconSize,
                        tooltip: 'Tools',
                        icon: const AppIcon(AppIcons.tools),
                        color: showTools
                            ? Theme.of(context).colorScheme.primary
                            : null,
                        style: IconButton.styleFrom(
                          backgroundColor: showTools
                              ? Theme.of(context).colorScheme.primaryContainer
                              : null,
                        ),
                        onPressed:
                            (locked || sessionOpen) ? null : _toggleTools,
                      ),
                      const SizedBox(width: 4),
                    ],
            ),
            body: setup != null && dock != null
                ? Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      // same place as the dock (left): the canvas does not move
                      SizedBox(
                        width: dock.total,
                        child: ShapeSetupPanel(
                          host: c,
                          session: setup,
                          onApply: _applyShapeSetup,
                          onCancel: _cancelShapeSetup,
                          height: double.infinity,
                        ),
                      ),
                      Expanded(
                        // same wrapper as the normal view: zoom / pan are kept
                        child: _withTools(
                          EditorCanvas(
                            c: c,
                            gestures: gestures,
                            setup: setup,
                          ),
                          show: false,
                        ),
                      ),
                    ],
                  )
                : setup != null
                    ? Column(
                        children: [
                          // same canvas, same place; only the controls moved to the bottom
                          Expanded(
                            child: EditorCanvas(
                              c: c,
                              gestures: gestures,
                              setup: setup,
                            ),
                          ),
                          ShapeSetupPanel(
                            host: c,
                            session: setup,
                            onApply: _applyShapeSetup,
                            onCancel: _cancelShapeSetup,
                            height: lockedCanvas ? barsH : null,
                          ),
                        ],
                      )
                    : dock != null
                        ? Row(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              // Fixed area (left): it is the same size whether the bars
                              // or an option are shown, so the canvas never moves.
                              SizedBox(
                                width: dock.total,
                                child: parts != null
                                    ? SideDockSheet(
                                        key: ValueKey('side-${ui.sub}'),
                                        spec: parts.spec,
                                        body: parts.bare
                                            ? PanelActions(
                                                onClose: _closeOption,
                                                onDone: _doneOption,
                                                child: parts.body,
                                              )
                                            : parts.body,
                                        bare: parts.bare,
                                        scrollBody:
                                            !_selfConfirming.contains(ui.sub) &&
!_isPaintPanel(parts.body),
                                        doneLabel: _doneLabel,
                                        onClose: _onPanelClose,
                                        onDone: _onPanelDone,
                                      )
                                    : SideDock(
                                        key: ValueKey(
                                          es != null
                                              ? 'sd-el-${es.type.name}'
                                              : 'sd-${ui.nav.name}',
                                        ),
                                        scrollKey: es != null
                                            ? 'el-${es.type.name}'
                                            : 'tab-${ui.nav.name}',
                                        metrics: dock,
                                        items: items,
                                        activeId: ui.sub,
                                        navCurrent: es != null ? null : ui.nav,
                                        onNav: _onNavTap,
                                        isReady: (s) => es != null
                                            ? _elementReady(es, s.id)
                                            : _tabReady(s.id),
                                        isOn: (s) => _toolOn(es, s),
                                        isEnabled: (s) =>
                                            _toolEnabled(es, s, sel, locked),
                                        onTool: (s) => es != null
                                            ? _onElementTool(es, s)
                                            : _onTabTool(s),
                                        onDoubleTap: es == null
                                            ? _onTabToolDoubleTap
                                            : null,
                                      ),
                              ),
                              Expanded(
                                child: _withTools(
                                  EditorCanvas(c: c, gestures: gestures),
                                  show: showTools,
                                ),
                              ),
                            ],
                          )
                        : Stack(
                            children: [
                          Column(
                            children: [
                              Expanded(
                                child: _withTools(
                                  EditorCanvas(c: c, gestures: gestures),
                                  show: showTools,
                                ),
                              ),
                              AnimatedSize(
                                duration: const Duration(milliseconds: 180),
                                alignment: Alignment.topCenter,
                                child: panel ??
                                    const SizedBox(width: double.infinity),
                              ),
                              if (parts != null)
                                // keeps the bars' space, so the canvas never moves
                                SizedBox(height: barsH)
                              else if (!eraseMode) ...[
                                ColoredBox(
                                  // solid bar behind the tool options
                                  color: AppPalette.of(context)
                                      .toolbarBackground,
                                  child: ToolBarView(
                                  key: ValueKey(
                                    es != null
                                        ? 'el-${es.type.name}'
                                        : 'tab-${ui.nav.name}',
                                  ),
                                  scrollKey: es != null
                                      ? 'el-${es.type.name}'
                                      : 'tab-${ui.nav.name}',
                                  items: items,
                                  activeId: ui.sub,
                                  isReady: (s) => es != null
                                      ? _elementReady(es, s.id)
                                      : _tabReady(s.id),
                                  isOn: (s) => _toolOn(es, s),
                                  isEnabled: (s) =>
                                      _toolEnabled(es, s, sel, locked),
                                  onTap: (s) => es != null
                                      ? _onElementTool(es, s)
                                      : _onTabTool(s),
                                  onDoubleTap: es == null
                                      ? _onTabToolDoubleTap
                                      : null,
                                ),
                                ),
                                EditorBottomNav(
                                  current: es != null ? null : ui.nav,
                                  onSelect: _onNavTap,
                                ),
                              ],
                            ],
                          ),
                          // The open option: 25% taller than the bars. It grows
                          // upward OVER the canvas area, which is not resized.
                          if (parts != null)
                            Positioned(
                              left: 0,
                              right: 0,
                              bottom: 0,
                              child: DynamicBarSheet(
                                  key: ValueKey('dyn-${ui.sub}'),
                                  height: barsH * 1.25,
                                  spec: parts.spec,
                                  body: parts.bare
                                      ? PanelActions(
                                          onClose: _closeOption,
                                          onDone: _doneOption,
                                          child: parts.body,
                                        )
                                      : parts.body,
                                  bare: parts.bare,
                                  scrollBody:
                                      !_selfConfirming.contains(ui.sub) &&
!_isPaintPanel(parts.body),
                                  doneLabel: _doneLabel,
                                  onClose: _onPanelClose,
                                  onDone: _onPanelDone,
                                ),
                            ),
                        ],
                      ),
          );
        },
      ),
    );
  }
}
