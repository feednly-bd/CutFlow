import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../shared/color/paint_field.dart';
import '../../shared/color/paint_value.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/panel_actions.dart';
import '../../shared/widgets/property_slider.dart';
import '../draw/draw_panel.dart' show NoUndoHost;
import '../draw/draw_settings.dart';
import 'arrow_geometry.dart';
import 'arrow_kind.dart';
import 'arrow_paint.dart';
import 'arrow_settings.dart';
import '../../app/theme/colors.dart';

/// Elements > Arrow: the Arrow's OWN panel, used only until Apply. Pick the
/// arrow / shape, thickness and colour, then drag on the canvas to set it.
/// Apply turns it into a normal picture layer (same options as any picture);
/// Close throws it away. There is no separate arrow toolbar after Apply.
class ArrowToolBody extends StatefulWidget {
  const ArrowToolBody({super.key, required this.host});

  final EditorHost host;

  @override
  State<ArrowToolBody> createState() => _ArrowToolBodyState();
}

class _ArrowToolBodyState extends State<ArrowToolBody> {
  /// The settings also change the arrow that is already on the canvas.
  void _syncDraft({ArrowKind? kind, double? thickness, int? color}) {
    final d = ArrowSettings.draft;
    if (d == null) return;
    if (kind != null || thickness != null) ArrowGeometry.reflow(d, kind: kind, thickness: thickness);
    if (color != null) d.color = color;
    widget.host.changed();
  }

  void _setColor(int argb) {
    DrawSettings.setColor(argb);
    _syncDraft(color: DrawSettings.color);
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    final orig = DrawSettings.color;
    final acts = PanelActions.maybeOf(context);
    return Column(
      children: [
          PanelActionBar(
            onClose: acts?.onClose,
            onDone: acts?.onDone,
            doneEnabled: ArrowSettings.draft != null,
            padding: const EdgeInsets.fromLTRB(12, 4, 12, 4),
          ),
        Expanded(
          child: SingleChildScrollView(
            padding: EdgeInsets.fromLTRB(
                16, 4, 16, 8 + MediaQuery.of(context).padding.bottom),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
          _KindPicker(
            selected: ArrowSettings.kind,
            color: Color(DrawSettings.color),
            onPick: (k) => setState(() {
              ArrowSettings.kind = k;
              _syncDraft(kind: k);
            }),
          ),
          const SizedBox(height: 4),
          StepSlider(
            label: 'Thickness',
            value: ArrowSettings.thickness,
            valueText: '${ArrowSettings.thickness.round()} px',
            min: ArrowSettings.minThickness,
            max: ArrowSettings.maxThickness,
            onChanged: (v) => setState(() {
              ArrowSettings.setThickness(v.roundToDouble());
              _syncDraft(thickness: ArrowSettings.thickness);
            }),
          ),
          const SizedBox(height: 2),
          // The same colour row (and popup editor) as every other Color option.
          PaintField(
            host: NoUndoHost(widget.host),
            value: PaintValue.solid(DrawSettings.color),
            allowGradient: false,
            apply: (v) => _setColor(v.solid ?? DrawSettings.color),
            restore: () => _setColor(orig),
          ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

/// Type option of an applied arrow (a picture): the same 20 arrows / shapes.
class ArrowTypeBody extends StatelessWidget {
  const ArrowTypeBody({super.key, required this.selected, required this.color, required this.onPick});

  final ArrowKind selected;
  final Color color;
  final void Function(ArrowKind) onPick;

  @override
  Widget build(BuildContext context) => _KindPicker(selected: selected, color: color, onPick: onPick);
}

/// Horizontally scrolling picker of the 20 arrows / shapes, each drawn by the
/// real arrow code ([paintArrowShape]).
class _KindPicker extends StatelessWidget {
  const _KindPicker({required this.selected, required this.color, required this.onPick});

  final ArrowKind selected;
  final Color color;
  final void Function(ArrowKind) onPick;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return SizedBox(
      height: 84,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        itemCount: ArrowKind.values.length,
        separatorBuilder: (_, __) => const SizedBox(width: 6),
        itemBuilder: (context, i) {
          final k = ArrowKind.values[i];
          final on = k == selected;
          return InkWell(
            borderRadius: BorderRadius.circular(10),
            onTap: () => onPick(k),
            child: Container(
              width: 72,
              padding: const EdgeInsets.fromLTRB(4, 6, 4, 4),
              decoration: BoxDecoration(
                color: on ? cs.primaryContainer : cs.surface,
                border: Border.all(color: on ? cs.primary : cs.outlineVariant, width: on ? 1.6 : 0.8),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Column(
                children: [
                  Expanded(
                    child: CustomPaint(
                      size: Size.infinite,
                      painter: _KindPainter(k, color == AppColors.white ? AppColors.grey444 : color),
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    k.label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(fontSize: 10, color: on ? cs.onPrimaryContainer : cs.onSurfaceVariant),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

class _KindPainter extends CustomPainter {
  const _KindPainter(this.kind, this.color);
  final ArrowKind kind;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.width <= 0 || size.height <= 0) return;
    canvas.save();
    canvas.clipRect(Offset.zero & size);
    canvas.translate(size.width / 2, size.height / 2);
    const t = 3.0; // preview thickness
    final w = size.width - 6;
    final double h;
    if (kind.isBox) {
      h = size.height - 4;
    } else if (kind == ArrowKind.curved) {
      h = ArrowGeometry.curvedBoxHeight(w, t).clamp(10, size.height - 2).toDouble();
    } else {
      h = ArrowGeometry.lineBoxHeight(kind, t);
    }
    final boxW = (kind.keepsSquare || kind.isBlock) ? h : w;
    paintArrowShape(
      canvas,
      kind: kind,
      w: boxW,
      h: h,
      thickness: t,
      color: color,
    );
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant _KindPainter old) => old.kind != kind || old.color != color;
}
