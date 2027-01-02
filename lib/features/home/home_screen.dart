import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../../app/routes.dart';
import '../../app/theme/app_theme.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/services/app_settings.dart';
import '../../core/services/image_service.dart';
import '../../shared/icons/icons.dart';
import '../../core/utils/raster_cache.dart';
import '../../core/utils/bg_photo_geometry.dart';
import '../../core/utils/id_generator.dart';
import '../../shared/color/paint_value.dart';
import '../../shared/crop/crop_fit.dart';
import '../../shared/gallery/gallery_picker.dart';
import '../../core/services/project_service.dart';
import '../../shared/crop/background_upload.dart';
import '../background/background_controller.dart';
import '../editor/editor_controller.dart';
import '../templates/template_picker.dart';
import '../templates/template_store.dart';
import 'all_projects_page.dart';
import 'home_design.dart';
import 'home_menu.dart';
import 'home_search_page.dart';
import 'project_actions.dart';
import '../../app/theme/colors.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  List<ProjectInfo>? items;
  String _quote = nextHomeQuote();
  bool _historyOpen = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final l = await ProjectService.history();
    PaintingBinding.instance.imageCache.clear();
    if (mounted) setState(() => items = l);
    // A project without a (current) preview gets one drawn now.
    if (await ProjectService.ensureThumbs(l.take(kHomeProjectCount).toList()) && mounted) {
      final fresh = await ProjectService.history();
      if (mounted) setState(() => items = fresh);
    }
  }

  Future<void> _openEditor(EditorController c) async {
    // An editor can hand over the next project (a template started from
    // Filter > Template): open it in the same place, without showing Home.
    EditorController? next = c;
    while (next != null && mounted) {
      final current = next;
      ProjectService.hold(current.dir);
      final route = editorRoute(current);
      next = await Navigator.push<EditorController>(context, route);
      current.cancelAutosave();
      ProjectService.release(current.dir);
      if (next == null) {
        await route.completed; // the closing animation is over
        // The closed project's pictures are large: free their memory.
        ImageStore.retainOnly(const <String>{});
        RasterCache.clear();
      }
    }
    if (mounted) setState(() => _quote = nextHomeQuote(_quote));
    _load();
  }

  Future<void> _open(String dir) async {
    final o = await ProjectService.open(dir);
    await _openEditor(EditorController(o.project, o.dir));
  }

  Future<void> _newBlank(double w, double h) async {
    final o = await ProjectService.create('Project', w, h);
    await _openEditor(EditorController(o.project, o.dir));
  }

  /// New project from a template: an exact, independent copy of the saved
  /// design (canvas size, background, every layer, picture and font). The
  /// template itself is never changed.
  Future<void> _newFromTemplate(TemplateInfo t) async {
    try {
      final dir = await TemplateStore.instance.createProject(t);
      final o = await ProjectService.open(dir);
      await _openEditor(EditorController(o.project, o.dir));
    } on TemplateException catch (e) {
      _toast(e.message);
    } catch (_) {
      _toast('Could not open the template');
    }
  }

  void _toast(String text) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
          SnackBar(content: Text(text), duration: const Duration(seconds: 3)));
  }

  /// Home > Template: the built-in templates are always offered here too
  /// (same list as Filter > Template), next to the saved / uploaded ones.
  void _showTemplates() => showTemplatePicker(context,
      onPick: _newFromTemplate, includeDefaults: true);

  /// New project from a photo: the picture becomes the BACKGROUND (never an
  /// overlay layer), through the shared Upload -> Freeform Crop -> Confirm flow.
  /// Cancelling the crop creates nothing. The canvas takes the confirmed crop's
  /// shape, so the background fills it exactly.
  Future<void> _newFromPhoto() async {
    final pick = await pickBackgroundPhoto(context, theme: AppTheme.dark());
    if (pick == null) return;
    final size = canvasSizeForPick(pick);
    final o =
        await ProjectService.create('Project', size.width, size.height);
    final name = await importBackgroundPick(pick, '${o.dir}/assets');
    if (name != null)
      BackgroundController.applyPhoto(o.project, name, pick.settings);
    final c = EditorController(o.project, o.dir);
    await c.save();
    await _openEditor(c);
  }

  /// Home > Filter: straight to the gallery, then the chosen picture opens in
  /// the editor as the BACKGROUND (never an overlay / PIP layer) with the
  /// Filter option already open.
  Future<void> _filterFromGallery() async {
    final path = await pickGalleryImage();
    if (path == null) return;
    final probe = await ImageStore.load(path);
    if (probe == null) return;
    final size =
        photoCanvasSize(probe.width.toDouble(), probe.height.toDouble());
    ImageStore.evict(path); // only needed for its size
    final o =
        await ProjectService.create('Project', size.width, size.height);
    final imported = await importImageFile(path, '${o.dir}/assets');
    if (imported == null) return;
    BackgroundController.applyPhoto(
        o.project,
        imported.fileName,
        PhotoSettings(
            photoW: size.width, photoH: size.height, fitCanvas: true));
    final c = EditorController(o.project, o.dir)
      ..openNav = 'filter'
      ..openSub = 'filters';
    await c.save();
    await _openEditor(c);
  }

  /// Home > Collage: pick a frame, then the pictures for its cells.
  void _showCollage() {
    showModalBottomSheet<void>(
      context: context,
      builder: (ctx) => SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text('Collage',
                  style: TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
              const SizedBox(height: 4),
              Text('Choose a frame, then pick the pictures',
                  style: TextStyle(
                      fontSize: 13,
                      color: Theme.of(ctx).colorScheme.onSurfaceVariant)),
              const SizedBox(height: 14),
              GridView.count(
                crossAxisCount: 4,
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                mainAxisSpacing: 12,
                crossAxisSpacing: 12,
                children: [
                  for (final frame in _collageFrames)
                    InkWell(
                      onTap: () {
                        Navigator.pop(ctx);
                        _collageFromFrame(frame);
                      },
                      child: _CollageFramePreview(frame: frame),
                    ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _collageFromFrame(List<Rect> frame) async {
    final paths = await pickGalleryImages();
    if (paths.isEmpty) return;
    const size = 1080.0, gap = 12.0;
    final o = await ProjectService.create('Collage', size, size);
    for (var i = 0; i < frame.length && i < paths.length; i++) {
      final imported = await importImageFile(paths[i], '${o.dir}/assets');
      if (imported == null) continue;
      final cell = Rect.fromLTRB(
        frame[i].left * size + gap / 2,
        frame[i].top * size + gap / 2,
        frame[i].right * size - gap / 2,
        frame[i].bottom * size - gap / 2,
      );
      final e = EditorElement(
        id: uid(),
        type: ElementType.image,
        name: 'Image',
        x: cell.center.dx,
        y: cell.center.dy,
        w: cell.width,
        h: cell.height,
        file: imported.fileName,
        imgW: imported.width,
        imgH: imported.height,
      );
      cropToRatio(e, cell.width / cell.height);
      e.h = cell.height;
      o.project.elements.add(e);
    }
    // Collages keep their white gaps between the pictures.
    if (o.project.elements.isNotEmpty) o.project.bgKind = kBgColor;
    final c = EditorController(o.project, o.dir);
    await c.save();
    await _openEditor(c);
  }

  /// Project History slides in from the right (after the pull at the end of
  /// My Project, or from Search).
  Future<void> _openAll() async {
    if (_historyOpen) return;
    _historyOpen = true;
    await Navigator.push(
      context,
      PageRouteBuilder<void>(
        transitionDuration: const Duration(milliseconds: 420),
        reverseTransitionDuration: const Duration(milliseconds: 280),
        pageBuilder: (_, __, ___) =>
            AllProjectsPage(onOpen: (p) => _open(p.dir)),
        transitionsBuilder: (_, animation, __, child) {
          final a = CurvedAnimation(
              parent: animation,
              curve: Curves.easeOutCubic,
              reverseCurve: Curves.easeInCubic);
          return SlideTransition(
            position:
                Tween(begin: const Offset(1, 0), end: Offset.zero).animate(a),
            child: FadeTransition(
                opacity: Tween(begin: 0.4, end: 1.0).animate(a), child: child),
          );
        },
      ),
    );
    _historyOpen = false;
    _load();
  }

  void _showNew() => showNewProjectSheet(
        context,
        onFromPhoto: _newFromPhoto,
        onBlank: _newBlank,
      );

  /// A blank project that opens with a tab (and option) already chosen.
  Future<void> _newWithTool(String nav, [String? sub]) async {
    final o = await ProjectService.create('Project', 1080, 1080);
    final c = EditorController(o.project, o.dir)
      ..openNav = nav
      ..openSub = sub;
    await _openEditor(c);
  }

  /// Everything the search page can find besides projects and templates.
  List<SearchFeature> _features() => [
        SearchFeature('Filter', 'Pick a photo and apply filters', AppIcons.sliders,
            _filterFromGallery,
            keywords: 'effect adjust photo ফিল্টার'),
        SearchFeature('Template', 'Start from a template', AppIcons.template,
            _showTemplates,
            keywords: 'design টেমপ্লেট'),
        SearchFeature('Remove BG', 'Start from a photo', AppIcons.imagePlus,
            _newFromPhoto,
            keywords: 'background remove erase ব্যাকগ্রাউন্ড'),
        SearchFeature('Collage', 'Several pictures in one frame', AppIcons.images,
            _showCollage,
            keywords: 'grid frame কোলাজ'),
        SearchFeature('Create New Project', 'Photo or blank canvas',
            AppIcons.plus, _showNew,
            keywords: 'new blank canvas size নতুন প্রজেক্ট'),
        SearchFeature('Text', 'Opens a new canvas', AppIcons.addText,
            () => _newWithTool('text'),
            keywords: 'write font লেখা টেক্সট'),
        SearchFeature('Shapes', 'Opens a new canvas', AppIcons.shapes,
            () => _newWithTool('elements'),
            keywords: 'elements circle rectangle import শেপ'),
        SearchFeature('Arrow', 'Opens a new canvas', AppIcons.arrow,
            () => _newWithTool('elements', 'arrow'),
            keywords: 'line তীর'),
        SearchFeature('Bezier pen', 'Opens a new canvas', AppIcons.bezier,
            () => _newWithTool('elements', 'bezier'),
            keywords: 'path curve'),
        SearchFeature('Brush', 'Opens a new canvas', AppIcons.brush,
            () => _newWithTool('brush'),
            keywords: 'draw pencil marker eraser ব্রাশ আঁকা'),
        SearchFeature('Background color', 'Opens a new canvas', AppIcons.palette,
            () => _newWithTool('background', 'color'),
            keywords: 'gradient colour কালার রং'),
        SearchFeature('Project History', 'All your projects', AppIcons.history,
            _openAll,
            keywords: 'saved old হিস্টরি'),
        SearchFeature('Settings', 'Theme and layout', AppIcons.menu,
            () => showHomeMenu(context),
            keywords: 'menu theme dark light about privacy সেটিংস'),
      ];

  Future<void> _openSearch() async {
    final run = await Navigator.push<VoidCallback>(
      context,
      MaterialPageRoute<VoidCallback>(
        builder: (_) => HomeSearchPage(
          features: _features(),
          onProject: (p) => _open(p.dir),
          onTemplate: _newFromTemplate,
        ),
      ),
    );
    if (run != null && mounted) run();
  }

  Widget _menu(double sc) {
    return Semantics(
      button: true,
      label: 'Menu',
      child: InkWell(
        customBorder: const CircleBorder(),
        onTap: () => showHomeMenu(context),
        child: HomeMenuButtonFace(s: sc),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final list = items;
    final hc = HomePalette.of(context);
    final isDark = Theme.of(context).brightness == Brightness.dark;
    final greeting = AppSettings.instance.isReturningUser
        ? 'Welcome Back \u{1F44F}'
        : 'Welcome \u{1F44F}';
    return Scaffold(
      backgroundColor: hc.page,
      body: AnnotatedRegion<SystemUiOverlayStyle>(
        value: (isDark ? SystemUiOverlayStyle.light : SystemUiOverlayStyle.dark)
            .copyWith(
          statusBarColor: Colors.transparent,
          systemNavigationBarColor: hc.page,
          systemNavigationBarIconBrightness:
              isDark ? Brightness.light : Brightness.dark,
        ),
        child: SafeArea(
          child: LayoutBuilder(builder: (context, box) {
            // Everything scales with the screen width (reference ~393dp); a
            // wide screen keeps a phone-like column in the middle.
            final width = box.maxWidth.clamp(0.0, 520.0).toDouble();
            final sc = (width / 393).clamp(0.82, 1.2).toDouble();
            return Center(
              child: SizedBox(
                width: width,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Expanded(
                      child: SingleChildScrollView(
                        padding: EdgeInsets.only(top: 8 * sc, bottom: 12 * sc),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            Padding(
                              padding:
                                  EdgeInsets.fromLTRB(20 * sc, 0, 20 * sc, 0),
                              child: Row(
                                children: [
                                  Expanded(
                                    child: FittedBox(
                                      fit: BoxFit.scaleDown,
                                      alignment: Alignment.centerLeft,
                                      child: Text(
                                        greeting,
                                        maxLines: 1,
                                        style: TextStyle(
                                          fontSize: 28 * sc,
                                          fontWeight: FontWeight.w800,
                                          color: hc.ink,
                                        ),
                                      ),
                                    ),
                                  ),
                                  SizedBox(width: 8 * sc),
                                  _menu(sc),
                                ],
                              ),
                            ),
                            Padding(
                              padding: EdgeInsets.fromLTRB(
                                  20 * sc, 8 * sc, 20 * sc, 0),
                              child: Text(
                                _quote,
                                maxLines: 2,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(
                                    fontSize: 17 * sc, color: hc.ink),
                              ),
                            ),
                            SizedBox(height: 58 * sc),
                            Padding(
                              padding:
                                  EdgeInsets.symmetric(horizontal: 20 * sc),
                              child:
                                  HomeSearchBar(s: sc, onTap: _openSearch),
                            ),
                            SizedBox(height: 27 * sc),
                            // Filter / Template / Remove BG / Collage.
                            Padding(
                              padding:
                                  EdgeInsets.symmetric(horizontal: 20 * sc),
                              child: Row(
                                mainAxisAlignment:
                                    MainAxisAlignment.spaceBetween,
                                children: [
                                  HomeQuickAction(
                                    s: sc,
                                    kind: HomeQuickKind.filter,
                                    label: 'Filter',
                                    onTap: _filterFromGallery,
                                  ),
                                  HomeQuickAction(
                                    s: sc,
                                    kind: HomeQuickKind.template,
                                    label: 'Template',
                                    onTap: _showTemplates,
                                  ),
                                  HomeQuickAction(
                                    s: sc,
                                    kind: HomeQuickKind.removeBg,
                                    label: 'Remove BG',
                                    onTap: _newFromPhoto,
                                  ),
                                  HomeQuickAction(
                                    s: sc,
                                    kind: HomeQuickKind.collage,
                                    label: 'Collage',
                                    onTap: _showCollage,
                                  ),
                                ],
                              ),
                            ),
                            SizedBox(height: 34 * sc),
                            Padding(
                              padding:
                                  EdgeInsets.symmetric(horizontal: 20 * sc),
                              child: Text(
                                'My Project',
                                style: TextStyle(
                                  fontSize: 26 * sc,
                                  fontWeight: FontWeight.w800,
                                  color: hc.heading,
                                ),
                              ),
                            ),
                            SizedBox(height: 22 * sc),
                            if (list == null)
                              SizedBox(height: 164 * sc)
                            else if (list.isEmpty)
                              Padding(
                                padding:
                                    EdgeInsets.symmetric(horizontal: 20 * sc),
                                child: HomeEmptyProjects(s: sc, onTap: _showNew),
                              )
                            else
                              HomeProjectRow(
                                s: sc,
                                items:
                                    list.take(kHomeProjectCount).toList(),
                                onOpen: (p) => _open(p.dir),
                                onHistory: _openAll,
                              ),
                          ],
                        ),
                      ),
                    ),
                    Padding(
                      padding: EdgeInsets.fromLTRB(
                          22 * sc, 8 * sc, 22 * sc, 14 * sc),
                      child: SizedBox(
                        height: 48 * sc,
                        child: FilledButton(
                          style: FilledButton.styleFrom(
                            backgroundColor: hc.button,
                            foregroundColor: hc.buttonText,
                            shape: const StadiumBorder(),
                          ),
                          onPressed: _showNew,
                          child: Row(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              Icon(Icons.add_rounded,
                                  size: 22 * sc, color: hc.buttonText),
                              SizedBox(width: 10 * sc),
                              Text(
                                'Create New Project',
                                style: TextStyle(
                                  fontSize: 15.5 * sc,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            );
          }),
        ),
      ),
    );
  }
}

/// Collage frames: cell rectangles as fractions of the square canvas.
const List<List<Rect>> _collageFrames = [
  [Rect.fromLTRB(0, 0, 0.5, 1), Rect.fromLTRB(0.5, 0, 1, 1)],
  [Rect.fromLTRB(0, 0, 1, 0.5), Rect.fromLTRB(0, 0.5, 1, 1)],
  [
    Rect.fromLTRB(0, 0, 1 / 3, 1),
    Rect.fromLTRB(1 / 3, 0, 2 / 3, 1),
    Rect.fromLTRB(2 / 3, 0, 1, 1),
  ],
  [
    Rect.fromLTRB(0, 0, 1, 1 / 3),
    Rect.fromLTRB(0, 1 / 3, 1, 2 / 3),
    Rect.fromLTRB(0, 2 / 3, 1, 1),
  ],
  [
    Rect.fromLTRB(0, 0, 0.5, 0.5),
    Rect.fromLTRB(0.5, 0, 1, 0.5),
    Rect.fromLTRB(0, 0.5, 0.5, 1),
    Rect.fromLTRB(0.5, 0.5, 1, 1),
  ],
  [
    Rect.fromLTRB(0, 0, 2 / 3, 1),
    Rect.fromLTRB(2 / 3, 0, 1, 0.5),
    Rect.fromLTRB(2 / 3, 0.5, 1, 1),
  ],
  [
    Rect.fromLTRB(0, 0, 0.5, 0.5),
    Rect.fromLTRB(0.5, 0, 1, 0.5),
    Rect.fromLTRB(0, 0.5, 1, 1),
  ],
  [
    Rect.fromLTRB(0, 0, 1 / 3, 1 / 3),
    Rect.fromLTRB(1 / 3, 0, 2 / 3, 1 / 3),
    Rect.fromLTRB(2 / 3, 0, 1, 1 / 3),
    Rect.fromLTRB(0, 1 / 3, 1 / 3, 2 / 3),
    Rect.fromLTRB(1 / 3, 1 / 3, 2 / 3, 2 / 3),
    Rect.fromLTRB(2 / 3, 1 / 3, 1, 2 / 3),
    Rect.fromLTRB(0, 2 / 3, 1 / 3, 1),
    Rect.fromLTRB(1 / 3, 2 / 3, 2 / 3, 1),
    Rect.fromLTRB(2 / 3, 2 / 3, 1, 1),
  ],
];

class _CollageFramePreview extends StatelessWidget {
  const _CollageFramePreview({required this.frame});
  final List<Rect> frame;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return LayoutBuilder(
      builder: (ctx, cons) => Container(
        decoration: BoxDecoration(
          color: cs.surfaceContainerHighest,
          borderRadius: BorderRadius.circular(8),
          border: Border.all(color: cs.outlineVariant),
        ),
        child: Stack(
          children: [
            for (final cell in frame)
              Positioned.fromRect(
                rect: Rect.fromLTRB(
                  cell.left * cons.maxWidth + 2,
                  cell.top * cons.maxHeight + 2,
                  cell.right * cons.maxWidth - 2,
                  cell.bottom * cons.maxHeight - 2,
                ),
                child: Container(
                  decoration: BoxDecoration(
                    color: AppColors.homeBlue.withValues(alpha: 0.35),
                    borderRadius: BorderRadius.circular(3),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }
}
