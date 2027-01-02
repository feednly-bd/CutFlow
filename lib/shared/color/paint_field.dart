import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/gradient_model.dart';
import '../../core/services/render_service.dart';
import '../../core/services/preset_store.dart';
import '../../core/utils/preset_library.dart';
import '../../features/toolbar/side_dock.dart' show isWideLayout;
import '../widgets/panel_actions.dart';
import 'paint_sheet.dart';
import 'paint_slot.dart';
import 'paint_thumb.dart';
import 'paint_value.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// The Color option panel: a `color | Gradient` switch, Close / Done, and ONE
/// row of ready colours (or gradients) with an Edit button at its end. Tapping a
/// swatch applies it at once; Edit opens the full Color / Gradient editor.
///
/// [standalone] (default) = the panel has no other content: it draws its own
/// Close / Done and the editor host shows no header. Set it to false when the
/// field sits inside a bigger panel (sliders, preview...): then only the
/// switch + swatches + Edit are drawn.
class PaintField extends StatefulWidget {
  const PaintField({
    super.key,
    required this.host,
    required this.value,
    required this.apply,
    required this.restore,
    this.aspect = 1,
    this.allowNone = false,
    this.showPresets = false,
    this.allowGradient = true,
    this.startInGradient = false,
    this.photoLabel,
    this.standalone = false,
    this.footer,
    this.above = const [],
    this.below = const [],
  });

  final EditorHost host;
  final PaintValue value;

  /// Writes a value into the model (no Undo, no notify).
  final void Function(PaintValue) apply;

  /// Puts the model back exactly as it was when the editor opened.
  final VoidCallback restore;
  final double aspect;
  final bool allowNone;
  final bool showPresets;

  /// False for properties that can only draw a solid colour (e.g. the image
  /// outline): the Gradient switch is hidden but everything else is identical.
  final bool allowGradient;
  final bool startInGradient;

  /// Description of a photo paint (kept for compatibility).
  final String? photoLabel;

  /// The panel's only content: draws its own Close / Done.
  final bool standalone;

  /// Small hint line under the swatches (standalone panels only).
  final String? footer;

  /// Other controls of the same option, under the fixed header.
  final List<Widget> above, below;

  /// Field bound to one paint slot of [element] (fill, stroke, text colour...).
  static PaintField forElement({
    Key? key,
    required EditorHost host,
    required EditorElement element,
    required PaintSlot slot,
    bool allowNone = false,
    bool startInGradient = false,
    bool standalone = true,
    String? footer,
    List<Widget> above = const [],
    List<Widget> below = const [],
  }) {
    final origSolid = slot.solidOf(element);
    final origGrad = element.gradients[slot.key]?.copy();
    final size = elementSize(element);
    return PaintField(
      key: key,
      host: host,
      value: slot.read(element),
      aspect: size.height <= 0 ? 1 : size.width / size.height,
      allowNone: allowNone,
      startInGradient: startInGradient,
      standalone: standalone,
      footer: footer,
      above: above,
      below: below,
      apply: (v) => slot.write(element, v),
      restore: () {
        slot.setSolid(element, origSolid);
        if (origGrad == null) {
          element.gradients.remove(slot.key);
        } else {
          element.gradients[slot.key] = origGrad.copy();
        }
      },
    );
  }

  /// Opens this field's popup editor directly, without showing the panel.
  Future<void> openEditor(BuildContext context, {bool? gradient}) => editPaint(
        context,
        host,
        initial: value,
        apply: apply,
        restore: restore,
        aspect: aspect,
        allowNone: allowNone,
        showPresets: showPresets,
        allowGradient: allowGradient,
        startInGradient: gradient ?? startInGradient,
      );

  @override
  State<PaintField> createState() => _PaintFieldState();
}

class _PaintFieldState extends State<PaintField> {
  late bool _gradMode;

  @override
  void initState() {
    super.initState();
    _gradMode = widget.allowGradient &&
        (widget.value.gradient != null || widget.startInGradient);
    PresetStore.instance.ensureLoaded();
  }

  void _pick(PaintValue v) {
    widget.host.checkpoint();
    widget.apply(v);
    widget.host.changed();
  }

  void _edit() => widget.openEditor(context, gradient: _gradMode);

