import 'package:flutter/material.dart';
import '../../core/models/project_model.dart';
import '../../core/services/project_service.dart';
import '../background/canvas_presets.dart';
import '../templates/template_store.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/property_input.dart';
import '../../app/theme/colors.dart';

/// Entries of a project's 3-dot menu (home Project History and See All).
enum ProjectMenuAction { addToTemplates, duplicate, delete, toggleSave }

List<PopupMenuEntry<ProjectMenuAction>> projectMenuItems(
        [bool saved = false]) =>
    [
      PopupMenuItem(
        value: ProjectMenuAction.toggleSave,
        child: Text(saved ? 'Remove from Saved' : 'Save project'),
      ),
      const PopupMenuItem(
          value: ProjectMenuAction.addToTemplates,
          child: Text('Add to Templates')),
      const PopupMenuItem(
          value: ProjectMenuAction.duplicate, child: Text('Duplicate')),
      const PopupMenuItem(
          value: ProjectMenuAction.delete, child: Text('Delete')),
    ];

/// Runs one 3-dot menu action. Returns true when the list of projects changed
/// (duplicate / delete), so the caller reloads it.
Future<bool> runProjectAction(
    BuildContext context, ProjectInfo p, ProjectMenuAction a) async {
  switch (a) {
    case ProjectMenuAction.addToTemplates:
      final m = ScaffoldMessenger.of(context);
      String text;
      try {
        final t = await TemplateStore.instance.addFromProject(p.dir);
        text = '“${t.name}” added to Templates';
      } on TemplateException catch (e) {
        text = e.message;
      } catch (_) {
        text = 'Could not add the project to Templates';
      }
      m
        ..hideCurrentSnackBar()
        ..showSnackBar(SnackBar(
            content: Text(text), duration: const Duration(seconds: 3)));
      return false;
    case ProjectMenuAction.toggleSave:
      if (p.saved) {
        await ProjectService.setSaved(p.dir, false);
        return true;
      }
      // Manual save: ask for a name, so the project is easy to find later.
      final name = await askText(context, 'Project name', p.name);
      if (name == null) return false;
      await ProjectService.saveAs(
          p.dir, name.trim().isEmpty ? p.name : name.trim());
      return true;
    case ProjectMenuAction.duplicate:
      await ProjectService.duplicate(p.dir);
      return true;
    case ProjectMenuAction.delete:
      if (!await confirmDeleteProject(context, p)) return false;
      await ProjectService.delete(p.dir);
      return true;
  }
}

/// Bottom sheet for "New project" (reference design): a big teal
/// "Start from a Photo" button, then "Or a blank canvas" with the aspect
/// ratios as outlined shapes in a sideways row.
void showNewProjectSheet(
  BuildContext context, {
  required VoidCallback onFromPhoto,
  required void Function(double w, double h) onBlank,
}) {
  showModalBottomSheet(
    context: context,
    isScrollControlled: true, // never cut off on short screens
    backgroundColor: AppPalette.of(context).popupBackground,
    shape: const RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: Radius.circular(28)),
    ),
    builder: (ctx) => SafeArea(
      top: false,
      child: LayoutBuilder(builder: (context, box) {
        // Sizes are taken from the reference design (2576 px wide).
        final u = (box.maxWidth > 430 ? 430 : box.maxWidth) / 2576;
        final pal = AppPalette.of(ctx);
        final line = Expanded(
            child: Container(height: 1, color: pal.border));
        return Padding(
        padding: EdgeInsets.fromLTRB(126 * u, 74 * u, 126 * u, 26),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Center(
              child: Container(
                width: 325 * u,
                height: 31 * u,
                decoration: BoxDecoration(
                  color: pal.inputBackground,
                  borderRadius: BorderRadius.circular(16 * u),
                ),
              ),
            ),
            SizedBox(height: 178 * u),
            SizedBox(
              width: double.infinity,
              height: 303 * u,
              child: Material(
                color: const Color(0xFF0F65D8),
                clipBehavior: Clip.antiAlias,
                borderRadius: BorderRadius.circular(65 * u),
                child: InkWell(
                  onTap: () {
                    Navigator.pop(ctx);
                    onFromPhoto();
                  },
                  child: Center(
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          CustomPaint(
                            size: Size(122 * u, 114 * u),
                            painter: _PhotoPlusPainter(),
                          ),
                          SizedBox(width: 65 * u),
                          Text(
                            'Start from a Photo',
                            style: TextStyle(
                                fontSize: 122 * u,
                                height: 1.2,
                                color: Colors.white,
                                fontWeight: FontWeight.w700),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            ),
            SizedBox(height: 82 * u),
            Row(
              children: [
                line,
                Padding(
                  padding: EdgeInsets.symmetric(horizontal: 70 * u),
                  child: Text('or',
                      style: TextStyle(
                          fontSize: 88 * u,
                          height: 1.2,
                          color: pal.secondaryText)),
                ),
                line,
              ],
            ),
            SizedBox(height: 90 * u),
            Text(
              'Blank Canvas',
              style: TextStyle(
                fontSize: 133 * u,
                height: 1.2,
                fontWeight: FontWeight.w500,
                color: pal.primaryText,
              ),
            ),
            const SizedBox(height: 22),
            SizedBox(
              height: 92,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                itemCount: canvasPresets.length,
                separatorBuilder: (_, __) => const SizedBox(width: 26),
                itemBuilder: (context, i) {
                  final e = canvasPresets.entries.elementAt(i);
                  return _RatioChoice(
                    label: e.key,
                    width: e.value[0],
                    height: e.value[1],
                    onTap: () {
                      Navigator.pop(ctx);
                      onBlank(e.value[0], e.value[1]);
                    },
                  );
                },
              ),
            ),
          ],
        ),
      );
      }),
    ),
  );
}

