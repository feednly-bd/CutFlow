import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/project_model.dart';
import '../../core/services/background_render.dart';
import '../../core/utils/element_bounds.dart' show PositionAnchor;
import '../../shared/color/paint_field.dart';
import '../../app/theme/app_theme.dart';
import '../../core/models/noise_model.dart';
import '../../shared/color/paint_value.dart';
import '../../shared/noise/noise_controls.dart';
import '../../shared/crop/background_upload.dart';
import '../../shared/resize/resize_panel.dart';
import '../../shared/resize/resize_target.dart';
import '../../shared/widgets/ambient_controls.dart';
import '../../shared/widgets/position_panels.dart' show AlignIcon, RoundIconButton;
import '../../shared/widgets/property_slider.dart';
import 'background_controller.dart';
import 'background_size_dialog.dart';
import '../../shared/icons/icons.dart';

/// Panels of the Background tab.
class BackgroundPanel {
  BackgroundPanel._();

  /// "Color" tool: canvas background — solid colour, gradient or photo,
  /// through the Color & Gradient editor.
  static Widget colorBody(EditorHost host) {
    final p = host.project;
    final origBg = p.bg;
    final origKind = p.bgKind;
    final origRef = p.bgRef;
    final origGrad = p.bgGradient?.copy();
    final origCrop = p.bgCropState();
    final PaintValue value;
    if (p.bgKind == kBgGradient && p.bgGradient != null) {
      value = PaintValue.gradient(p.bgGradient!.copy());
    } else if (p.bgKind == kBgPhoto && p.bgRef != null) {
      value = PaintValue.photo(p.bgRef!);
    } else {
      value = PaintValue.solid(p.bg);
    }
    return PaintField(
      host: host,
      value: value,
      aspect: p.cw / p.ch,
      showPresets: true,
      standalone: true,
      photoLabel: 'Photo background',
      apply: (v) => BackgroundController.applyPaint(host.project, v),
      restore: () {
        final q = host.project;
        q.bg = origBg;
        q.bgKind = origKind;
        q.bgRef = origRef;
        q.bgGradient = origGrad?.copy();
        q.restoreBgCrop(origCrop);
      },
    );
  }

  /// "Image" tool: the five built-in background designs.
  static Widget imageBody(BuildContext context, EditorHost host) {
    final p = host.project;
    final cs = Theme.of(context).colorScheme;
    return Wrap(
      spacing: 10,
      runSpacing: 10,
      children: [
        for (final d in kBgDesigns)
          GestureDetector(
            onTap: () => BackgroundController.setDesign(host, d.id),
            child: Container(
              width: 64,
              height: 64,
              clipBehavior: Clip.antiAlias,
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(12),
                border: Border.all(
                  color: p.bgKind == kBgDesign && p.bgRef == d.id ? cs.primary : cs.outlineVariant,
                  width: p.bgKind == kBgDesign && p.bgRef == d.id ? 3 : 1,
                ),
              ),
              child: CustomPaint(painter: _DesignThumb(d)),
            ),
          ),
      ],
    );
  }

  /// "From Gallery" tool: the shared Upload -> Freeform Crop -> Confirm flow
  /// ([pickBackgroundPhoto]). The picture becomes the canvas background only
  /// after the (√) confirm button; cancelling changes nothing.
  static Future<void> pickPhoto(BuildContext context, EditorHost host) async {
    final pick = await pickBackgroundPhoto(
      context,
      keep: PhotoSettings.fromProject(host.project),
      theme: AppTheme.dark(),
      canvas: Size(host.project.cw, host.project.ch),
    );
    if (pick == null) return;
    final name = await importBackgroundPick(pick, host.assets);
    if (name == null) return;
    BackgroundController.setPhoto(host, name, pick.settings);
  }

  /// "Ambient" tool: Ambient Mode switch + Blur slider for the photo
  /// background and, while Ambient Mode is on, the same editing controls an
  /// overlay picture has (move on the canvas, size, rotate, align, reset).
  ///
  /// There is no delete here on purpose: the background photo can only be
  /// replaced (From Gallery).
  static Widget ambientBody(EditorHost host) {
    final p = host.project;
    if (!BackgroundController.canUseAmbient(p)) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 12),
        child: Text('To use Ambient Mode, first add a photo to the background (From Gallery).'),
      );
    }
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        AmbientControls(
          ambient: p.bgAmbient,
          blur: p.bgBlur,
          locked: !BackgroundController.canTurnAmbientOff(p),
          onAmbient: (v) => BackgroundController.setAmbient(host, v),
          onBlurStart: host.checkpoint,
          onBlur: (v) => BackgroundController.setBlur(host, v),
          onReset: BackgroundController.canEditPhoto(p)
              ? () => BackgroundController.resetPhotoPlacement(host)
              : null,
        ),
        if (BackgroundController.canEditPhoto(p)) _PhotoPlacementControls(host: host),
      ],
    );
  }

  /// "Noise" tool: grain over the WHOLE background (colour, gradient, design or
  /// photo). Same panel as the layers' Noise option; stored in `Project.bgNoise`.
  static Widget noiseBody(EditorHost host) {
    final p = host.project;
    if (p.bgKind == kBgTransparent) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 12),
        child: Text('Noise needs a background. Pick a colour, gradient or photo first (Background > Color).'),
      );
    }
    return NoiseControls(
      host: host,
      spec: NoiseSpec.fromMap(p.bgNoise) ?? NoiseSpec(),
      write: (s) => host.project.bgNoise = s.toMap(),
      clear: () => host.project.bgNoise = null,
    );
  }

  /// "Image Size" tool: dialog with aspect ratio, preset, width and height.
  /// OK applies the size (one undo step), Cancel changes nothing. A photo
  /// background keeps its own size; if it no longer fits, Ambient Mode turns on.
  static Future<void> showSizeDialog(BuildContext context, EditorHost host) async {
    final p = host.project;
    final r = await showDialog<CanvasSizeResult>(
      context: context,
      builder: (_) => CanvasSizeDialog(
        width: p.cw.round(),
        height: p.ch.round(),
        photoW: p.bgKind == kBgPhoto ? p.bgPhotoW.round() : 0,
        photoH: p.bgKind == kBgPhoto ? p.bgPhotoH.round() : 0,
      ),
    );
    if (r == null) return;
    BackgroundController.setCanvasSize(host, r.w.toDouble(), r.h.toDouble());
  }
}

/// Size slider of the photo background in Ambient Mode (the picture can also be
/// dragged, pinched and twisted directly on the canvas).
class _PhotoPlacementControls extends StatelessWidget {
  const _PhotoPlacementControls({required this.host});
  final EditorHost host;

  @override
  Widget build(BuildContext context) => ResizePanel(
        key: const ValueKey('resize-bg-photo'),
        host: host,
        target: BgPhotoResizeTarget(host.project),
        widthOnly: true,
      );
}

class _DesignThumb extends CustomPainter {
  _DesignThumb(this.design);
  final BgDesign design;

  @override
  void paint(Canvas canvas, Size size) => paintBgDesign(canvas, Offset.zero & size, design);

  @override
  bool shouldRepaint(covariant _DesignThumb oldDelegate) => oldDelegate.design != design;
}