  List<Widget> _swatches(BuildContext context) {
    final v = widget.value;
    final store = PresetStore.instance;
    final out = <Widget>[];
    Widget tile(Widget thumb, VoidCallback tap) => Padding(
          padding: const EdgeInsets.only(right: 15),
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: tap,
            child: thumb,
          ),
        );
    if (_gradMode) {
      final seen = <GradientSpec>[];
      void add(GradientSpec g) {
        if (seen.any((x) => x.sameAs(g))) return;
        seen.add(g);
        out.add(
          tile(
            PaintThumb(
              gradient: g,
              size: 52,
              circle: true,
              selected: v.gradient != null && v.gradient!.sameAs(g),
            ),
            () => _pick(PaintValue.gradient(g.copy())),
          ),
        );
      }

      // Same as colours: the customised gradients (max 10) come FIRST, newest
      // at the very start, then the default gradients at the end.
      store.customGradients.reversed.forEach(add);
      for (final s in store.saved.where((s) => s.isGradient)) {
        add(s.gradient!);
      }
      store.recentGradients.forEach(add);
      kQuickGradients.forEach(add);
      for (final p in kGradientPresets) {
        add(p.spec);
      }
    } else {
      if (widget.allowNone) {
        out.add(
          tile(
            PaintThumb(
              none: true,
              size: 52,
              circle: true,
              selected:
                  v.gradient == null && v.photo == null && (v.solid ?? 0) == 0,
            ),
            () => _pick(const PaintValue.solid(0)),
          ),
        );
      }
      final seen = <int>{};
      void add(int c) {
        if (!seen.add(c)) return;
        out.add(
          tile(
            PaintThumb(
              solid: c,
              size: 52,
              circle: true,
              selected: v.gradient == null && v.photo == null && v.solid == c,
            ),
            () => _pick(PaintValue.solid(c)),
          ),
        );
      }

      // The customised colours (max 10) come FIRST, newest at the very start,
      // then the 20 default colours on the same line.
      store.customColors.reversed.forEach(add);
      kDefaultColors.forEach(add);
    }
    return out;
  }

  @override
  Widget build(BuildContext context) {
    final actions = widget.standalone ? PanelActions.maybeOf(context) : null;
    final showHeader = widget.allowGradient || actions != null;

    final actionButtons = actions == null
        ? null
        : PanelActionButtons(
            onClose: () {
              // Close: nothing of this option stays.
              widget.restore();
              widget.host.changed();
              actions.onClose();
            },
            onDone: actions.onDone,
          );

    // Mobile: Color | Gradient, Close, Done ALWAYS on ONE line (the whole row
    // scales down a little on very narrow phones instead of wrapping).
    // Large screens (narrow side panel): may use two lines (Wrap).
    final header = SizedBox(
      width: double.infinity,
      child: isWideLayout(context)
          ? Wrap(
              alignment: widget.allowGradient
                  ? WrapAlignment.spaceBetween
                  : WrapAlignment.end,
              crossAxisAlignment: WrapCrossAlignment.center,
              runSpacing: 6,
              children: [
                if (widget.allowGradient)
                  _ModeSwitch(
                    gradient: _gradMode,
                    onChanged: (g) => setState(() => _gradMode = g),
                  ),
                if (actionButtons != null) actionButtons,
              ],
            )
          : FittedBox(
              fit: BoxFit.scaleDown,
              alignment: Alignment.centerLeft,
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (widget.allowGradient) ...[
                    _ModeSwitch(
                      gradient: _gradMode,
                      onChanged: (g) => setState(() => _gradMode = g),
                    ),
                    const SizedBox(width: 10),
                  ],
                  if (actionButtons != null) actionButtons,
                ],
              ),
            ),
    );

    final swatches = SizedBox(
      height: 66,
      child: Row(
        children: [
          Expanded(
            child: AnimatedBuilder(
              animation: PresetStore.instance,
              builder: (context, _) => ListView(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(vertical: 7),
                children: _swatches(context),
              ),
            ),
          ),
          const SizedBox(width: 6),
          // Rainbow circle with an edit pencil (reference design).
          Semantics(
            button: true,
            label: 'Edit colour',
            child: InkWell(
              customBorder: const CircleBorder(),
              onTap: _edit,
              child: Container(
                width: 52,
                height: 52,
                decoration: const BoxDecoration(
                  shape: BoxShape.circle,
                  gradient: SweepGradient(colors: AppColors.rainbowRing),
                ),
                child: const Center(
                  child: AppIcon(
                    AppIcons.edit,
                    size: 30,
                    color: AppColors.black,
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );

    final content = <Widget>[...widget.above, swatches, ...widget.below];
    Widget column(List<Widget> children) => Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: children,
        );
    if (!widget.standalone) {
      return column([
        if (showHeader) ...[header, const SizedBox(height: 4)],
        ...content,
      ]);
    }
    return LayoutBuilder(
      builder: (context, box) {
        final top = Padding(
          padding: const EdgeInsets.fromLTRB(12, 8, 12, 8),
          child: header,
        );
        final rest = Padding(
          padding: const EdgeInsets.fromLTRB(14, 0, 14, 14),
          child: column(content),
        );
        // Bounded height: the bar stays put, only the controls scroll.
        if (!box.hasBoundedHeight) return column([if (showHeader) top, rest]);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (showHeader) top,
            Expanded(
              child: SingleChildScrollView(
                padding: EdgeInsets.only(
                    bottom: MediaQuery.of(context).padding.bottom),
                child: rest,
              ),
            ),
          ],
        );
      },
    );
  }
}

/// `color | Gradient` pill: the selected half is filled, the other outlined.
class _ModeSwitch extends StatelessWidget {
  const _ModeSwitch({required this.gradient, required this.onChanged});
  final bool gradient;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) {
    Widget half(String label, bool isGradient) {
      final on = gradient == isGradient;
      return Expanded(
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () => onChanged(isGradient),
          child: Container(
            alignment: Alignment.center,
            color: on
                ? AppPalette.of(context).primaryButton
                : AppPalette.of(context).cardBackground,
            child: Text(
              label,
              style: TextStyle(
                fontSize: kPanelButtonFontSize,
                fontWeight: FontWeight.w600,
                color: on
                    ? AppPalette.of(context).buttonText
                    : AppPalette.of(context).primaryButton,
              ),
            ),
          ),
        ),
      );
    }

    // Border drawn OVER the halves, so each half is exactly one panel
    // button (100 x 44), the same size as Close and Done beside it.
    return SizedBox(
      width: kPanelButtonWidth * 2,
      height: kPanelButtonHeight,
      child: Stack(
        children: [
          Positioned.fill(
            child: ClipRRect(
              borderRadius: BorderRadius.circular(8),
              child:
                  Row(children: [half('color', false), half('Gradient', true)]),
            ),
          ),
          Positioned.fill(
            child: IgnorePointer(
              child: DecoratedBox(
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(8),
                  border: Border.all(color: AppPalette.of(context).primaryButton, width: 1.8),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
