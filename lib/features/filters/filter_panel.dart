import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/option_tile.dart';
import 'filter_controller.dart';
import 'filter_model.dart';

/// The iPhone-Photos-style Adjust option, copied exactly from CutFlow
/// (`AdjustPanel.kt`): one horizontal row of options (icon + name, with a
/// ring that shows how far the option is moved), a slider for the
/// selected option (0 = neutral, live number) and Reset / Reset All.
/// Used by the Filter tab and by the image "Color Filters" tool.
class FilterPanel extends StatefulWidget {
  const FilterPanel({super.key, required this.host, required this.element});

  final EditorHost host;

  /// The picture layer being filtered; null = the photo background.
  final EditorElement? element;

  /// Body of the Filter tab: a selected picture layer, otherwise the photo
  /// background (the main picture), otherwise a hint.
  static Widget tabBody(EditorHost host, EditorElement? selected) {
    if (selected != null && selected.type == ElementType.image) {
      return FilterPanel(host: host, element: selected);
    }
    final p = host.project;
    if (p.bgKind == kBgPhoto && p.bgRef != null) {
      return FilterPanel(host: host, element: null);
    }
    return const OptionHint(
        'Add a background photo or select an image to apply filters');
  }

  @override
  State<FilterPanel> createState() => _FilterPanelState();
}

class _FilterPanelState extends State<FilterPanel> {
  AdjustOption _selected = AdjustOption.exposure;
  bool _analyzing = false;
  bool _dragging = false;

  EditorHost get host => widget.host;
  EditorElement? get e => widget.element;
  AdjustParams get adjust =>
      e == null ? bgAdjustOf(host.project) : adjustOf(e!);

  void _change(AdjustParams next) {
    if (e == null) {
      setBgAdjust(host.project, next);
    } else {
      setAdjust(e!, next);
    }
    host.changed();
    setState(() {});
  }

  /// A tap on Reset / Reset All / Auto is ONE undo step.
  void _commit(AdjustParams next) {
    host.checkpoint();
    _change(next);
  }

  Future<void> _runAuto() async {
    if (_analyzing) return;
    setState(() => _analyzing = true);
    await FilterController.runAuto(host, e);
    if (mounted) setState(() => _analyzing = false);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final value = adjust.valueOf(_selected);
    final cyan = _accent(context);
    return Column(
      children: [
        // Selected option: name + live value.
        SizedBox(
          height: 32,
          child: Row(
            children: [
              Text(_selected.label,
                  style: TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      color: cs.onSurface)),
              if (_analyzing) ...[
                const SizedBox(width: 10),
                SizedBox(
                  width: 14,
                  height: 14,
                  child: CircularProgressIndicator(strokeWidth: 2, color: cyan),
                ),
                const SizedBox(width: 6),
                Text('Analyzing…',
                    style: TextStyle(fontSize: 11, color: cs.onSurfaceVariant)),
              ],
              const Spacer(),
              SizedBox(
                width: 48,
                child: Text(
                  value.round().toString(),
                  textAlign: TextAlign.end,
                  style: TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.bold,
                    color: adjust.isChanged(_selected)
                        ? cyan
                        : cs.onSurfaceVariant,
                  ),
                ),
              ),
            ],
          ),
        ),
        _AdjustSlider(
          value: value,
          min: _selected.min,
          max: _selected.max,
          onChanged: (v) {
            if (!_dragging) {
              _dragging = true;
              host.checkpoint();
            }
            _change(adjust.withValue(_selected, v));
          },
          onChangeEnd: () => _dragging = false,
        ),
        const SizedBox(height: 6),
        SizedBox(
          height: 74,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 2),
            itemCount: AdjustOption.values.length,
            separatorBuilder: (_, __) => const SizedBox(width: 6),
            itemBuilder: (ctx, i) {
              final opt = AdjustOption.values[i];
              return _AdjustOptionTile(
                option: opt,
                value: adjust.valueOf(opt),
                changed: adjust.isChanged(opt),
                isSelected: opt == _selected,
                onTap: () {
                  setState(() => _selected = opt);
                  // First tap on Auto looks at the picture and switches
                  // Auto on; the slider is then its strength.
                  if (opt == AdjustOption.auto &&
                      !adjust.hasAutoValues &&
                      !_analyzing) {
                    _runAuto();
                  }
                },
              );
            },
          ),
        ),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Row(
              children: [
                IconButton(
                  onPressed: (host as dynamic).canUndo == true
                      ? () {
                          (host as dynamic).undo();
                          setState(() {});
                        }
                      : null,
                  icon: const AppIcon(AppIcons.undo),
                  iconSize: 36,
                  constraints:
                      const BoxConstraints.tightFor(width: 36, height: 36),
                  padding: EdgeInsets.zero,
                ),
                IconButton(
                  onPressed: (host as dynamic).canRedo == true
                      ? () {
                          (host as dynamic).redo();
                          setState(() {});
                        }
                      : null,
                  icon: const AppIcon(AppIcons.redo),
                  iconSize: 36,
                  constraints:
                      const BoxConstraints.tightFor(width: 36, height: 36),
                  padding: EdgeInsets.zero,
                ),
              ],
            ),
            if (_selected == AdjustOption.auto)
              TextButton(
                onPressed: _analyzing ? null : _runAuto,
                child: Text('Analyze again',
                    style: TextStyle(
                        fontSize: 12,
                        color: _analyzing ? cs.onSurfaceVariant : cyan)),
              ),
            TextButton(
              onPressed: adjust.isChanged(_selected)
                  ? () => _commit(adjust.reset(_selected))
                  : null,
              child: Text('Reset',
                  style: TextStyle(
                      fontSize: 12,
                      color: adjust.isChanged(_selected)
                          ? cyan
                          : cs.onSurfaceVariant)),
            ),
            TextButton(
              onPressed: !adjust.isDefault
                  ? () => _commit(const AdjustParams())
                  : null,
              child: Text('Reset All',
                  style: TextStyle(
                      fontSize: 12,
                      color: !adjust.isDefault
                          ? const Color(0xFFFF5263)
                          : cs.onSurfaceVariant)),
            ),
          ],
        ),
      ],
    );
  }
}

