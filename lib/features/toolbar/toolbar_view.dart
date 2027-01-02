import 'package:flutter/material.dart';
import 'toolbar_registry.dart';
import '../../app/theme/colors.dart';
import '../../shared/icons/icons.dart';

/// Radius of the two TOP corners of the toolbar and of the option sheet that replaces it
/// (slightly rounded). Change it here and both follow.
const double kToolbarTopRadius = 12;

/// Rounded top corners + a hairline lift instead of a top border (Flutter cannot combine a
/// one-sided border with a border radius).
BoxDecoration toolbarDecoration(ColorScheme cs, Color color) => BoxDecoration(
      color: color,
      borderRadius: const BorderRadius.vertical(top: Radius.circular(kToolbarTopRadius)),
      boxShadow: [BoxShadow(color: cs.shadow.withOpacity(0.12), blurRadius: 3, offset: const Offset(0, -1))],
    );

/// The toolbar is a floating card: this gap is left free on its left and right.
const double kToolbarSideGap = 10;

/// Radius of all FOUR corners of the toolbar card.
const double kToolbarRadius = 16;

/// Floating toolbar card: all four corners rounded, a light professional tint, a fine border
/// and a very soft shadow.
BoxDecoration toolbarCardDecoration(BuildContext context) {
  final cs = Theme.of(context).colorScheme;
  final b = Theme.of(context).brightness;
  return BoxDecoration(
    color: AppColors.toolbarFor(b),
    borderRadius: BorderRadius.circular(kToolbarRadius),
    border: Border.all(color: AppColors.toolbarBorderFor(b), width: 0.8),
    boxShadow: [BoxShadow(color: cs.shadow.withOpacity(0.07), blurRadius: 6, offset: const Offset(0, 1))],
  );
}

/// Remembers the scroll offset of every toolbar by id, for the whole app run.
///
/// A toolbar is taken off the screen while one of its options is open (the
/// option's sheet replaces it). Without this memory the toolbar would come back
/// scrolled to the very start. [offsets] outlives the widgets on purpose.
class ToolbarScrollMemory {
  ToolbarScrollMemory._();
  static final Map<String, double> offsets = {};

  static final ValueNotifier<int> _resets = ValueNotifier<int>(0);
  static final Set<String> _pending = {};

  /// A NEW layer was added: only that layer type's toolbar (bottom bar and
  /// side dock) jumps back to its first option. Every other toolbar keeps its
  /// position and order.
  /// The user moved to another navigation tab (Filter, Text, Elements,
  /// Background, Brush): that tab's toolbar starts from its first option.
  /// Opening a tool inside the same tab does NOT call this, so the position
  /// is kept there.
  static void resetForTab(String tabName) {
    for (final k in ['tab-$tabName', 'dock-tools-tab-$tabName']) {
      offsets[k] = 0;
      _pending.add(k);
    }
    _resets.value++;
    _pending.clear();
  }

  /// The selected layer changed (another layer tapped, or the selection was
  /// cleared and made again): every layer toolbar starts from its first option.
  /// Opening a tool of the SAME layer does not call this.
  static void resetForLayerChange() {
    for (final k in offsets.keys.toList()) {
      if (k.startsWith('el-') || k.startsWith('dock-tools-el-')) {
        offsets[k] = 0;
        _pending.add(k);
      }
    }
    _resets.value++;
    _pending.clear();
  }

  static void resetForNewLayer(String scrollKey) {
    for (final k in [scrollKey, 'dock-tools-$scrollKey']) {
      offsets[k] = 0;
      _pending.add(k);
    }
    _resets.value++;
    _pending.clear();
  }
}

/// A scrollable that restores (and keeps saving) its scroll position under
/// [scrollKey]; see [ToolbarScrollMemory]. [builder] gets the controller to use.
class RememberedScroll extends StatefulWidget {
  const RememberedScroll({super.key, required this.scrollKey, required this.builder});

  /// null = no memory (always starts at the beginning).
  final String? scrollKey;
  final Widget Function(ScrollController controller) builder;

