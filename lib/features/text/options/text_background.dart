import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/render_service.dart' show elementSize;
import '../../../shared/color/paint_field.dart';
import '../../../shared/color/paint_slot.dart';
import '../../../shared/widgets/app_slider.dart';
import '../../../shared/widgets/property_slider.dart';
import '../../../shared/color/paint_value.dart';
import '../../../shared/icons/icons.dart';
import '../text_bg_runs.dart';
import '../text_bg_styles.dart';
import '../text_selection.dart';

/// Text Background: colour, style, corner radius and box size.
///
/// * Letters picked on the canvas (long press) while this option is open: the
///   background is added behind ONLY those letters. Other letters and the box
///   of the whole text are never touched.
/// * Nothing picked: the option works on the box of the whole text, as before.
///
/// The panel has two pages: "Background Color" and "Background Style". Tapping
/// a style selects it at once and returns to "Background Color", so the colour
/// of the chosen style can be changed straight away.
class TextBackground extends PropertyDefinition {
  const TextBackground();

  @override
  String get toolId => 'background';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      _TextBackgroundPanel(key: ValueKey('text-bg-${element.id}'), host: host, element: element);
}

class _TextBackgroundPanel extends StatefulWidget {
  const _TextBackgroundPanel({super.key, required this.host, required this.element});

  final EditorHost host;
  final EditorElement element;

  @override
  State<_TextBackgroundPanel> createState() => _TextBackgroundPanelState();
}

class _TextBackgroundPanelState extends State<_TextBackgroundPanel> {
  bool _styleTab = false;

  EditorHost get host => widget.host;
  EditorElement get element => widget.element;

  void _showColorTab() => setState(() => _styleTab = false);

  /// Picks style [id] for the picked letters (or the whole box) and goes back
  /// to the colour page.
  void _pickStyle(String id, TextRange? range) {
    host.checkpoint();
    if (range != null) {
      TextBgRuns.setRange(element, range.start, range.end, style: id);
    } else {
      if (id == kBgSolid) {
        element.ext.remove('bgStyle');
      } else {
        element.ext['bgStyle'] = id;
      }
      // A style needs a colour to be seen: give the box one when it has none.
      if (element.bgColor == 0 && !element.gradients.containsKey('bg')) {
        element.bgColor = kDefaultTextBgColor;
      }
    }
    host.changed();
    _showColorTab();
  }

