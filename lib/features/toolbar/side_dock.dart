import 'package:flutter/material.dart';
import 'toolbar_registry.dart';
import 'toolbar_view.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/panel_actions.dart';

/// ---------------------------------------------------------------------------
/// Large-screen (PC mode) layout.
///
///   ┌── nav ──┬── tools ──┬──────────────── canvas ────────────────┐
///   │ 1 column│ 2 columns │ (locked: never moves or resizes)        │
///   └─────────┴───────────┴─────────────────────────────────────────┘
///
///  * Navigation Bar : far left, top -> bottom in order.
///  * Toolbar        : just right of it, two columns, top -> bottom in order.
///  * Canvas         : the right-hand side.
///  * Tapping a tool : the whole dock (Navigation Bar + Toolbar) is replaced,
///    in the same place and the same size, by that option ([SideDockSheet]).
///
/// The dock has ONE fixed width ([SideDockMetrics.of]), so the canvas area next
/// to it never changes while tools / options / bars come and go.
/// ---------------------------------------------------------------------------

/// Screens at least this wide use the side dock.
const double kWideLayoutMinWidth = 840;

bool isWideLayout(BuildContext context) =>
    MediaQuery.of(context).size.width >= kWideLayoutMinWidth;

class SideDockMetrics {
  const SideDockMetrics._(this.nav, this.tools);

  /// Width of the Navigation Bar column.
  final double nav;

  /// Width of the Toolbar area (two equal columns).
  final double tools;

  double get total => nav + tools;
  double get toolColumn => tools / 2;

  /// Row height shared by Navigation items and tool items (so they line up).
  static const double rowHeight = 56;

  /// Space above the first row.
  static const double topGap = 10;

  static SideDockMetrics of(BuildContext context) {
    final w = MediaQuery.of(context).size.width;
    final nav = (w * 0.07).clamp(68.0, 84.0).toDouble();
    final tools = (w * 0.16).clamp(160.0, 210.0).toDouble();
    return SideDockMetrics._(nav, tools);
  }
}

/// Navigation Bar (far left) + Toolbar (right of it).
class SideDock extends StatelessWidget {
  const SideDock({
    super.key,
    required this.metrics,
    required this.items,
    required this.onTool,
    required this.navCurrent,
    required this.onNav,
    this.activeId,
    this.isReady,
    this.isOn,
    this.isEnabled,
    this.onDoubleTap,
    this.scrollKey,
  });

  /// Id under which the tools column's scroll position is remembered.
  final String? scrollKey;

  final SideDockMetrics metrics;
  final List<ToolSpec> items;
  final ValueChanged<ToolSpec> onTool;

  /// null = no tab highlighted (an element's toolbar is shown).
  final NavTab? navCurrent;
  final ValueChanged<NavTab> onNav;
  final String? activeId;
  final bool Function(ToolSpec)? isReady;
  final bool Function(ToolSpec)? isOn;
  final bool Function(ToolSpec)? isEnabled;