  @override
  State<RememberedScroll> createState() => _RememberedScrollState();
}

class _RememberedScrollState extends State<RememberedScroll> {
  late final ScrollController _c;

  @override
  void initState() {
    super.initState();
    final k = widget.scrollKey;
    _c = ScrollController(initialScrollOffset: k == null ? 0 : (ToolbarScrollMemory.offsets[k] ?? 0));
    _c.addListener(_save);
    ToolbarScrollMemory._resets.addListener(_onReset);
  }

  void _onReset() {
    final k = widget.scrollKey;
    if (k == null || !ToolbarScrollMemory._pending.contains(k)) return;
    if (_c.hasClients) _c.jumpTo(0);
  }

  void _save() {
    final k = widget.scrollKey;
    if (k != null && _c.hasClients) ToolbarScrollMemory.offsets[k] = _c.offset;
  }

  @override
  void dispose() {
    ToolbarScrollMemory._resets.removeListener(_onReset);
    _c.removeListener(_save);
    _c.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => widget.builder(_c);
}

/// Horizontal toolbar. Items share the width when they fit, otherwise it scrolls.
class ToolBarView extends StatelessWidget {
  const ToolBarView({
    super.key,
    required this.items,
    required this.onTap,
    this.activeId,
    this.isReady,
    this.isOn,
    this.isEnabled,
    this.onDoubleTap,
    this.scrollKey,
  });

  /// Id under which the scroll position is remembered (e.g. 'tab-text').
  final String? scrollKey;

  final List<ToolSpec> items;
  final ValueChanged<ToolSpec> onTap;
  final String? activeId;

  /// false = the item is a placeholder (slightly faded).
  final bool Function(ToolSpec)? isReady;

  /// Toggle state (for example Lock is on).
  final bool Function(ToolSpec)? isOn;
  final bool Function(ToolSpec)? isEnabled;

  /// Optional double-tap handler (e.g. Transparent cycles its canvas preview).
  final ValueChanged<ToolSpec>? onDoubleTap;

  static const double height = 82;

  /// Smallest width of a tool cell; longer labels get a wider cell so the
  /// name always stays on ONE line.
  static const double itemWidth = 76;

  /// Width of one cell: the label's real width (measured) + side padding.
  static double widthFor(BuildContext context, ToolSpec s) {
    final tp = TextPainter(
      text: TextSpan(text: s.label, style: ToolItemTile.labelStyle(context)),
      maxLines: 1,
      textDirection: TextDirection.ltr,
      textScaler: MediaQuery.textScalerOf(context),
    )..layout();
    final w = tp.width + 20;
    return w < itemWidth ? itemWidth : w.ceilToDouble();
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    // Outer box keeps the total [height] (the canvas above never moves); the card inside leaves
    // a little room on the left, right, top and bottom.
    return SizedBox(
      height: height,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(kToolbarSideGap, 4, kToolbarSideGap, 4),
        child: Container(
      clipBehavior: Clip.antiAlias,
      decoration: toolbarCardDecoration(context),
      child: LayoutBuilder(
        builder: (context, cons) {
          Widget item(ToolSpec s) => ToolItemTile(
                spec: s,
                active: s.id == activeId || (isOn?.call(s) ?? false),
                ready: isReady?.call(s) ?? true,
                enabled: isEnabled?.call(s) ?? true,
                onTap: () => onTap(s),
                onDoubleTap: onDoubleTap != null && s.id == 'transparent' ? () => onDoubleTap!(s) : null,
              );
          Widget sep() => Padding(
                padding: const EdgeInsets.symmetric(vertical: 18),
                child: VerticalDivider(width: 9, thickness: 0.8, color: cs.outlineVariant),
              );

          final widths = [for (final s in items) widthFor(context, s)];
          final total = widths.fold<double>(0, (a, b) => a + b);
          final fits = total <= cons.maxWidth;
          if (fits) {
            if (items.length < 3) {
              return Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  for (var i = 0; i < items.length; i++) SizedBox(width: widths[i] + 8, child: item(items[i])),
                ],
              );
            }
            // Spare room is shared in proportion, so every cell keeps at least
            // its measured width.
            return Row(
              children: [
                for (var i = 0; i < items.length; i++) Expanded(flex: widths[i].round(), child: item(items[i])),
              ],
            );
          }
          return RememberedScroll(
            scrollKey: scrollKey,
            builder: (controller) => ListView(
              controller: controller,
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 6),
              children: [
                for (var i = 0; i < items.length; i++) ...[
                  SizedBox(width: widths[i] + 6, child: item(items[i])),
                  if (items[i].sepAfter) sep(),
                ],
              ],
            ),
          );
        },
      ),
        ),
      ),
    );
  }
}

