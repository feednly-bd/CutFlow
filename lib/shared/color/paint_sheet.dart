import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/gradient_model.dart';
import '../../core/services/preset_store.dart';
import 'color_editor.dart';
import 'color_math.dart';
import 'eyedropper_page.dart';
import 'gradient_editor.dart';
import 'paint_value.dart';
import 'preset_widgets.dart';
import '../../app/theme/colors.dart';

/// Opens the Color / Gradient editor as a popup.
///
/// While editing, [apply] is called for a live preview on the canvas (no Undo
/// step). On CANCEL / dismiss [restore] puts the old values back. On OK the
/// old values are restored, ONE Undo step is recorded, then [apply] runs with
/// the final value. OK without any change records nothing.
Future<void> editPaint(
  BuildContext context,
  EditorHost host, {
  required PaintValue initial,
  required void Function(PaintValue) apply,
  required VoidCallback restore,
  double aspect = 1,
  bool allowNone = false,
  bool showPresets = false,
  bool allowGradient = true,
  bool startInGradient = false,
}) async {
  await PresetStore.instance.ensureLoaded();
  if (!context.mounted) return;
  var closed = false; // no preview may arrive after restore()
  final result = await showDialog<PaintValue>(
    context: context,
    builder: (ctx) => _PaintPopup(
      host: host,
      initial: initial,
      aspect: aspect <= 0 || aspect.isNaN ? 1 : aspect,
      allowNone: allowNone,
      showPresets: showPresets,
      allowGradient: allowGradient,
      startInGradient: startInGradient,
      onPreview: (v) {
        if (closed) return;
        apply(v);
        host.changed();
      },
    ),
  );
  closed = true;
  restore();
  if (result != null) {
    host.checkpoint();
    apply(result);
    final store = PresetStore.instance;
    if (result.gradient != null) {
      store.pushRecentGradient(result.gradient!);
      store.addCustomGradient(result.gradient!);
    } else if (result.solid != null && chA(result.solid!) > 0) {
      store.pushRecentColor(result.solid!);
      store.addCustomColor(result.solid!);
    }
  }
  host.changed();
}

GradientSpec defaultGradientFrom(int argb) {
  final base = chA(argb) == 0 ? 0xFFFFFFFF : (argb | 0xFF000000);
  final h = hsvOfArgb(base);
  final other = HSVColor.fromAHSV(
    1,
    (h.hue + 45) % 360,
    h.saturation < 0.15 ? 0.0 : h.saturation,
    h.value > 0.5 ? h.value * 0.55 : (h.value + 0.5).clamp(0, 1).toDouble(),
  );
  return GradientSpec.fromColors(
    [base, argbOfHsv(other)],
    start: const Offset(0.5, 0),
    end: const Offset(0.5, 1),
  );
}

class _PaintPopup extends StatefulWidget {
  const _PaintPopup({
    required this.host,
    required this.initial,
    required this.aspect,
    required this.allowNone,
    required this.showPresets,
    required this.allowGradient,
    required this.startInGradient,
    required this.onPreview,
  });

  final EditorHost host;
  final PaintValue initial;
  final double aspect;
  final bool allowNone;
  final bool showPresets;
  final bool allowGradient;
  final bool startInGradient;
  final ValueChanged<PaintValue> onPreview;

  @override
  State<_PaintPopup> createState() => _PaintPopupState();
}

class _PaintPopupState extends State<_PaintPopup> {
  int _mode = 0; // 0 colour, 1 gradient
  late int _solid;
  late GradientSpec _grad;
  int _colorKey = 0;

  @override
  void initState() {
    super.initState();
    final i = widget.initial;
    if (i.gradient != null && widget.allowGradient) {
      _grad = i.gradient!.copy();
      _solid = _grad.stops.first.argb;
      _mode = 1;
    } else {
      _solid = i.solid ?? (i.gradient?.stops.first.argb ?? 0xFFFFFFFF);
      _grad = defaultGradientFrom(_solid);
      if (widget.startInGradient && widget.allowGradient) {
        _mode = 1;
      }
    }
  }

