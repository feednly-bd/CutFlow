import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/color/paint_field.dart';
import '../../shared/color/paint_value.dart';
import '../../shared/widgets/property_slider.dart';
import 'fx_data.dart';
import '../../shared/icons/icons.dart';

/// Small helper that every effect panel uses, so all seven panels behave the
/// same: an Enable switch + Reset on top, then `− slider +` rows. Any change
/// switches the effect on automatically, every drag / tap is one Undo step,
/// and colours use the app's ONE colour system (`PaintField`, solid only).
class _FxUi {
  _FxUi(this.host, this.e, this.fx);

  final EditorHost host;
  final EditorElement e;
  final FxEffect fx;

  void _commit() {
    fx.on = true;
    fx.write(e);
  }

  /// Enable switch + Reset, then [children].
  Widget panel(List<Widget> children, {bool stateLabel = true}) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Switch(
              value: fx.on,
              onChanged: (v) {
                host.checkpoint();
                fx.on = v;
                fx.write(e);
                host.changed();
              },
            ),
            const SizedBox(width: 4),
            if (stateLabel) Text(fx.on ? 'Enabled' : 'Disabled', style: const TextStyle(fontSize: 13)),
            const Spacer(),
            TextButton.icon(
              onPressed: () {
                host.checkpoint();
                fx.clear(e);
                host.changed();
              },
              icon: const AppIcon(AppIcons.reset),
              label: const Text('Reset'),
            ),
          ],
        ),
        ...children,
      ],
    );
  }

  /// `label : value` with `− slider +`.
  Widget slider(
    String label,
    double value,
    double min,
    double max,
    void Function(double) set, {
    String unit = '',
    double step = 1,
  }) =>
      PropertySlider(
        host: host,
        stepButtons: true,
        label: label,
        value: value,
        min: min,
        max: max,
        step: step,
        onSet: (v) {
          set(v);
          _commit();
        },
        fmt: (v) => '${v.round()}$unit',
      );

  /// A 0..1 value shown as 0..100 %.
  Widget percent(String label, double value01, void Function(double) set01, {double min = 0, double max = 100}) =>
      slider(label, value01 * 100, min, max, (v) => set01(v / 100), unit: '%');

  Widget angle(String label, double value, void Function(double) set) =>
      slider(label, value, 0, 360, set, unit: '°');

  /// A row of choices (one is selected).
  Widget chips(List<String> labels, int selected, void Function(int) pick) => Padding(
        padding: const EdgeInsets.only(bottom: 4),
        child: SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: Row(
            children: [
              for (var i = 0; i < labels.length; i++)
                Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: ChoiceChip(
                    label: Text(labels[i]),
                    selected: selected == i,
                    onSelected: (_) {
                      host.checkpoint();
                      pick(i);
                      _commit();
                      host.changed();
                    },
                  ),
                ),
            ],
          ),
        ),
      );

  Widget heading(BuildContext context, String text) => Padding(
        padding: const EdgeInsets.only(top: 6, bottom: 2),
        child: Text(text,
            style: TextStyle(
                fontSize: 12, fontWeight: FontWeight.w600, color: Theme.of(context).colorScheme.onSurfaceVariant)),
      );

  /// Solid colour through the global colour system.
  Widget color(int value, void Function(int) set) {
    final snap = FxStore.snapshot(e);
    final legacyBlur = e.shadowBlur;
    return PaintField(
      host: host,
      value: PaintValue.solid(value),
      allowGradient: false,
      apply: (v) {
        set(v.solid ?? value);
        _commit();
      },
      restore: () {
        FxStore.restore(e, snap);
        e.shadowBlur = legacyBlur;
      },
    );
  }
}

// ───────────────────────── Shadow ─────────────────────────

/// Shadow: colour, opacity, blur, light angle, distance, spread.
class ShadowOption extends PropertyDefinition {
  const ShadowOption();

  @override
  String get toolId => 'shadow';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = ShadowFx.of(element);
    final u = _FxUi(host, element, s);
    return u.panel([
      u.slider('Blur', s.blur, 0, 100, (v) => s.blur = v),
      u.slider('Distance', s.dist, 0, 100, (v) => s.dist = v),
      u.angle('Angle', s.angle, (v) => s.angle = v),
      u.slider('Spread', s.spread, 0, 40, (v) => s.spread = v),
      u.percent('Opacity', s.opacity, (v) => s.opacity = v),
      u.heading(context, 'Color'),
      u.color(s.color, (v) => s.color = v),
    ]);
  }
}