  @override
  Widget build(BuildContext context) {
    final range = TextLetterSelection.instance.rangeFor(element);
    final cs = Theme.of(context).colorScheme;

    final current = range != null
        ? TextBgRuns.uniform(element, range.start, range.end)
        : (
            color: (element.bgColor != 0 || element.gradients.containsKey('bg')) ? element.bgColor : 0,
            style: (element.bgColor != 0 || element.gradients.containsKey('bg'))
                ? (isTextBgStyle(element.ext['bgStyle']) ? element.ext['bgStyle'] as String : kBgSolid)
                : null,
          );

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        _TabSwitch(styleTab: _styleTab, onChanged: (v) => setState(() => _styleTab = v)),
        const SizedBox(height: 6),
        if (_styleTab)
          _StylePicker(
            selected: current.style,
            color: current.color == 0 ? kDefaultTextBgColor : current.color,
            onPick: (id) => _pickStyle(id, range),
          )
        else if (range != null)
          _letterColor(range)
        else
          ..._wholeBox(),
      ],
    );
  }

  /// Colour of the background behind the picked letters only.
  Widget _letterColor(TextRange range) {
    final orig = TextBgRuns.snapshot(element);
    final now = TextBgRuns.uniform(element, range.start, range.end);
    return PaintField(
      key: ValueKey('text-bg-letters-${element.id}-${range.start}-${range.end}'),
      host: host,
      value: PaintValue.solid(now.color),
      allowNone: true,
      allowGradient: false,
      standalone: true,
      apply: (v) {
        final c = v.solid;
        if (c == null) return;
        TextBgRuns.setRange(element, range.start, range.end, color: c); // 0 = no background
      },
      restore: () => TextBgRuns.restore(element, orig),
    );
  }

  /// The box of the whole text: colour, corner and the size of each side.
  List<Widget> _wholeBox() {
    final hasBg = element.bgColor != 0 || element.gradients.containsKey('bg');
    final size = elementSize(element);
    // How far a side may be pulled in: up to the opposite edge of the box.
    final w = math.max(2.0, element.w + element.padL + element.padR);
    final h = math.max(2.0, size.height + element.padT + element.padB);

    Widget side(String label, String key, double shrinkMax) => BgSizeSlider(
          host: host,
          label: label,
          grow: textBgGrow(element, key),
          shrinkMax: shrinkMax,
          onGrow: (g) => setTextBgGrow(element, key, g),
        );

    final anyChange = const ['l', 'r', 't', 'b'].any((k) => textBgGrow(element, k) != 0);
    return [
      PaintField.forElement(host: host, element: element, slot: PaintSlot.textBg, allowNone: true),
      if (hasBg) ...[
        PropertySlider(
          host: host,
          label: 'Corner',
          value: element.radius,
          min: 0,
          max: 100,
          onSet: (v) => element.radius = v,
          fmt: (v) => v.round().toString(),
        ),
        Align(
          alignment: Alignment.centerRight,
          child: TextButton.icon(
            onPressed: anyChange
                ? () {
                    host.checkpoint();
                    element.ext.remove('bgGrow');
                    host.changed();
                  }
                : null,
            icon: const AppIcon(AppIcons.reset),
            label: const Text('Reset size'),
          ),
        ),
        side('Left', 'l', w - 1),
        side('Right', 'r', w - 1),
        side('Top', 't', h - 1),
        side('Bottom', 'b', h - 1),
      ],
    ];
  }
}

/// `Background Color | Background Style` pill: the open page is filled.
class _TabSwitch extends StatelessWidget {
  const _TabSwitch({required this.styleTab, required this.onChanged});
  final bool styleTab;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    Widget half(String label, bool isStyle) {
      final on = styleTab == isStyle;
      return Expanded(
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () => onChanged(isStyle),
          child: Container(
            height: 36,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: on ? cs.primary : Colors.transparent,
              borderRadius: BorderRadius.circular(8),
            ),
            child: Text(
              label,
              style: TextStyle(fontSize: 14, fontWeight: FontWeight.w600, color: on ? cs.onPrimary : cs.onSurfaceVariant),
            ),
          ),
        ),
      );
    }

    return Padding(
      padding: const EdgeInsets.fromLTRB(12, 6, 12, 0),
      child: Container(
        decoration: BoxDecoration(
          border: Border.all(color: cs.outlineVariant),
          borderRadius: BorderRadius.circular(10),
        ),
        padding: const EdgeInsets.all(2),
        child: Row(children: [half('Background Color', false), half('Background Style', true)]),
      ),
    );
  }
}

/// The grid of background styles. Tapping one selects it.
class _StylePicker extends StatelessWidget {
  const _StylePicker({required this.selected, required this.color, required this.onPick});

