import 'dart:ui' show Offset;
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/element_bounds.dart';
import '../../core/utils/snap_guides.dart';
import '../../core/utils/snap_targets.dart';
import 'panel_actions.dart';
import 'property_slider.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Shared behaviour of the Position and Relative Position panels:
/// changes show live on the canvas, ✓ keeps them as ONE Undo step,
/// ✕ (or closing the panel any other way) puts the element back.
mixin _PendingMove<T extends StatefulWidget> on State<T> {
  EditorHost get host;
  EditorElement get element;

  late double _origX, _origY;
  bool _done = false;
  bool _guided = false; // guides are on the canvas

  @override
  void initState() {
    super.initState();
    _origX = element.x;
    _origY = element.y;
  }

  bool get _moved => element.x != _origX || element.y != _origY;

  /// Moves the element (live preview, no Undo step yet).
  void moveTo(Offset o) {
    element.x = o.dx;
    element.y = o.dy;
    // Alignment & positioning guides stay visible while a picture is placed.
    final g = guidesFor(host.project, element);
    _guided = !g.isEmpty;
    host.showGuides(g);
    host.changed();
    setState(() {});
  }

  void confirm() {
    _done = true;
    host.showGuides(SnapGuides.none);
    _guided = false;
    if (_moved) {
      final fx = element.x, fy = element.y;
      element.x = _origX;
      element.y = _origY;
      host.checkpoint(); // Undo goes back to the position before the panel
      element.x = fx;
      element.y = fy;
      host.changed();
    }
    host.closePanel();
  }

  void cancel() {
    _done = true;
    host.showGuides(SnapGuides.none);
    _guided = false;
    if (_moved) {
      element.x = _origX;
      element.y = _origY;
      host.changed();
    }
    host.closePanel();
  }

  @override
  void dispose() {
    // Closed without ✓ (another tool tapped, selection changed): undo the preview.
    if (!_done && _moved) {
      final e = element, h = host, x = _origX, y = _origY;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        e.x = x;
        e.y = y;
        h.showGuides(SnapGuides.none);
        h.changed();
      });
    } else if (_guided) {
      final h = host;
      WidgetsBinding.instance.addPostFrameCallback(
        (_) => h.showGuides(SnapGuides.none),
      );
    }
    super.dispose();
  }
}

// ───────────────────────── Position ─────────────────────────

/// Six alignment buttons: Left, Horizontal Center, Right, Top, Vertical Center, Bottom.
class PositionPanel extends StatefulWidget {
  const PositionPanel({super.key, required this.host, required this.element});
  final EditorHost host;
  final EditorElement element;

  @override
  State<PositionPanel> createState() => _PositionPanelState();
}

class _PositionPanelState extends State<PositionPanel>
    with _PendingMove<PositionPanel> {
  @override
  EditorHost get host => widget.host;
  @override
  EditorElement get element => widget.element;

  void _align(PositionAnchor a) {
    final p = host.project;
    moveTo(alignedCenter(element, a, p.cw, p.ch));
  }

  @override
  Widget build(BuildContext context) {
    const row1 = [
      PositionAnchor.left,
      PositionAnchor.hCenter,
      PositionAnchor.right,
    ];
    const row2 = [
      PositionAnchor.top,
      PositionAnchor.vCenter,
      PositionAnchor.bottom,
    ];
    Widget row(List<PositionAnchor> l) => Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        for (final a in l)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 6),
            child: RoundIconButton(
              tooltip: _anchorName[a]!,
              onTap: () => _align(a),
              child: AlignIcon(a),
            ),
          ),
      ],
    );
    return ConfirmRailFrame(
      icon: AppIcons.move,
      title: 'Position',
      onConfirm: confirm,
      onCancel: cancel,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [row(row1), const SizedBox(height: 10), row(row2)],
      ),
    );
  }

  static const _anchorName = {
    PositionAnchor.left: 'Left',
    PositionAnchor.hCenter: 'Horizontal Center',
    PositionAnchor.right: 'Right',
    PositionAnchor.top: 'Top',
    PositionAnchor.vCenter: 'Vertical Center',
    PositionAnchor.bottom: 'Bottom',
  };
}

// ───────────────────────── Relative Position ─────────────────────────

/// "move by : Npx" slider with − / + and four direction buttons.
class RelativePositionPanel extends StatefulWidget {
  const RelativePositionPanel({
    super.key,
    required this.host,
    required this.element,
  });
  final EditorHost host;
  final EditorElement element;

  @override
  State<RelativePositionPanel> createState() => _RelativePositionPanelState();
}