// ───────────────────────── Inner Shadow ─────────────────────────

/// Inner Shadow: colour, opacity, blur, light angle, distance, size (choke).
class InnerShadowOption extends PropertyDefinition {
  const InnerShadowOption();

  @override
  String get toolId => 'inner_shadow';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = InnerShadowFx.of(element);
    final u = _FxUi(host, element, s);
    return u.panel([
      u.slider('Blur', s.blur, 0, 60, (v) => s.blur = v),
      u.slider('Distance', s.dist, 0, 60, (v) => s.dist = v),
      u.angle('Angle', s.angle, (v) => s.angle = v),
      u.slider('Size', s.choke, 0, 30, (v) => s.choke = v),
      u.percent('Opacity', s.opacity, (v) => s.opacity = v),
      u.heading(context, 'Color'),
      u.color(s.color, (v) => s.color = v),
    ]);
  }
}

// ───────────────────────── Emboss ─────────────────────────

/// Emboss: raised / sunken, depth, softness, light angle, highlight + shadow
/// colour and strength.
class EmbossOption extends PropertyDefinition {
  const EmbossOption();

  @override
  String get toolId => 'emboss';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = EmbossFx.of(element);
    final u = _FxUi(host, element, s);
    return u.panel([
      u.chips(const ['Emboss', 'Deboss'], s.deboss ? 1 : 0, (i) => s.deboss = i == 1),
      u.slider('Depth', s.depth, 1, 20, (v) => s.depth = v),
      u.slider('Soften', s.soften, 0, 20, (v) => s.soften = v),
      u.angle('Light angle', s.angle, (v) => s.angle = v),
      u.percent('Highlight', s.hiOpacity, (v) => s.hiOpacity = v),
      u.color(s.hiColor, (v) => s.hiColor = v),
      u.percent('Shadow', s.shOpacity, (v) => s.shOpacity = v),
      u.color(s.shColor, (v) => s.shColor = v),
    ]);
  }
}

// ───────────────────────── Perspective ─────────────────────────

/// Perspective: drag the four corner handles on the canvas (free corner
/// pin, like the reference) or pick one of four trapezoid presets.
class PerspectiveOption extends PropertyDefinition {
  const PerspectiveOption();

  @override
  String get toolId => 'perspective';

  /// Trapezoid presets (TL, TR, BR, BL in half-size units): left side
  /// shorter, right side shorter, top shorter, bottom shorter.
  static const List<List<double>> presets = [
    [-1, -0.55, 1, -1, 1, 1, -1, 0.55],
    [-1, -1, 1, -0.55, 1, 0.55, -1, 1],
    [-0.55, -1, 0.55, -1, 1, 1, -1, 1],
    [-1, -1, 1, -1, 0.55, 1, -0.55, 1],
  ];

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = PerspectiveFx.of(element);
    final u = _FxUi(host, element, s);
    void applyPreset(List<double> pts) {
      host.checkpoint();
      s.pts = List.of(pts);
      s.on = true;
      s.write(element);
      host.changed();
    }

    return u.panel([
      Row(
        mainAxisAlignment: MainAxisAlignment.spaceEvenly,
        children: [
          for (final preset in presets)
            IconButton(
              tooltip: 'Perspective preset',
              onPressed: () => applyPreset(preset),
              icon: CustomPaint(
                  size: const Size(40, 30),
                  painter: _QuadPainter(
                      preset, Theme.of(context).colorScheme.onSurface)),
            ),
        ],
      ),
    ], stateLabel: false);
  }
}

/// Little trapezoid outline with corner dots (preset button icon).
class _QuadPainter extends CustomPainter {
  const _QuadPainter(this.pts, this.color);
  final List<double> pts;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final c = Offset(size.width / 2, size.height / 2);
    final corners = [
      for (var i = 0; i < 4; i++)
        c + Offset(pts[i * 2] * size.width * 0.42, pts[i * 2 + 1] * size.height * 0.42),
    ];
    final line = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.6
      ..color = color;
    final path = Path()..moveTo(corners[0].dx, corners[0].dy);
    for (final p in corners.skip(1)) {
      path.lineTo(p.dx, p.dy);
    }
    path.close();
    canvas.drawPath(path, line);
    for (final p in corners) {
      canvas.drawCircle(p, 2.4, Paint()..color = color);
    }
  }

  @override
  bool shouldRepaint(covariant _QuadPainter old) => old.pts != pts || old.color != color;
}