  final String? selected;
  final int color;
  final void Function(String id) onPick;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12),
      child: Wrap(
        spacing: 10,
        runSpacing: 10,
        children: [
          for (final st in kTextBgStyles)
            GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: () => onPick(st.id),
              child: SizedBox(
                width: 92,
                child: Column(
                  children: [
                    Container(
                      width: 92,
                      height: 54,
                      decoration: BoxDecoration(
                        color: cs.surface,
                        borderRadius: BorderRadius.circular(10),
                        border: Border.all(
                          color: selected == st.id ? cs.primary : cs.outlineVariant,
                          width: selected == st.id ? 2.5 : 1,
                        ),
                      ),
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(8),
                        child: CustomPaint(painter: _StyleThumb(st.id, Color(color))),
                      ),
                    ),
                    const SizedBox(height: 3),
                    Text(
                      st.label,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 11,
                        fontWeight: selected == st.id ? FontWeight.w700 : FontWeight.w500,
                        color: selected == st.id ? cs.primary : cs.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// Small preview of one style: the style in [color] with "Aa" on top.
class _StyleThumb extends CustomPainter {
  const _StyleThumb(this.id, this.color);
  final String id;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Rect.fromLTWH(size.width * 0.14, size.height * 0.2, size.width * 0.72, size.height * 0.6);
    final paint = Paint()
      ..isAntiAlias = true
      ..color = color;
    paintTextBgStyle(canvas, id, rect, paint, seed: 7);
    final lum = color.computeLuminance();
    final tp = TextPainter(
      text: TextSpan(
        text: 'Aa',
        style: TextStyle(
          fontSize: size.height * 0.4,
          fontWeight: FontWeight.w700,
          color: id == 'neon' || id == 'watercolor' || id == 'underline' ? const Color(0xFF222222) : (lum > 0.5 ? const Color(0xFF111111) : const Color(0xFFFFFFFF)),
        ),
      ),
      textDirection: TextDirection.ltr,
    )..layout();
    tp.paint(canvas, Offset((size.width - tp.width) / 2, (size.height - tp.height) / 2));
  }

  @override
  bool shouldRepaint(_StyleThumb old) => old.id != id || old.color != color;
}

/// Size slider of ONE side of a text background box, with 0 in the middle.
///
/// * 0            = the plain box (text + padding)
/// * drag LEFT    = the side moves outwards: the box grows, up to
///                  [kMaxBgGrow] px - far past the canvas edge
/// * drag RIGHT   = the side moves inwards: the box shrinks, even into the
///                  text, up to [shrinkMax] px
///
/// The left half is curved (finer near 0, fast towards the end) so both small
/// and huge sizes are easy to reach; −/+ nudge by 1 px. There is no number
/// input: the size is set by the slider only.
class BgSizeSlider extends StatelessWidget {
  const BgSizeSlider({
    super.key,
    required this.host,
    required this.label,
    required this.grow,
    required this.shrinkMax,
    required this.onGrow,
  });

  final EditorHost host;
  final String label;

  /// Current growth in px (+ = bigger box, − = smaller).
  final double grow;
  final double shrinkMax;
  final void Function(double) onGrow;

  // slider value (px): − = bigger, + = smaller
  double get _v => -grow;

  double get _lo => -kMaxBgGrow;
  double get _hi => math.max(1.0, shrinkMax);

  double _toPos(double v) => v < 0 ? -math.sqrt((-v / kMaxBgGrow).clamp(0.0, 1.0)) : (v / _hi).clamp(0.0, 1.0);
  double _fromPos(double t) => t < 0 ? -kMaxBgGrow * t * t : _hi * t;

  void _set(double v) {
    onGrow((-v.clamp(_lo, _hi)).roundToDouble());
    host.changed();
  }

  void _nudge(double d) {
    final next = (_v + d).clamp(_lo, _hi).toDouble();
    if (next == _v) return;
    host.checkpoint();
    _set(next);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final v = _v;
    return Padding(
      padding: const EdgeInsets.only(bottom: 2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text.rich(TextSpan(
            style: TextStyle(fontSize: 14, color: cs.onSurfaceVariant),
            children: [
              TextSpan(text: '$label : '),
              TextSpan(text: v.round().toString(), style: TextStyle(color: cs.primary)),
            ],
          )),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // "−" moves the slider left = the box grows
              Padding(padding: const EdgeInsets.only(top: 3), child: StepIconButton(icon: AppIcons.minus, onTap: v > _lo ? () => _nudge(-1) : null)),
              Expanded(
                child: AppSlider(
                  value: _toPos(v),
                  min: -1,
                  max: 1,
                  minText: 'bigger',
                  maxText: 'smaller',
                  onChangeStart: host.checkpoint,
                  onChanged: (t) => _set(_fromPos(t)),
                ),
              ),
              Padding(padding: const EdgeInsets.only(top: 3), child: StepIconButton(icon: AppIcons.plus, onTap: v < _hi ? () => _nudge(1) : null)),
            ],
          ),
        ],
      ),
    );
  }
}