  /// Optional double-tap handler (Transparent cycles its canvas preview).
  final ValueChanged<ToolSpec>? onDoubleTap;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Container(
      decoration: BoxDecoration(
        color: cs.surfaceContainerLow,
        border: Border(right: BorderSide(color: cs.outlineVariant, width: 0.8)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Container(
            width: metrics.nav,
            decoration: BoxDecoration(
              color: cs.surfaceContainerLow,
              border: Border(
                right: BorderSide(color: cs.outlineVariant, width: 0.8),
              ),
            ),
            child: _nav(context),
          ),
          SizedBox(width: metrics.tools, child: _tools(context)),
        ],
      ),
    );
  }

  /// Two columns, filled top -> bottom: the first half in the first column,
  /// the rest in the second.
  Widget _tools(BuildContext context) {
    final rows = (items.length + 1) ~/ 2;
    Widget tile(ToolSpec s) => SizedBox(
      height: SideDockMetrics.rowHeight,
      child: ToolItemTile(
        spec: s,
        active: s.id == activeId || (isOn?.call(s) ?? false),
        ready: isReady?.call(s) ?? true,
        enabled: isEnabled?.call(s) ?? true,
        compact: true,
        onTap: () => onTool(s),
        onDoubleTap: onDoubleTap != null && s.id == 'transparent'
            ? () => onDoubleTap!(s)
            : null,
      ),
    );
    Widget col(Iterable<ToolSpec> l) => SizedBox(
      width: metrics.toolColumn,
      child: Column(children: [for (final s in l) tile(s)]),
    );
    return RememberedScroll(
      scrollKey: scrollKey == null ? null : 'dock-tools-$scrollKey',
      builder: (controller) => SingleChildScrollView(
        controller: controller,
        padding: const EdgeInsets.only(top: SideDockMetrics.topGap, bottom: 12),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [col(items.take(rows)), col(items.skip(rows))],
        ),
      ),
    );
  }

  Widget _nav(BuildContext context) {
    return RememberedScroll(
      scrollKey: 'dock-nav',
      builder: (controller) => SingleChildScrollView(
        controller: controller,
        padding: const EdgeInsets.only(top: SideDockMetrics.topGap, bottom: 12),
        child: Column(
          children: [
            for (final n in kNavTabs)
              SizedBox(
                height: SideDockMetrics.rowHeight,
                child: _DockNavItem(
                  spec: n,
                  active: n.tab == navCurrent,
                  onTap: () => onNav(n.tab),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class _DockNavItem extends StatelessWidget {
  const _DockNavItem({
    required this.spec,
    required this.active,
    required this.onTap,
  });
  final NavSpec spec;
  final bool active;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final fg = iconLabelColor(context);
    return InkWell(
      onTap: onTap,
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          AnimatedContainer(
            duration: const Duration(milliseconds: 180),
            width: 46,
            height: 30,
            decoration: BoxDecoration(
              color: active ? cs.primaryContainer : Colors.transparent,
              borderRadius: BorderRadius.circular(10),
            ),
            child: AppIcon(spec.icon),
          ),
          const SizedBox(height: 2),
          Text(
            spec.label,
            maxLines: 1,
            softWrap: false,
            overflow: TextOverflow.visible,
            style: iconLabelStyle(
              context,
              fontSize: 10,
              height: 1.1,
              color: fg,
            ),
          ),
        ],
      ),
    );
  }
}

/// Shown INSTEAD of the whole dock (Toolbar + Navigation Bar) while an option
/// is open: the same place, the same size. Title, Close / Done, then the
/// option's controls (scrollable).
///
/// [bare] panels (Position, Colour ...) bring their own ✓ / ✕ or Close / Done,
/// so they get no header.
class SideDockSheet extends StatelessWidget {
  const SideDockSheet({
    super.key,
    required this.spec,
    required this.body,
    required this.onClose,
    required this.onDone,
    this.bare = false,
    this.doneLabel = 'Done',
    this.scrollBody = true,
  });

  final ToolSpec spec;
  final Widget body;
  final bool bare;

  /// Text of the Done button (see DynamicBarSheet.doneLabel).
  final String doneLabel;

  /// false = the panel keeps its own header fixed and scrolls only its
  /// controls (Position / Relative Position), so Close / Done never move.
  final bool scrollBody;
  final VoidCallback onClose, onDone;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Container(
      decoration: BoxDecoration(
        color: cs.surfaceContainerHighest,
        border: Border(right: BorderSide(color: cs.outlineVariant, width: 0.8)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (!bare) ...[
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 10, 12, 6),
              child: Row(
                children: [
                  AppIcon(spec.icon),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      spec.label,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: iconLabelStyle(context, fontSize: 13),
                    ),
                  ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 0, 12, 8),
              child: Row(
                children: [
                  Expanded(
                    child: OutlinedButton.icon(
                      style: OutlinedButton.styleFrom(
                        visualDensity: VisualDensity.compact,
                        minimumSize: const Size(0, kPanelButtonHeight),
                        padding: const EdgeInsets.symmetric(horizontal: 6),
                        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                        textStyle: const TextStyle(
                          fontSize: kPanelButtonFontSize,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      onPressed: onClose,
                      icon: const AppIcon(
                        AppIcons.close,
                        size: kPanelButtonIconSize,
                      ),
                      label: const Text('Close'),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: FilledButton.icon(
                      style: FilledButton.styleFrom(
                        visualDensity: VisualDensity.compact,
                        minimumSize: const Size(0, kPanelButtonHeight),
                        padding: const EdgeInsets.symmetric(horizontal: 6),
                        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                        textStyle: const TextStyle(
                          fontSize: kPanelButtonFontSize,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      onPressed: onDone,
                      icon: const PanelDoneIcon(),
                      label: Text(doneLabel),
                    ),
                  ),
                ],
              ),
            ),
            Divider(height: 1, thickness: 0.6, color: cs.outlineVariant),
          ],
          Expanded(
            child: scrollBody
                ? SingleChildScrollView(
                    padding: EdgeInsets.fromLTRB(
                      bare ? 0 : 12,
                      bare ? 0 : 6,
                      bare ? 0 : 12,
                      bare ? 0 : 12,
                    ),
                    child: body,
                  )
                : body,
          ),
        ],
      ),
    );
  }
}
