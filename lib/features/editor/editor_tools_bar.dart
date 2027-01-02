import 'package:flutter/material.dart';
import '../../shared/icons/icons.dart';

/// One button of the [EditorToolsBar].
class EditorToolItem {
  const EditorToolItem({
    required this.icon,
    required this.label,
    required this.onTap,
    this.selected = false,
    this.sepAfter = false,
  });

  final AppIconData icon;
  final String label;

  /// null = disabled (shown dimmed).
  final VoidCallback? onTap;
  final bool selected;

  /// Shows a thin divider after this button.
  final bool sepAfter;
}

/// The one-line pop-up toolbar behind the top bar's "Tools" button. It is as
/// wide as its buttons and scrolls sideways on narrow screens.
class EditorToolsBar extends StatelessWidget {
  const EditorToolsBar({super.key, required this.items});
  final List<EditorToolItem> items;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Material(
      color: cs.surfaceContainerHighest,
      elevation: 6,
      borderRadius: BorderRadius.circular(12),
      clipBehavior: Clip.antiAlias,
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.all(3),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (final it in items) ...[
              Opacity(
                opacity: it.onTap == null ? 0.35 : 1,
                child: Material(
                  color: it.selected ? cs.primaryContainer : Colors.transparent,
                  borderRadius: BorderRadius.circular(10),
                  child: InkWell(
                    borderRadius: BorderRadius.circular(10),
                    onTap: it.onTap,
                    child: SizedBox(
                      width: 36,
                      height: 32,
                      child: Center(
                        child: AppIcon(it.icon, size: 22, semanticLabel: it.label),
                      ),
                    ),
                  ),
                ),
              ),
              if (it.sepAfter)
                Container(width: 1, height: 22, margin: const EdgeInsets.symmetric(horizontal: 4), color: cs.outlineVariant),
            ],
          ],
        ),
      ),
    );
  }
}
