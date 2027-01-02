import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/services/export_service.dart';
import 'export_controller.dart';
import 'export_settings.dart';

// The dialog is laid out on the reference design's own pixel grid and then
// scaled to the screen, so every proportion matches it on every phone.
const double _w = 1545, _h = 1949;

/// Export dialog: format, quality, size, Save to gallery / Share.
Future<void> showExportPanel(BuildContext context, EditorHost host) async {
  final ctrl = ExportController(host);
  await showDialog<void>(
    context: context,
    builder: (ctx) => Dialog(
      backgroundColor: Colors.transparent,
      elevation: 0,
      insetPadding: const EdgeInsets.symmetric(horizontal: 22, vertical: 24),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 420),
        child: FittedBox(
          fit: BoxFit.scaleDown,
          child: MediaQuery(
            data: MediaQuery.of(ctx).copyWith(textScaler: TextScaler.noScaling),
            child: ListenableBuilder(
              listenable: ctrl,
              builder: (ctx, _) => _ExportCard(ctrl),
            ),
          ),
        ),
      ),
    ),
  );
  ctrl.close();
}

class _ExportCard extends StatelessWidget {
  const _ExportCard(this.ctrl);
  final ExportController ctrl;

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final pal = AppPalette.of(context);
    Color pick(int light, Color d) => dark ? d : Color(light);
    final card = pick(0xFFFFFFFF, pal.popupBackground);
    final ink = pick(0xFF18181B, pal.primaryText);
    final grey = pick(0xFF6B6B76, pal.secondaryText);
    final chip = pick(0xFFF1F3F7, pal.inputBackground);
    const blue = Color(0xFF2563EB);

    final s = ctrl.settings;
    final p = ctrl.host.project;
    final ps = ExportService.scaleFor(p, s.longSide);
    final pw = (p.cw * ps).round(), ph = (p.ch * ps).round();
    // An estimate: the real size depends on the picture's content.
    final perPixel = switch (s.format) {
      ExportFormat.png => 1.01,
      ExportFormat.jpg => 0.25,
      ExportFormat.webp => 0.15,
    };
    final mb = pw * ph * perPixel / 1000000;

