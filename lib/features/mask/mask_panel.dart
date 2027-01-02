import '../../shared/widgets/app_slider.dart';
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import 'mask_brush.dart';
import 'mask_controller.dart';
import 'mask_data.dart';
import 'mask_falloff.dart';
import 'mask_session.dart';
import '../../shared/icons/icons.dart';

/// The Mask panel (Brush tab > Mask).
///
/// - Works on the layer selected on the canvas (no layer list here).
/// - Paint / Erase, Reset, Invert, Mask On, Preview.
/// - Soft Round brush: Size, Hardness, Feather, Opacity (value + live preview).
///
/// The panel's lifetime IS the editing mode: [initState] switches it on,
/// [dispose] (panel closed, another tab opened, editor left) forgets the
/// temporary state, which restores the previous Lock / Visibility situation.
class MaskPanel extends StatefulWidget {
  const MaskPanel({
    super.key,
    required this.host,
    required this.selectedId,
  });

  final EditorHost host;

  /// Layer the editor has selected (= the layer being masked), or null.
  final String? selectedId;

  /// Body for the Brush tab's Mask tool.
  static Widget tabBody({
    required EditorHost host,
    required String? selectedId,
  }) =>
      MaskPanel(host: host, selectedId: selectedId);

  @override
  State<MaskPanel> createState() => _MaskPanelState();
}

class _MaskPanelState extends State<MaskPanel> {
  @override
  void initState() {
    super.initState();
    MaskEditState.begin();
  }

  @override
  void didUpdateWidget(covariant MaskPanel old) {
    super.didUpdateWidget(old);
    // The preview belongs to the layer it was switched on for.
    if (old.selectedId != widget.selectedId) MaskEditState.previewId = null;
  }

