import 'package:flutter/material.dart';
import 'toolbar_registry.dart';
import '../../app/theme/colors.dart';
import '../../shared/icons/icons.dart';

/// Radius of the two TOP corners of the navigation bar.
const double kNavTopRadius = 18;

/// Permanent bottom Navigation Bar (5 equal parts).
class EditorBottomNav extends StatelessWidget {
  const EditorBottomNav(
      {super.key, required this.current, required this.onSelect});

  /// null = no tab highlighted (while an element toolbar is shown).
  final NavTab? current;
  final ValueChanged<NavTab> onSelect;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Container(
      // White in light mode (the icons are grey there). In dark mode the icons are white, so the
      // bar keeps a dark surface instead - white icons on white would vanish.
      decoration: BoxDecoration(
        color: AppPalette.of(context).toolbarBackground,
        borderRadius:
            const BorderRadius.vertical(top: Radius.circular(kNavTopRadius)),
        boxShadow: [
          BoxShadow(
              color: cs.shadow.withOpacity(0.10),
              blurRadius: 8,
              offset: const Offset(0, -2))
        ],
      ),
      child: SafeArea(
        top: false,
        child: SizedBox(
          height: 66,
          child: Row(
            children: [
              for (final n in kNavTabs)
                Expanded(
                  child: _NavItem(
                    spec: n,
                    active: n.tab == current,
                    onTap: () => onSelect(n.tab),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _NavItem extends StatelessWidget {
  const _NavItem(
      {required this.spec, required this.active, required this.onTap});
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
            width: 62,
            height: kIconDefaultSize,
            decoration: BoxDecoration(
              color: active ? cs.primaryContainer : Colors.transparent,
              borderRadius: BorderRadius.circular(10),
            ),
            child: AppIcon(spec.icon),
          ),
          const SizedBox(height: 3),
          Text(
            spec.label,
            maxLines: 1,
            softWrap: false,
            overflow: TextOverflow.visible,
            style:
                iconLabelStyle(context, fontSize: 11.5, height: 1.1, color: fg),
          ),
        ],
      ),
    );
  }
}