  PaintValue _value() =>
      _mode == 1 ? PaintValue.gradient(_grad) : PaintValue.solid(_solid);

  bool _dirty = false; // something was really changed
  bool _previewQueued = false;

  /// Live preview, at most once per screen frame: a fast drag then never
  /// repaints the canvas more often than the screen can show it.
  void _emit() {
    _dirty = true;
    if (_previewQueued) return;
    _previewQueued = true;
    SchedulerBinding.instance.scheduleFrameCallback((_) {
      _previewQueued = false;
      if (mounted) widget.onPreview(_value());
    });
  }

  void _setMode(int m) {
    if (m == _mode) return;
    setState(() {
      _mode = m;
      if (m == 0) _colorKey++;
    });
    _emit();
  }

  Future<int?> _eyedrop() => pickColorFromCanvas(context, widget.host);

  void _useValue(PaintValue v) {
    setState(() {
      if (v.gradient != null) {
        _grad = v.gradient!;
        _mode = 1;
      } else if (v.solid != null) {
        _solid = v.solid!;
        _colorKey++;
        _mode = 0;
      }
    });
    _emit();
  }

  Widget _chip(String label, bool on, VoidCallback onTap) => Padding(
        padding: const EdgeInsets.symmetric(horizontal: 4),
        child: Material(
          color: on ? AppPalette.of(context).popupBackground : AppColors.black33,
          shape: const StadiumBorder(),
          child: InkWell(
            customBorder: const StadiumBorder(),
            onTap: onTap,
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Text(
                label,
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: on ? AppPalette.of(context).primaryText : Colors.white,
                ),
              ),
            ),
          ),
        ),
      );

  /// The modes this property has, shown ABOVE the card so the card itself is
  /// exactly the reference design.
  Widget? _header() {
    final chips = <Widget>[
      if (widget.allowGradient) ...[
        _chip('Color', _mode == 0, () => _setMode(0)),
        if (widget.allowGradient)
          _chip('Gradient', _mode == 1, () => _setMode(1)),
      ],
      if (widget.allowNone && _mode == 0)
        _chip('No color', chA(_solid) == 0, () {
          setState(() {
            _solid = 0;
            _colorKey++;
          });
          _emit();
        }),
    ];
    if (chips.isEmpty) return null;
    return FittedBox(
      fit: BoxFit.scaleDown,
      child: Row(mainAxisSize: MainAxisSize.min, children: chips),
    );
  }

  Widget _otherModes() {
    return Column(
      children: [
        Expanded(
          child: _mode == 1
              ? GradientEditor(
                  spec: _grad,
                  aspect: widget.aspect,
                  onChanged: _emit,
                  pickColor: (argb) => showColorDialog(
                    context,
                    initial: argb,
                    onEyedropper: _eyedrop,
                  ),
                )
              : const SizedBox.shrink(),
        ),
        if (_mode == 1 && widget.showPresets)
          PresetStrip(
            gradientMode: true,
            onSolid: (c) => _useValue(PaintValue.solid(c)),
            onGradient: (g) => _useValue(PaintValue.gradient(g)),
            onSave: () => savePresetDialog(context, gradient: _grad),
            onLibrary: () async {
              final v = await showPresetLibrary(context, gradientMode: true);
              if (v != null) _useValue(v);
            },
          ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final colorMode = _mode == 0;
    return ColorPopupFrame(
      header: _header(),
      height: colorMode
          ? null
          : (widget.showPresets ? 660 : 560),
      card: ColorPopupCard(
        expand: !colorMode,
        onCancel: () => Navigator.pop(context),
        onOk: () => Navigator.pop(context, _dirty ? _value() : null),
        child: colorMode
            ? ColorEditor(
                key: ValueKey('color$_colorKey'),
                initial: _solid,
                onEyedropper: _eyedrop,
                onChanged: (v) {
                  // the "No color" chip follows the current colour
                  final wasNone = chA(_solid) == 0;
                  _solid = v;
                  if (wasNone != (chA(v) == 0)) setState(() {});
                  _emit();
                },
              )
            : _otherModes(),
      ),
    );
  }
}