    Widget at(double x, double y, double w, double h, Widget child) =>
        Positioned(left: x, top: y, width: w, height: h, child: child);
    Widget text(String t, double size, Color c,
            [FontWeight weight = FontWeight.w400,
            Alignment align = Alignment.centerLeft]) =>
        Align(
          alignment: align,
          child: FittedBox(
            fit: BoxFit.scaleDown,
            child: Text(t,
                maxLines: 1,
                style: TextStyle(
                    fontSize: size,
                    height: 1.1,
                    color: c,
                    fontWeight: weight)),
          ),
        );
    Widget tap(Color fill, VoidCallback? onTap, Widget child,
            {Color? border, double radius = 40}) =>
        Material(
          color: fill,
          clipBehavior: Clip.antiAlias,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(radius),
            side: border == null
                ? BorderSide.none
                : BorderSide(color: border, width: 4),
          ),
          child: InkWell(onTap: onTap, child: child),
        );
    Widget choice(String label, bool on, VoidCallback onTap) {
      final c = on ? Colors.white : ink;
      return tap(
        on ? blue : chip,
        onTap,
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            if (on) ...[
              Icon(Icons.check_rounded, size: 64, color: c),
              const SizedBox(width: 24),
            ],
            Text(label,
                style: TextStyle(
                    fontSize: 58, color: c, fontWeight: FontWeight.w600)),
          ],
        ),
      );
    }

    Widget spinner(Color c) => Center(
          child: SizedBox(
            width: 80,
            height: 80,
            child: CircularProgressIndicator(strokeWidth: 9, color: c),
          ),
        );
    Widget action(IconData icon, String label, Color c, double size) => Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(icon, size: 100, color: c),
            const SizedBox(width: 26),
            Text(label,
                style: TextStyle(
                    fontSize: size, color: c, fontWeight: FontWeight.w700)),
          ],
        );

    const formats = [
      (ExportFormat.png, 'PNG'),
      (ExportFormat.jpg, 'JPG'),
      (ExportFormat.webp, 'WEBP'),
    ];
    const formatX = [102.0, 557.0, 1013.0];
    const sizeX = [102.0, 443.0, 785.0, 1127.0];

    return Material(
      color: card,
      elevation: 24,
      borderRadius: BorderRadius.circular(80),
      child: SizedBox(
        width: _w,
        height: _h,
        child: Stack(
          children: [
            at(102, 130, 1150, 128,
                text('Export Image', 96, ink, FontWeight.w800)),
            at(102, 245, 1150, 72,
                text('Choose format and quality', 54, grey)),
            at(
              1324,
              113,
              119,
              119,
              tap(chip, () => Navigator.pop(context),
                  Icon(Icons.close_rounded, size: 76, color: ink),
                  radius: 60),
            ),
            at(102, 413, 800, 64,
                text('IMAGE FORMAT', 48, grey, FontWeight.w800)),
            for (var i = 0; i < formats.length; i++)
              at(
                formatX[i],
                478,
                429,
                166,
                choice(formats[i].$2, s.format == formats[i].$1,
                    () => ctrl.setFormat(formats[i].$1)),
              ),
            if (p.isTransparentBg)
              at(
                102,
                694,
                1341,
                150,
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 50),
                  decoration: BoxDecoration(
                    color: pick(0xFFEAF2FF, blue.withValues(alpha: 0.18)),
                    borderRadius: BorderRadius.circular(40),
                  ),
                  child: Row(
                    children: [
                      Container(
                        width: 64,
                        height: 64,
                        alignment: Alignment.center,
                        decoration: const BoxDecoration(
                            color: Color(0xFF1D4ED8), shape: BoxShape.circle),
                        child: const Text('i',
                            style: TextStyle(
                                fontSize: 44,
                                height: 1,
                                color: Colors.white,
                                fontWeight: FontWeight.w800)),
                      ),
                      const SizedBox(width: 35),
                      Expanded(
                        child: text(
                            'Transparent background — PNG recommended',
                            52,
                            pick(0xFF1D4ED8, const Color(0xFF93C5FD)),
                            FontWeight.w600),
                      ),
                    ],
                  ),
                ),
              ),
            at(102, 974, 800, 64,
                text('IMAGE QUALITY', 48, grey, FontWeight.w800)),
            for (var i = 0; i < kExportSizes.length; i++)
              at(
                sizeX[i],
                1039,
                315,
                166,
                choice(
                    kExportSizes[i].label,
                    s.longSide == kExportSizes[i].longSide,
                    () => ctrl.setLongSide(kExportSizes[i].longSide)),
              ),
            at(
              102,
              1263,
              1341,
              149,
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 52),
                decoration: BoxDecoration(
                  color: pick(0xFFF8F9FC, pal.inputBackground),
                  borderRadius: BorderRadius.circular(40),
                  border: Border.all(
                      color: pick(0xFFE5E7EB, pal.border), width: 4),
                ),
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    text('$pw × $ph px', 55, ink, FontWeight.w700),
                    text('~ ${mb.toStringAsFixed(1)} MB', 55, grey),
                  ],
                ),
              ),
            ),
            at(
              102,
              1502,
              654,
              189,
              tap(
                blue,
                ctrl.busy ? null : ctrl.save,
                switch (ctrl.status) {
                  ExportStatus.saving => spinner(Colors.white),
                  ExportStatus.saved => const Center(
                      child: Icon(Icons.check_rounded,
                          size: 120,
                          color: Colors.white,
                          semanticLabel: 'Saved'),
                    ),
                  _ => action(Icons.download_sharp, 'Save to gallery',
                      Colors.white, 58),
                },
              ),
            ),
            at(
              790,
              1502,
              653,
              189,
              tap(
                card,
                ctrl.busy ? null : ctrl.share,
                ctrl.status == ExportStatus.sharing
                    ? spinner(blue)
                    : action(Icons.share, 'Share', blue, 62),
                border: pick(0xFFBFDBFE, blue),
              ),
            ),
            at(
              102,
              1750,
              1341,
              74,
              text(
                  ctrl.error ?? 'Saved to $kSaveAlbum album',
                  50,
                  ctrl.error == null
                      ? pick(0xFFB4B8C2, pal.disabledText)
                      : const Color(0xFFDC2626),
                  FontWeight.w400,
                  Alignment.center),
            ),
          ],
        ),
      ),
    );
  }
}
