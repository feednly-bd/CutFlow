import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/models/gradient_model.dart';
import '../../core/services/paint_service.dart';
import 'gradient_canvas.dart';
import 'gradient_stop_bar.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Geometry presets shown above the canvas (reference: six small squares).
class _GeoPreset {
  const _GeoPreset(this.label, this.kind, this.start, this.end);
  final String label;
  final GradientKind kind;
  final Offset start;
  final Offset end;
}

const List<_GeoPreset> _geo = [
  _GeoPreset('Linear L→R', GradientKind.linear, Offset(0, 0.5), Offset(1, 0.5)),
  _GeoPreset('Linear T→B', GradientKind.linear, Offset(0.5, 0), Offset(0.5, 1)),
  _GeoPreset('Diagonal', GradientKind.linear, Offset(0, 0), Offset(1, 1)),
  _GeoPreset('Radial Center', GradientKind.radial, Offset(0.5, 0.5), Offset(1, 1)),
  _GeoPreset('Radial Edge', GradientKind.radial, Offset(0, 0), Offset(1, 1)),
  _GeoPreset('Custom', GradientKind.linear, Offset(0.5, 0.5), Offset(0.5, 0.5)),
];

/// Gradient mode body: presets, interactive canvas, stop bar, toolbar.
/// Stop positions, angle and radius are set by dragging on the bar / preview.
/// Edits [spec] in place and calls [onChanged] after every change.
class GradientEditor extends StatefulWidget {
  const GradientEditor({
    super.key,
    required this.spec,
    required this.aspect,
    required this.onChanged,
    required this.pickColor,
  });

  final GradientSpec spec;
  final double aspect;
  final VoidCallback onChanged;

  /// Opens the colour dialog for an ARGB colour; null = cancelled.
  final Future<int?> Function(int argb) pickColor;

  @override
  State<GradientEditor> createState() => _GradientEditorState();
}

class _GradientEditorState extends State<GradientEditor> {
  GradientStop? _sel;

  GradientSpec get g => widget.spec;

  @override
  void initState() {
    super.initState();
    _sel = g.stops.first;
  }

  @override
  void didUpdateWidget(covariant GradientEditor old) {
    super.didUpdateWidget(old);
    if (_sel == null || !g.stops.any((s) => identical(s, _sel))) _sel = g.stops.first;
  }

  int get _selIndex => g.stops.indexWhere((s) => identical(s, _sel));

  void _commit() {
    g.sortStops();
    widget.onChanged();
    setState(() {});
  }

  int _presetIndex() {
    for (var i = 0; i < _geo.length - 1; i++) {
      final p = _geo[i];
      if (p.kind == g.kind && (p.start - g.start).distance < 0.03 && (p.end - g.end).distance < 0.03) return i;
    }
    return _geo.length - 1;
  }

  void _applyGeo(int i) {
    if (i == _geo.length - 1) return; // Custom = keep the current geometry
    final p = _geo[i];
    g.kind = p.kind;
    g.start = p.start;
    g.end = p.end;
    _commit();
  }