/// Cyan on the dark theme, the app's primary colour on the light one.
Color _accent(BuildContext context) =>
    Theme.of(context).brightness == Brightness.dark
        ? const Color(0xFF1BE3DA)
        : AppPalette.of(context).primaryButton;

AppIconData _iconOf(AdjustOption o) => switch (o) {
      AdjustOption.auto => AppIcons.sparkles,
      AdjustOption.exposure => AppIcons.lightbulb,
      AdjustOption.brilliance => AppIcons.star,
      AdjustOption.highlights => AppIcons.eye,
      AdjustOption.shadows => AppIcons.dropHalf,
      AdjustOption.contrast => AppIcons.contrast,
      AdjustOption.brightness => AppIcons.opacity,
      AdjustOption.blackPoint => AppIcons.disc,
      AdjustOption.saturation => AppIcons.palette,
      AdjustOption.vibrance => AppIcons.gradient,
      AdjustOption.warmth => AppIcons.heart,
      AdjustOption.tint => AppIcons.pipette,
      AdjustOption.sharpness => AppIcons.triangle,
      AdjustOption.definition => AppIcons.blur,
      AdjustOption.noiseReduction => AppIcons.noise,
      AdjustOption.vignette => AppIcons.ring,
    };

class _AdjustOptionTile extends StatelessWidget {
  const _AdjustOptionTile({
    required this.option,
    required this.value,
    required this.changed,
    required this.isSelected,
    required this.onTap,
  });

