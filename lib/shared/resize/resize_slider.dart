import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show HapticFeedback;
import '../../app/theme/slider_style.dart';
import '../widgets/app_slider.dart' show StepIconButton;
import '../widgets/thumb_drag.dart';
import 'resize_math.dart';
import '../../shared/icons/icons.dart';

const double _kTrackPad = kSliderTrackPad;
const double _kHeight = 44;

/// `Width : 45% (486 px)` on top, then `−  ───•───|─────  +`.
///
/// The thin mark on the track is the 100% position (canvas edge to edge); the
/// thumb is pulled onto it magnetically. Beyond it the track continues up to a
/// maximum that comes from the real canvas size ([ResizeAxis]).
///
/// Pure UI: [onBegin] runs before every drag / tap / button press (record an
/// Undo step there) and [onSet] receives the new size in canvas pixels.
class ResizeSliderRow extends StatefulWidget {
  const ResizeSliderRow({
    super.key,
    required this.label,
    required this.axis,
    required this.px,
    required this.onBegin,
    required this.onSet,
  });

  final String label;
  final ResizeAxis axis;

  /// Current size on this axis (canvas pixels).
  final double px;
  final VoidCallback onBegin;
  final void Function(double px) onSet;

  @override
  State<ResizeSliderRow> createState() => _ResizeSliderRowState();
}

class _ResizeSliderRowState extends State<ResizeSliderRow> {
  bool _snapped = false;

  void _fromDx(double dx, double width) {
    final a = widget.axis;
    final x0 = _kTrackPad, x1 = width - _kTrackPad;
    final t = x1 > x0 ? ((dx - x0) / (x1 - x0)).clamp(0.0, 1.0).toDouble() : 0.0;
    final on = (t - a.dividerT).abs() <= kResizeSnapWindow;
    if (on && !_snapped) HapticFeedback.selectionClick();
    _snapped = on;
    widget.onSet(a.tToPx(t));
  }

  void _nudge(int dir) {
    final next = widget.axis.nudge(widget.px, dir);
    if ((next - widget.px).abs() < 1e-9) return;
    widget.onBegin();
    widget.onSet(next);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final a = widget.axis;
    final px = widget.px;
    final atFull = (px - a.fullPx).abs() < 0.5;
    final small = TextStyle(fontSize: 11, color: cs.onSurfaceVariant);
    return Padding(
      padding: const EdgeInsets.only(bottom: 4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text.rich(TextSpan(
            style: TextStyle(fontSize: 14, color: cs.onSurfaceVariant),
            children: [
              TextSpan(text: '${widget.label} : '),
              TextSpan(text: '${a.percentOf(px).round()}%', style: TextStyle(color: cs.primary)),
              TextSpan(text: '  (${px.round()} px)', style: const TextStyle(fontSize: 12)),
            ],
          )),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Padding(
                padding: const EdgeInsets.only(top: 5),
                child: StepIconButton(
                  icon: AppIcons.minus,
                  onTap: px > a.minPx + 1e-9 ? () => _nudge(-1) : null,
                ),
              ),
              Expanded(
                child: Column(
                  children: [
                    LayoutBuilder(builder: (context, cons) {
                      final w = cons.maxWidth;
                      return ThumbDrag(
                        thumbX: (w) => _kTrackPad + (w - 2 * _kTrackPad) * a.pxToT(px),
                        onStart: widget.onBegin,
                        onMove: _fromDx,
                        onEnd: () => _snapped = false,
                        child: Semantics(
                          slider: true,
                          label: widget.label,
                          value: '${a.percentOf(px).round()}%',
                          child: SizedBox(
                            width: w,
                            height: _kHeight,
                            child: CustomPaint(
                              painter: _TrackPainter(
                                t: a.pxToT(px),
                                dividerT: a.dividerT,
                                atFull: atFull,
                                active: cs.primary,
                                inactive: sliderRailColor(cs),
                                mark: cs.onSurfaceVariant,
                                labelColor: atFull ? cs.primary : cs.onSurfaceVariant,
                              ),
                            ),
                          ),
                        ),
                      );
                    }),
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 6),
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: [
                          Text('${kResizeMinPercent.round()}%', style: small),
                          Text('${a.maxPercent.round()}% · ${a.maxPx.round()} px', style: small),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(top: 5),
                child: StepIconButton(
                  icon: AppIcons.plus,
                  onTap: px < a.maxPx - 1e-9 ? () => _nudge(1) : null,
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _TrackPainter extends CustomPainter {
  _TrackPainter({
    required this.t,
    required this.dividerT,
    required this.atFull,
    required this.active,
    required this.inactive,
    required this.mark,
    required this.labelColor,
  });

  final double t, dividerT;
  final bool atFull;
  final Color active, inactive, mark, labelColor;

  @override
  void paint(Canvas canvas, Size size) {
    final x0 = _kTrackPad, x1 = size.width - _kTrackPad;
    if (x1 <= x0) return;
    final cy = size.height - 14;
    double xAt(double v) => x0 + (x1 - x0) * v;
    final xt = xAt(t), xd = xAt(dividerT);

    final bar = Paint()..strokeCap = StrokeCap.round..strokeWidth = kSliderTrackHeight;
    canvas.drawLine(Offset(x0, cy), Offset(x1, cy), bar..color = inactive);
    canvas.drawLine(Offset(x0, cy), Offset(xt, cy), bar..color = active);

    // the 100% mark
    canvas.drawLine(
      Offset(xd, cy - 9),
      Offset(xd, cy + 9),
      Paint()
        ..strokeWidth = atFull ? 3 : 2
        ..strokeCap = StrokeCap.round
        ..color = atFull ? active : mark,
    );
    final tp = TextPainter(
      text: TextSpan(text: '100%', style: TextStyle(fontSize: 10, fontWeight: FontWeight.w600, color: labelColor)),
      textDirection: TextDirection.ltr,
    )..layout();
    final lx = (xd - tp.width / 2).clamp(0.0, math.max(0.0, size.width - tp.width)).toDouble();
    tp.paint(canvas, Offset(lx, 0));

    // thumb (the standard slider thumb)
    paintSliderThumb(canvas, Offset(xt, cy), active);
  }

  @override
  bool shouldRepaint(covariant _TrackPainter o) =>
      o.t != t ||
      o.dividerT != dividerT ||
      o.atFull != atFull ||
      o.active != active ||
      o.inactive != inactive ||
      o.mark != mark ||
      o.labelColor != labelColor;
}