// ───────────────────────── 3D Rotate ─────────────────────────

/// 3D Rotate: X / Y / Z angles, camera depth and a few quick presets.
class Rotate3dOption extends PropertyDefinition {
  const Rotate3dOption();

  @override
  String get toolId => 'rotate_3d';

  static const _presets = <(String, double, double, double)>[
    ('Flat', 0.0, 0.0, 0.0),
    ('Left', 0.0, -40.0, 0.0),
    ('Right', 0.0, 40.0, 0.0),
    ('Up', -40.0, 0.0, 0.0),
    ('Down', 40.0, 0.0, 0.0),
    ('Tilt', -25.0, 30.0, -8.0),
  ];

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = Rotate3dFx.of(element);
    final u = _FxUi(host, element, s);
    return u.panel([
      u.chips(
        [for (final p in _presets) p.$1],
        -1,
        (i) {
          s.rx = _presets[i].$2;
          s.ry = _presets[i].$3;
          s.rz = _presets[i].$4;
        },
      ),
      u.slider('Rotate X', s.rx, -180, 180, (v) => s.rx = v, unit: '°'),
      u.slider('Rotate Y', s.ry, -180, 180, (v) => s.ry = v, unit: '°'),
      u.slider('Rotate Z', s.rz, -180, 180, (v) => s.rz = v, unit: '°'),
      u.slider('Depth', s.depth, 0, 100, (v) => s.depth = v, unit: '%'),
    ]);
  }
}

// ───────────────────────── 3D Text ─────────────────────────

/// 3D Text: extrusion depth, direction, side colour, shading, side opacity.
class Text3dOption extends PropertyDefinition {
  const Text3dOption();

  @override
  String get toolId => 'text_3d';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = Text3dFx.of(element);
    final u = _FxUi(host, element, s);
    return u.panel([
      u.slider('Depth', s.depth, 0, 100, (v) => s.depth = v),
      u.angle('Direction', s.angle, (v) => s.angle = v),
      u.percent('Shade', s.shade, (v) => s.shade = v),
      u.percent('Side opacity', s.sideOpacity, (v) => s.sideOpacity = v),
      u.heading(context, 'Side color'),
      u.color(s.color, (v) => s.color = v),
    ]);
  }
}

// ───────────────────────── 3D Shadow ─────────────────────────

/// 3D Shadow: Long shadow or Floor shadow, with blur, opacity, fade, colour.
class Shadow3dOption extends PropertyDefinition {
  const Shadow3dOption();

  @override
  String get toolId => 'shadow_3d';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final s = Shadow3dFx.of(element);
    final u = _FxUi(host, element, s);
    final floor = s.style == 1;
    return u.panel([
      u.chips(const ['Long', 'Floor'], s.style, (i) => s.style = i),
      if (!floor) ...[
        u.angle('Direction', s.angle, (v) => s.angle = v),
        u.slider('Length', s.length, 0, 200, (v) => s.length = v),
      ] else ...[
        u.slider('Lean', s.lean, -60, 60, (v) => s.lean = v, unit: '°'),
        u.slider('Height', s.height, 10, 100, (v) => s.height = v, unit: '%'),
        u.slider('Gap', s.gap, -50, 100, (v) => s.gap = v),
      ],
      u.slider('Blur', s.blur, 0, 40, (v) => s.blur = v),
      u.percent('Fade', s.fade, (v) => s.fade = v),
      u.percent('Opacity', s.opacity, (v) => s.opacity = v),
      u.heading(context, 'Color'),
      u.color(s.color, (v) => s.color = v),
    ]);
  }
}

/// All seven effect panels (see `fx_module.dart`).
class FxOptions {
  FxOptions._();

  static const List<PropertyDefinition> all = [
    ShadowOption(),
    InnerShadowOption(),
    EmbossOption(),
    PerspectiveOption(),
    Rotate3dOption(),
    Text3dOption(),
    Shadow3dOption(),
  ];
}