  final AdjustOption option;
  final double value;
  final bool changed, isSelected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final cyan = _accent(context);
    final span = math.max(option.min.abs(), option.max.abs()).clamp(1.0, 100.0);
    final fraction = (value.abs() / span).clamp(0.0, 1.0).toDouble();
    final tint = isSelected
        ? cyan
        : changed
            ? cs.onSurface
            : cs.onSurfaceVariant;
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(12),
      child: SizedBox(
        width: 66,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 4),
          child: Column(
            children: [
              SizedBox(
                width: 46,
                height: 46,
                child: Stack(
                  alignment: Alignment.center,
                  children: [
                    Container(
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        color: isSelected
                            ? cyan.withValues(alpha: 0.16)
                            : cs.surfaceContainerHighest,
                      ),
                    ),
                    // Ring = how far the option is moved.
                    CustomPaint(
                      size: const Size(46, 46),
                      painter: _RingPainter(fraction, cyan, cs.outlineVariant),
                    ),
                    AppIcon(_iconOf(option), size: 22, color: tint),
                    if (changed)
                      Positioned(
                        top: 4,
                        right: 4,
                        child: Container(
                          width: 7,
                          height: 7,
                          decoration: BoxDecoration(
                              shape: BoxShape.circle, color: cyan),
                        ),
                      ),
                  ],
                ),
              ),
              const SizedBox(height: 4),
              Text(
                option.label,
                maxLines: 1,
                textAlign: TextAlign.center,
                style: TextStyle(
                    fontSize: 10,
                    color: isSelected ? cyan : cs.onSurfaceVariant),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _RingPainter extends CustomPainter {
  _RingPainter(this.fraction, this.color, this.track);
  final Color track;
  final double fraction;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    const stroke = 2.5;
    final rect = Rect.fromLTWH(
        stroke / 2, stroke / 2, size.width - stroke, size.height - stroke);
    canvas.drawCircle(
      size.center(Offset.zero),
      (size.width - stroke) / 2,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = stroke
        ..color = track,
    );
    if (fraction > 0.004) {
      canvas.drawArc(
        rect,
        -math.pi / 2,
        2 * math.pi * fraction,
        false,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = stroke
          ..strokeCap = StrokeCap.round
          ..color = color,
      );
    }
  }

  @override
  bool shouldRepaint(_RingPainter old) =>
      old.fraction != fraction || old.color != color;
}

/// Slider whose fill starts at the NEUTRAL point (0) for two-way options,
/// like the iPhone slider. One-way options (min = 0) fill from the left.
class _AdjustSlider extends StatelessWidget {
  const _AdjustSlider({
    required this.value,
    required this.min,
    required this.max,
    required this.onChanged,
    required this.onChangeEnd,
  });

  final double value, min, max;
  final ValueChanged<double> onChanged;
  final VoidCallback onChangeEnd;

  @override
  Widget build(BuildContext context) {
    final cyan = _accent(context);
    final span = math.max(max - min, 0.0001);
    final neutral = ((0 - min) / span).clamp(0.0, 1.0).toDouble();
    return SizedBox(
      height: 30,
      child: SliderTheme(
        data: SliderTheme.of(context).copyWith(
          trackHeight: 4,
          thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 8),
          overlayShape: const RoundSliderOverlayShape(overlayRadius: 16),
          activeTrackColor: cyan,
          inactiveTrackColor: Theme.of(context).colorScheme.outlineVariant,
          thumbColor: cyan,
          trackShape: _NeutralTrackShape(neutral),
        ),
        child: Slider(
          value: value.clamp(min, max).toDouble(),
          min: min,
          max: max,
          onChanged: (v) {
            // Snap to whole numbers; 0 gets a little magnet.
            final r = v.roundToDouble();
            onChanged(r.abs() <= 1 && min < 0 ? 0 : r);
          },
          onChangeEnd: (_) => onChangeEnd(),
        ),
      ),
    );
  }
}

/// Track fill from the neutral point to the thumb, with a tick at neutral.
class _NeutralTrackShape extends SliderTrackShape {
  _NeutralTrackShape(this.neutral);
  final double neutral;

  @override
  Rect getPreferredRect({
    required RenderBox parentBox,
    Offset offset = Offset.zero,
    required SliderThemeData sliderTheme,
    bool isEnabled = false,
    bool isDiscrete = false,
  }) {
    final h = sliderTheme.trackHeight ?? 4;
    return Rect.fromLTWH(offset.dx, offset.dy + (parentBox.size.height - h) / 2,
        parentBox.size.width, h);
  }

  @override
  void paint(
    PaintingContext context,
    Offset offset, {
    required RenderBox parentBox,
    required SliderThemeData sliderTheme,
    required Animation<double> enableAnimation,
    required Offset thumbCenter,
    Offset? secondaryOffset,
    bool isEnabled = false,
    bool isDiscrete = false,
    required TextDirection textDirection,
  }) {
    final rect = getPreferredRect(
        parentBox: parentBox, offset: offset, sliderTheme: sliderTheme);
    final canvas = context.canvas;
    final r = Radius.circular(rect.height / 2);
    canvas.drawRRect(
      RRect.fromRectAndRadius(rect, r),
      Paint()..color = sliderTheme.inactiveTrackColor ?? Colors.white24,
    );
    final nx = rect.left + rect.width * neutral;
    final from = math.min(thumbCenter.dx, nx);
    final to = math.max(thumbCenter.dx, nx);
    if (to > from) {
      canvas.drawRRect(
        RRect.fromRectAndRadius(
            Rect.fromLTRB(from, rect.top, to, rect.bottom), r),
        Paint()..color = sliderTheme.activeTrackColor ?? Colors.cyan,
      );
    }
    if (neutral > 0.01 && neutral < 0.99) {
      canvas.drawRect(
        Rect.fromLTWH(nx - 1, rect.top - 3, 2, rect.height + 6),
        Paint()..color = sliderTheme.activeTrackColor ?? Colors.grey,
      );
    }
  }
}