class _RelativePositionPanelState extends State<RelativePositionPanel>
    with _PendingMove<RelativePositionPanel> {
  @override
  EditorHost get host => widget.host;
  @override
  EditorElement get element => widget.element;

  static const double _minStep = 1, _maxStep = 50;

  /// Kept between openings so repeated nudges stay at the same distance.
  static double _step = 5;

  void _go(double dx, double dy) =>
      moveTo(Offset(element.x + dx * _step, element.y + dy * _step));

  @override
  Widget build(BuildContext context) {
    return ConfirmRailFrame(
      icon: AppIcons.moveIn,
      title: 'Relative Position',
      onConfirm: confirm,
      onCancel: cancel,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          StepSlider(
            label: 'move by',
            value: _step,
            valueText: '${_step.round()}px',
            min: _minStep,
            max: _maxStep,
            onChanged: (v) => setState(() => _step = v.roundToDouble()),
          ),
          // The four arrows shrink on narrow panels (side panel of large screens).
          LayoutBuilder(
            builder: (context, cons) {
              final size = cons.maxWidth.isFinite
                  ? ((cons.maxWidth - 4 * 8) / 4).clamp(36.0, 56.0).toDouble()
                  : 56.0;
              return Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  for (final d in const [
                    (AppIcons.chevronLeft, -1.0, 0.0, 'Left'),
                    (AppIcons.chevronRight, 1.0, 0.0, 'Right'),
                    (AppIcons.chevronUp, 0.0, -1.0, 'Up'),
                    (AppIcons.chevronDown, 0.0, 1.0, 'Down'),
                  ])
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 4),
                      child: RoundIconButton(
                        size: size,
                        tooltip: d.$4,
                        onTap: () => _go(d.$2, d.$3),
                        child: AppIcon(d.$1),
                      ),
                    ),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

// ───────────────────────── shared pieces ─────────────────────────

/// Close / Done on TOP (same place and order as every other option) and
/// FIXED there: only the controls below them scroll, never the header.
class ConfirmRailFrame extends StatelessWidget {
  const ConfirmRailFrame({
    super.key,
    required this.child,
    required this.onConfirm,
    required this.onCancel,
    this.icon,
    this.title,
  });

  final Widget child;
  final VoidCallback onConfirm;
  final VoidCallback onCancel;
  final AppIconData? icon;
  final String? title;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final controls = Padding(
      padding: const EdgeInsets.fromLTRB(12, 10, 12, 12),
      child: Center(child: child),
    );
    return LayoutBuilder(
      builder: (context, cons) => Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // Header stays put, exactly like every other option.
          PanelActionBar(
            icon: icon,
            title: title,
            onClose: onCancel,
            onDone: onConfirm,
          ),
          Divider(height: 1, thickness: 0.6, color: cs.outlineVariant),
          if (cons.hasBoundedHeight)
            Flexible(child: SingleChildScrollView(child: controls))
          else
            controls,
        ],
      ),
    );
  }
}

/// White circle with a hairline border, like the buttons in the design.
class RoundIconButton extends StatelessWidget {
  const RoundIconButton({
    super.key,
    required this.child,
    required this.onTap,
    this.tooltip,
    this.size = 56,
  });
  final Widget child;
  final VoidCallback onTap;
  final String? tooltip;
  final double size;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final btn = Material(
      color: cs.surface,
      shape: CircleBorder(
        side: BorderSide(color: cs.outlineVariant, width: 0.6),
      ),
      child: InkWell(
        customBorder: const CircleBorder(),
        onTap: onTap,
        child: SizedBox(
          width: size,
          height: size,
          child: Center(child: child),
        ),
      ),
    );
    return tooltip == null ? btn : Tooltip(message: tooltip!, child: btn);
  }
}

/// Bar-and-arrow icons for the six alignments (drawn, so no icon-font dependency).
class AlignIcon extends StatelessWidget {
  const AlignIcon(this.anchor, {super.key, this.size = 28});
  final PositionAnchor anchor;
  final double size;

  @override
  Widget build(BuildContext context) => CustomPaint(
    size: Size.square(size),
    painter: _AlignPainter(anchor, Theme.of(context).colorScheme.primary),
  );
}

class _AlignPainter extends CustomPainter {
  _AlignPainter(this.a, this.color);
  final PositionAnchor a;
  final Color color;

  @override
  void paint(Canvas canvas, Size s) {
    final p = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = s.width * 0.1
      ..strokeCap = StrokeCap.butt
      ..strokeJoin = StrokeJoin.miter;
    final w = s.width, h = s.height, m = w / 2;
    final k = w * 0.2; // arrow-head size
    final path = Path();

    // Horizontal variants are drawn as-is; vertical ones are the same
    // drawing rotated 90° (so all six share one shape).
    void arrowTo(double x1, double y, double x2) {
      path.moveTo(x1, y);
      path.lineTo(x2, y);
      final d = x2 > x1 ? -1.0 : 1.0;
      path.moveTo(x2 + d * k, y - k);
      path.lineTo(x2, y);
      path.lineTo(x2 + d * k, y + k);
    }

    final vertical =
        a == PositionAnchor.top ||
        a == PositionAnchor.vCenter ||
        a == PositionAnchor.bottom;
    canvas.save();
    if (vertical) {
      canvas.translate(w, 0);
      canvas.rotate(1.5707963267948966);
    }
    switch (a) {
      case PositionAnchor.left:
      case PositionAnchor.top:
        path.moveTo(w * 0.1, h * 0.15);
        path.lineTo(w * 0.1, h * 0.85);
        arrowTo(w * 0.9, m, w * 0.28);
        break;
      case PositionAnchor.right:
      case PositionAnchor.bottom:
        path.moveTo(w * 0.9, h * 0.15);
        path.lineTo(w * 0.9, h * 0.85);
        arrowTo(w * 0.1, m, w * 0.72);
        break;
      case PositionAnchor.hCenter:
      case PositionAnchor.vCenter:
        path.moveTo(m, h * 0.1);
        path.lineTo(m, h * 0.9);
        arrowTo(w * 0.05, m, w * 0.40);
        arrowTo(w * 0.95, m, w * 0.60);
        break;
    }
    canvas.drawPath(path, p);
    canvas.restore();
  }

  @override
  bool shouldRepaint(_AlignPainter o) => o.a != a || o.color != color;
}