/// Line icon of the button: a picture with a "+" in its corner.
class _PhotoPlusPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    // Drawn on the reference design's 122 x 114 grid.
    canvas.scale(size.width / 122);
    final pen = Paint()
      ..color = Colors.white
      ..style = PaintingStyle.stroke
      ..strokeWidth = 10
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;
    canvas.drawPath(
        Path()
          ..moveTo(66, 108)
          ..lineTo(18, 108)
          ..quadraticBezierTo(5, 108, 5, 95)
          ..lineTo(5, 18)
          ..quadraticBezierTo(5, 5, 18, 5)
          ..lineTo(97, 5)
          ..quadraticBezierTo(110, 5, 110, 18)
          ..lineTo(110, 52),
        pen);
    canvas.drawPath(
        Path()
          ..moveTo(8, 102)
          ..lineTo(44, 58)
          ..lineTo(70, 84),
        pen);
    canvas.drawCircle(const Offset(82, 30), 9, Paint()..color = Colors.white);
    canvas.drawLine(const Offset(79, 89), const Offset(121, 89), pen);
    canvas.drawLine(const Offset(100, 68), const Offset(100, 110), pen);
  }

  @override
  bool shouldRepaint(_PhotoPlusPainter old) => false;
}

/// One blank-canvas ratio: the outlined shape itself, label under it.
class _RatioChoice extends StatelessWidget {
  const _RatioChoice({
    required this.label,
    required this.width,
    required this.height,
    required this.onTap,
  });

  final String label;
  final double width;
  final double height;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    // Fit the shape in a 58x58 box, keeping its real proportions.
    const box = 58.0;
    final ratio = width / height;
    final w = ratio >= 1 ? box : box * ratio;
    final h = ratio >= 1 ? box / ratio : box;
    return Semantics(
      button: true,
      label: 'Blank canvas $label',
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(10),
        child: SizedBox(
          width: 62,
          child: Column(
            children: [
              SizedBox(
                height: box,
                child: Center(
                  child: Container(
                    width: w,
                    height: h,
                    decoration: BoxDecoration(
                      border: Border.all(color: AppPalette.of(context).primaryText, width: 2.4),
                      borderRadius: BorderRadius.circular(3),
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 10),
              Text(
                label,
                style: TextStyle(
                  fontSize: 17,
                  fontWeight: FontWeight.w600,
                  color: AppPalette.of(context).primaryText,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Asks for confirmation; true = delete.
Future<bool> confirmDeleteProject(BuildContext context, ProjectInfo p) async {
  final ok = await showDialog<bool>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: const Text('Delete project?'),
      content: Text('"${p.name}" will be deleted permanently.'),
      actions: [
        TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Cancel')),
        FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Delete')),
      ],
    ),
  );
  return ok == true;
}