  void _snack(String m) {
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(m), duration: const Duration(seconds: 1)));
  }

  void _add() {
    final i = _selIndex;
    double pos;
    if (g.stops.length >= 20) return _snack('Maximum 20 stops');
    if (i < 0) {
      pos = 0.5;
    } else if (i < g.stops.length - 1) {
      pos = (g.stops[i].pos + g.stops[i + 1].pos) / 2;
    } else {
      pos = i > 0 ? (g.stops[i].pos + g.stops[i - 1].pos) / 2 : 0.5;
    }
    final s = GradientStop.fromArgb(g.colorAt(pos), pos);
    g.stops.add(s);
    _sel = s;
    _commit();
  }

  void _remove() {
    if (g.stops.length <= 2) return _snack('At least 2 color stops are required');
    final i = _selIndex;
    g.stops.removeAt(i);
    _sel = g.stops[math.min(i, g.stops.length - 1)];
    _commit();
  }

  void _step(int d) {
    final i = (_selIndex + d).clamp(0, g.stops.length - 1).toInt();
    setState(() => _sel = g.stops[i]);
  }

  void _reverse() {
    g.reverse();
    _commit();
  }

  void _duplicate() {
    final s = _sel;
    if (s == null || g.stops.length >= 20) return;
    final c = s.copy();
    c.pos = s.pos + 0.06 <= 1 ? s.pos + 0.06 : s.pos - 0.06;
    c.pos = c.pos.clamp(0.0, 1.0).toDouble();
    g.stops.add(c);
    _sel = c;
    _commit();
  }

  Future<void> _editColor() async {
    final s = _sel;
    if (s == null) return;
    final v = await widget.pickColor(s.argb);
    if (v == null || !mounted) return;
    s.color = 0xFF000000 | (v & 0xFFFFFF);
    s.opacity = ((v >> 24) & 0xFF) / 255.0;
    _commit();
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final sel = _sel;
    final idx = _selIndex;
    final geo = _presetIndex();

    Widget tool(AppIconData icon, String tip, VoidCallback? onTap) => Tooltip(
          message: tip,
          child: SizedBox(
            width: 40,
            height: 40,
            child: IconButton.filled(
              padding: EdgeInsets.zero,
              style: IconButton.styleFrom(
                backgroundColor: AppColors.blue,
                disabledBackgroundColor: cs.surfaceContainerHighest,
                foregroundColor: Colors.white,
              ),
              onPressed: onTap,
              // grey when disabled: a white icon would vanish on the light fill
              icon: AppIcon(icon,
                  color: onTap == null ? AppColors.inactiveGrey : Colors.white),
            ),
          ),
        );

    return Column(
      children: [
        SizedBox(
          height: 50,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
            itemCount: _geo.length,
            separatorBuilder: (_, __) => const SizedBox(width: 8),
            itemBuilder: (_, i) => Tooltip(
              message: _geo[i].label,
              child: GestureDetector(
                onTap: () => _applyGeo(i),
                child: Container(
                  width: 52,
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(6),
                    border: Border.all(color: i == geo ? cs.primary : cs.outlineVariant, width: i == geo ? 3 : 1),
                  ),
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(4),
                    child: CustomPaint(painter: _GeoThumb(i, i == _geo.length - 1 ? g : null)),
                  ),
                ),
              ),
            ),
          ),
        ),
        Expanded(
          child: ClipRect(
            child: GradientCanvas(
              spec: g,
              aspect: widget.aspect,
              onChanged: () {
                widget.onChanged();
                setState(() {});
              },
            ),
          ),
        ),
        Wrap(
          alignment: WrapAlignment.center,
          spacing: 6,
          runSpacing: 6,
          children: [
            tool(AppIcons.plus, 'Add stop', _add),
            tool(AppIcons.minus, 'Remove stop', g.stops.length > 2 ? _remove : null),
            tool(AppIcons.chevronLeft, 'Previous stop', idx > 0 ? () => _step(-1) : null),
            tool(AppIcons.swapHorizontal, 'Reverse gradient', _reverse),
            tool(AppIcons.chevronRight, 'Next stop', idx >= 0 && idx < g.stops.length - 1 ? () => _step(1) : null),
            tool(AppIcons.paintBucket, 'Edit stop color', _editColor),
            tool(AppIcons.copy, 'Duplicate stop', _duplicate),
          ],
        ),
        const SizedBox(height: 14),
        GradientStopBar(
          spec: g,
          selected: sel,
          onSelect: (s) => setState(() => _sel = s),
          onMove: (s, pos) {
            s.pos = pos;
            _commit();
          },
          onEditColor: _editColor,
        ),
      ],
    );
  }
}

class _GeoThumb extends CustomPainter {
  _GeoThumb(this.index, this.custom);
  final int index;
  final GradientSpec? custom;

  @override
  void paint(Canvas canvas, Size size) {
    final r = Offset.zero & size;
    final p = _geo[index];
    final spec = GradientSpec.fromColors(
      const [0xFFB3E5FC, 0xFF01579B],
      kind: custom?.kind ?? p.kind,
      start: custom?.start ?? p.start,
      end: custom?.end ?? p.end,
    );
    canvas.drawRect(r, Paint()..shader = gradientShader(spec, r));
    if (custom != null) {
      // "custom" shows a small drag icon hint
      final tp = TextPainter(
        text: const TextSpan(text: '✥', style: TextStyle(color: Colors.white, fontSize: 18)),
        textDirection: TextDirection.ltr,
      )..layout();
      tp.paint(canvas, r.center - Offset(tp.width / 2, tp.height / 2));
    }
  }

  @override
  bool shouldRepaint(covariant _GeoThumb old) => custom != null;
}