  @override
  void dispose() {
    final host = widget.host;
    MaskEditState.end();
    // Repaint the canvas without the temporary overrides. Done after the frame
    // because the panel is being removed while the editor rebuilds.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      try {
        host.changed();
      } catch (_) {
        // the editor itself is already closed
      }
    });
    super.dispose();
  }

  EditorElement? _selected() {
    for (final e in widget.host.project.elements) {
      if (e.id == widget.selectedId) return e;
    }
    return null;
  }

  void _togglePreview(EditorElement e) {
    MaskEditState.previewId = MaskEditState.previewId == e.id ? null : e.id;
    widget.host.changed();
    setState(() {});
  }

  // ───────────────────────── build ─────────────────────────

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final sel = _selected();
    // No selected layer: the editor disables / closes the Mask option.
    if (sel == null) return const SizedBox.shrink();
    final data = MaskData.of(sel);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 6),
        _modeRow(sel, data),
        _actions(sel, data),
        const SizedBox(height: 8),
        _brushSection(cs),
      ],
    );
  }

  // ───────────────────────── mask actions ─────────────────────────

  /// Paint (Hide) | Erase (Restore) | Reset, on one line (shrinks if narrow).
  Widget _modeRow(EditorElement sel, MaskData? data) => FittedBox(
        fit: BoxFit.scaleDown,
        alignment: Alignment.centerLeft,
        child: Row(
          children: [
            ChoiceChip(
              label: const Text('Paint (Hide)'),
              selected: MaskBrushSettings.hideMode,
              onSelected: (_) => setState(() => MaskBrushSettings.hideMode = true),
            ),
            const SizedBox(width: 8),
            ChoiceChip(
              label: const Text('Erase (Restore)'),
              selected: !MaskBrushSettings.hideMode,
              onSelected: (_) => setState(() => MaskBrushSettings.hideMode = false),
            ),
            const SizedBox(width: 14),
            ActionChip(
              avatar: const AppIcon(AppIcons.reset),
              label: const Text('Reset'),
              onPressed: (sel.locked || data == null) ? null : () => MaskController.reset(widget.host, sel),
            ),
          ],
        ),
      );

  Widget _actions(EditorElement sel, MaskData? data) {
    final host = widget.host;
    final locked = sel.locked;
    final on = data?.on ?? true;
    final inv = data?.inv ?? false;
    final preview = MaskEditState.previewId == sel.id;
    return Wrap(
      spacing: 6,
      runSpacing: 0,
      children: [
        FilterChip(
          avatar: const AppIcon(AppIcons.dropHalf),
          label: const Text('Invert'),
          selected: inv,
          onSelected: locked ? null : (_) => MaskController.toggleInvert(host, sel),
        ),
        FilterChip(
          avatar: const AppIcon(AppIcons.eye),
          label: const Text('Mask On'),
          selected: on,
          onSelected: locked ? null : (_) => MaskController.toggleEnabled(host, sel),
        ),
        FilterChip(
          avatar: const AppIcon(AppIcons.contrast),
          label: const Text('Preview'),
          selected: preview,
          onSelected: (_) => _togglePreview(sel),
        ),
      ],
    );
  }

  // ───────────────────────── brush settings ─────────────────────────

  Widget _brushSection(ColorScheme cs) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(
          child: Column(
            children: [
              _slider('Size', MaskBrushSettings.size, MaskBrushSettings.minSize, MaskBrushSettings.maxSize, '',
                  (v) => MaskBrushSettings.size = v,
                  preview: true),
              _slider('Hardness', MaskBrushSettings.hardness * 100, 0, 100, '%',
                  (v) => MaskBrushSettings.hardness = v / 100),
              _slider('Feather', MaskBrushSettings.feather * 100, 0, 100, '%',
                  (v) => MaskBrushSettings.feather = v / 100),
              _slider('Opacity', MaskBrushSettings.opacity * 100, 0, 100, '%',
                  (v) => MaskBrushSettings.opacity = v / 100),
            ],
          ),
        ),
        const SizedBox(width: 8),
        Column(
          children: [
            // Live preview: the real brush engine, one dab with these settings.
            ClipRRect(
              borderRadius: BorderRadius.circular(6),
              child: const CustomPaint(size: Size(76, 76), painter: _BrushPreviewPainter()),
            ),
            const SizedBox(height: 6),
            CustomPaint(size: const Size(76, 36), painter: _FalloffCurvePainter(cs.primary, cs.outlineVariant)),
          ],
        ),
      ],
    );
  }

  Widget _slider(String label, double value, double min, double max, String unit, void Function(double) set,
      {bool preview = false}) {
    return AppSliderRow(
      label: label,
      value: value,
      min: min,
      max: max,
      valueText: '${value.round()}$unit',
      onChangeStart: preview ? () => _showSizePreview(true) : null,
      onChangeEnd: preview ? () => _showSizePreview(false) : null,
      onChanged: (x) {
        setState(() => set(x.roundToDouble()));
        if (preview) widget.host.changed(); // redraw the circle on the canvas
      },
    );
  }

  /// Shows / hides the brush circle in the middle of the canvas while the
  /// Size slider is being dragged.
  void _showSizePreview(bool on) {
    final p = widget.host.project;
    MaskEditState.sizePreviewCenter = Offset(p.cw / 2, p.ch / 2);
    MaskEditState.sizePreview = on;
    widget.host.changed();
  }
}

/// One dab with the current settings (white = effect, black = none).
class _BrushPreviewPainter extends CustomPainter {
  const _BrushPreviewPainter();

  @override
  void paint(Canvas canvas, Size size) => paintMaskBrushPreview(canvas, size);

  @override
  bool shouldRepaint(covariant _BrushPreviewPainter old) => true;
}

/// Strength (up) over distance from the centre (right): the Soft Round curve.
class _FalloffCurvePainter extends CustomPainter {
  const _FalloffCurvePainter(this.line, this.frame);
  final Color line;
  final Color frame;

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Offset.zero & size;
    canvas.drawRect(rect, Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 0.8
      ..color = frame);
    final samples = maskFalloffSamples(
        hardness: MaskBrushSettings.hardness, feather: MaskBrushSettings.feather, steps: 32);
    final path = Path();
    for (var i = 0; i < samples.length; i++) {
      final x = size.width * i / (samples.length - 1);
      final y = size.height - 3 - (size.height - 6) * samples[i] * MaskBrushSettings.opacity;
      if (i == 0) {
        path.moveTo(x, y);
      } else {
        path.lineTo(x, y);
      }
    }
    canvas.drawPath(path, Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.8
      ..color = line);
  }

  @override
  bool shouldRepaint(covariant _FalloffCurvePainter old) => true;
}
