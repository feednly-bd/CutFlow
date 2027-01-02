import 'dart:math' as math;
import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import 'crop_ratios.dart';
import 'freeform_crop_controller.dart';
import 'freeform_crop_view.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';
import '../widgets/app_slider.dart';

/// THE crop entry point of the whole app. Every crop option (image layer,
/// future photo background, stickers ...) calls this and nothing else.
///
/// Opens the freeform 8-handle crop editor for [image] and returns the
/// [CropResult] when the user confirms, or null on cancel / back. The picture
/// itself is never touched: callers only store the returned fractions, so the
/// full resolution is kept and the crop can be edited again later.
///
/// [initial] is the current crop as fractions CUT OFF each side (L, T, R, B)
/// of the source picture; [flipH] / [flipV] the current flips.
/// [lockRatio] (display frame, width / height) starts with the box locked.
/// [cornerRadiusPct] (0..100) switches the Corner Radius control on, starting at
/// that value; the confirmed value comes back in [CropResult.radiusPct]. Null =
/// no radius control (backgrounds, textures ...).
/// [theme] lets the host app pass its dark theme (this file must not import `app/`).
Future<CropResult?> showFreeformCrop(
  BuildContext context, {
  required ui.Image image,
  double cropL = 0,
  double cropT = 0,
  double cropR = 0,
  double cropB = 0,
  bool flipH = false,
  bool flipV = false,
  double? lockRatio,
  ThemeData? theme,
  String? confirmLabel,
  String? title,
  double? cornerRadiusPct,
}) async {
  final ctrl = FreeformCropController(
    srcW: math.max(1, image.width),
    srcH: math.max(1, image.height),
    flipH: flipH,
    flipV: flipV,
    sourceCrop: Rect.fromLTRB(cropL, cropT, 1 - cropR, 1 - cropB),
  );
  if (cornerRadiusPct != null) {
    ctrl.radiusSupported = true;
    ctrl.radiusPct = cornerRadiusPct.clamp(0.0, 100.0).toDouble();
  }
  // Starts with the box locked to this width / height (e.g. a shape's box); the
  // crop itself is kept as it is and the lock can be released in the editor.
  if (lockRatio != null && lockRatio > 0) {
    ctrl.lockRatio = lockRatio;
    ctrl.preset = null;
  }
  final ok = await Navigator.of(context).push<bool>(
    MaterialPageRoute<bool>(
      fullscreenDialog: true,
      builder: (_) => FreeformCropPage(controller: ctrl, image: image, theme: theme, confirmLabel: confirmLabel, title: title),
    ),
  );
  return ok == true ? ctrl.result : null;
}

/// Full-screen crop editor: picture + 8 handles on top; at the bottom the
/// aspect-ratio strip (dark), the tool row (rotate, rotate, free / reset, lock,
/// corner radius) and the action row (flip, flip, cancel, confirm).
class FreeformCropPage extends StatelessWidget {
  const FreeformCropPage({super.key, required this.controller, required this.image, this.theme, this.confirmLabel, this.title});

  final FreeformCropController controller;
  final ui.Image image;
  final ThemeData? theme;

  /// Text of the confirm button (e.g. "Done"). Null = the ✓ icon.
  final String? confirmLabel;

  /// Heading of the page (default "Crop"; the background upload uses "Preview").
  final String? title;

  @override
  Widget build(BuildContext context) {
    // The host passes the editor's dark theme so the picture stands out.
    return Theme(
      data: theme ?? ThemeData.dark(useMaterial3: true),
      child: Builder(builder: (context) {
        final cs = Theme.of(context).colorScheme;
        return Scaffold(
          backgroundColor: AppColors.cropBackdrop,
          appBar: AppBar(
            backgroundColor: AppColors.cropBackdrop,
            scrolledUnderElevation: 0,
            surfaceTintColor: Colors.transparent,
            automaticallyImplyLeading: false,
            title: ListenableBuilder(
              listenable: controller,
              builder: (context, _) {
                final s = controller.outputSize;
                return Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(title ?? 'Crop', style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w600)),
                    Text(
                      '${s.width.round()} × ${s.height.round()} px',
                      style: TextStyle(fontSize: 11, color: cs.onSurfaceVariant),
                    ),
                  ],
                );
              },
            ),
            centerTitle: true,
          ),
          body: Column(
            children: [
              Expanded(child: FreeformCropView(controller: controller, image: image)),
              _BottomControls(controller: controller, confirmLabel: confirmLabel),
            ],
          ),
        );
      }),
    );
  }
}

class _BottomControls extends StatefulWidget {
  const _BottomControls({required this.controller, this.confirmLabel});
  final FreeformCropController controller;
  final String? confirmLabel;

  @override
  State<_BottomControls> createState() => _BottomControlsState();
}

class _BottomControlsState extends State<_BottomControls> {
  /// The Corner Radius slider row is open.
  bool _radiusOpen = false;