class ToolItemTile extends StatelessWidget {
  const ToolItemTile({
    super.key,
    required this.spec,
    required this.active,
    required this.ready,
    required this.enabled,
    required this.onTap,
    this.onDoubleTap,
    this.compact = false,
    this.showLabel = true,
  });
  final ToolSpec spec;

  /// false = icon only (the name is kept as a long-press tooltip).
  final bool showLabel;
  final bool active, ready, enabled;

  /// Smaller icon / label / padding (large-screen side dock).
  final bool compact;
  final VoidCallback onTap;
  final VoidCallback? onDoubleTap;

  /// Label style shared with the width measurement above: Light weight, icon colour. The size
  /// (11.5) does not depend on the icon size.
  static TextStyle labelStyle(BuildContext context, {Color? color}) =>
      iconLabelStyle(context, fontSize: 11.5, height: 1.15, color: color);

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    // The name has the icon colour (#5F5F5F light / #FFFFFF dark); the active tool is shown by
    // the pill behind its icon, not by a different text colour.
    var fg = iconLabelColor(context);
    if (!ready) fg = fg.withOpacity(0.55);
    if (!enabled) fg = fg.withOpacity(0.28);
    if (!showLabel) {
      return Tooltip(
        message: spec.label,
        child: InkWell(
          borderRadius: BorderRadius.circular(12),
          onTap: enabled ? onTap : null,
          onDoubleTap: enabled ? onDoubleTap : null,
          child: Center(
            child: Opacity(
              opacity: !enabled ? 0.35 : (ready ? 1 : 0.6),
              child: AnimatedContainer(
                duration: const Duration(milliseconds: 160),
                width: 52,
                height: kIconDefaultSize,
                decoration: BoxDecoration(
                  color: active ? cs.primaryContainer : Colors.transparent,
                  borderRadius: BorderRadius.circular(19),
                ),
                child: AppIcon(spec.icon),
              ),
            ),
          ),
        ),
      );
    }
    return InkWell(
      borderRadius: BorderRadius.circular(12),
      onTap: enabled ? onTap : null,
      onDoubleTap: enabled ? onDoubleTap : null,
      child: Padding(
        padding: compact ? const EdgeInsets.fromLTRB(2, 4, 2, 2) : const EdgeInsets.fromLTRB(4, 7, 4, 4),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.start,
          children: [
            AnimatedContainer(
              duration: const Duration(milliseconds: 160),
              width: compact ? 44 : 58,
              height: compact ? 30 : kIconDefaultSize,
              decoration: BoxDecoration(
                color: active ? cs.primaryContainer : Colors.transparent,
                borderRadius: BorderRadius.circular(compact ? 15 : 19),
              ),
              child: AppIcon(spec.icon),
            ),
            SizedBox(height: compact ? 2 : 3),
            // One line only; FittedBox shrinks the text (never wraps) if a
            // cell is ever narrower than its label.
            FittedBox(
              fit: BoxFit.scaleDown,
              child: Text(
                spec.label,
                maxLines: 1,
                softWrap: false,
                textAlign: TextAlign.center,
                style: ToolItemTile.labelStyle(context, color: fg).copyWith(fontSize: compact ? 10 : null),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