  FreeformCropController get c => widget.controller;

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      top: false,
      child: ListenableBuilder(
        listenable: c,
        builder: (context, _) => Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            _ratioStrip(),
            Container(
              color: AppColors.cropToolBar,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  _toolRow(),
                  if (c.radiusSupported && _radiusOpen) _radiusRow(),
                  _actionRow(context),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  // ---- 1. dark strip: aspect ratios ----
  Widget _ratioStrip() {
    return Container(
      width: double.infinity,
      color: AppColors.cropRatioBar,
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 8),
        child: Row(
          children: [
            for (final r in kCropRatios)
              _RatioItem(
                label: r.label,
                ratio: r.ratio,
                selected: c.preset == r.label,
                onTap: () => c.setRatio(r.ratio, r.label),
              ),
          ],
        ),
      ),
    );
  }

  // ---- 2. white row: rotate, rotate, free / reset, lock, corner radius ----
  Widget _toolRow() {
    Widget btn(String tip, AppIconData icon, VoidCallback? onTap, {bool on = false}) => IconButton(
          tooltip: tip,
          style: IconButton.styleFrom(
            foregroundColor: AppColors.cropToolIcon,
            disabledForegroundColor: AppColors.cropToolIconOff,
            backgroundColor: on ? AppColors.cropToolIcon.withValues(alpha: 0.10) : null,
          ),
          // The crop page is dark but these rows are WHITE: the default (white in dark mode) icon
          // colour would vanish, so the icon is drawn in the row's own dark colour.
          icon: AppIcon(icon, color: onTap == null ? AppColors.cropToolIconOff : AppColors.cropToolIcon),
          onPressed: onTap,
        );
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceEvenly,
        children: [
          btn('Rotate Left', AppIcons.rotateLeft, () => c.rotate(clockwise: false)),
          btn('Rotate Right', AppIcons.rotateRight, () => c.rotate(clockwise: true)),
          btn('Free / Reset Crop', AppIcons.expand, c.reset),
          btn(c.isLocked ? 'Unlock Ratio' : 'Lock Ratio', c.isLocked ? AppIcons.lock : AppIcons.unlock, c.toggleLock, on: c.isLocked),
          if (c.radiusSupported)
            btn('Corner Radius', AppIcons.ring, () => setState(() => _radiusOpen = !_radiusOpen), on: _radiusOpen || c.radiusPct > 0),
        ],
      ),
    );
  }

  // ---- Corner Radius slider (opens from the circle button) ----
  Widget _radiusRow() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 4),
      child: AppSliderRow(
        label: 'Corner Radius',
        labelStyle: const TextStyle(fontSize: 13, color: AppColors.cropToolIcon),
        value: c.radiusPct,
        min: 0,
        max: 100,
        step: 1,
        valueText: '${c.radiusPct.round()}%',
        minText: '0%',
        maxText: '100%',
        onChanged: c.setRadiusPct,
      ),
    );
  }

  // ---- 3. white row: flip, flip, cancel, confirm ----
  Widget _actionRow(BuildContext context) {
    Widget btn(String tip, AppIconData icon, VoidCallback onTap) => IconButton(
          tooltip: tip,
          style: IconButton.styleFrom(foregroundColor: AppColors.cropToolIcon),
          icon: AppIcon(icon, color: AppColors.cropToolIcon),
          onPressed: onTap,
        );
    return Container(
      decoration: const BoxDecoration(border: Border(top: BorderSide(color: AppColors.cropToolIconOff, width: 0.5))),
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceEvenly,
        children: [
          btn('Flip Horizontal', AppIcons.flipH, c.flipHorizontal),
          btn('Flip Vertical', AppIcons.flipV, c.flipVertical),
          btn('Cancel', AppIcons.close, () => Navigator.of(context).pop(false)),
          if (widget.confirmLabel != null)
            TextButton(
              style: TextButton.styleFrom(foregroundColor: AppColors.cropToolIcon),
              onPressed: () => Navigator.of(context).pop(true),
              child: Text(widget.confirmLabel!, style: const TextStyle(fontSize: 16)),
            )
          else
            btn('Confirm', AppIcons.check, () => Navigator.of(context).pop(true)),
        ],
      ),
    );
  }
}

/// One cell of the ratio strip: an outlined box in the ratio's own shape and
/// its label under it.
class _RatioItem extends StatelessWidget {
  const _RatioItem({required this.label, required this.ratio, required this.selected, required this.onTap});
  final String label;
  final double ratio;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final color = selected ? Theme.of(context).colorScheme.primary : Colors.white;
    // The box fits a 40 x 40 area, keeping the ratio.
    const area = 40.0;
    final w = ratio >= 1 ? area : area * ratio;
    final h = ratio >= 1 ? area / ratio : area;
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(8),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            SizedBox(
              width: area,
              height: area,
              child: Center(
                child: Container(
                  width: w,
                  height: h,
                  decoration: BoxDecoration(
                    border: Border.all(color: color, width: selected ? 2 : 1.4),
                    borderRadius: BorderRadius.circular(2),
                  ),
                ),
              ),
            ),
            const SizedBox(height: 4),
            Text(label, style: TextStyle(fontSize: 12, color: color, fontWeight: selected ? FontWeight.w700 : FontWeight.w400)),
          ],
        ),
      ),
    );
  }
}
