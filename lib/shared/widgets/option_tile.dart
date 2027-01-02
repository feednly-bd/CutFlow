import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../shared/icons/icons.dart';

/// Horizontal scrolling row of chips (fonts, blend modes, ratios, ...).
class OptionChipRow extends StatelessWidget {
  const OptionChipRow({super.key, required this.chips});
  final List<Widget> chips;

  @override
  Widget build(BuildContext context) => SizedBox(
        height: 44,
        child: ListView(scrollDirection: Axis.horizontal, children: chips),
      );
}

/// Icon button that highlights when [on] and records Undo around [onTap].
class OptionToggle extends StatelessWidget {
  const OptionToggle({super.key, required this.host, required this.icon, required this.on, required this.onTap});
  final EditorHost host;
  final AppIconData icon;
  final bool on;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => IconButton(
        style: IconButton.styleFrom(
          backgroundColor: on ? Theme.of(context).colorScheme.primaryContainer : null,
        ),
        icon: AppIcon(icon),
        onPressed: () {
          host.checkpoint();
          onTap();
          host.changed();
        },
      );
}

/// Centred explanatory text inside a panel.
class OptionHint extends StatelessWidget {
  const OptionHint(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 20),
        child: Center(
          child: Text(
            text,
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: 13, color: Theme.of(context).colorScheme.onSurfaceVariant),
          ),
        ),
      );
}

/// Body shown for tools that are not implemented yet.
class ComingSoonBody extends StatelessWidget {
  const ComingSoonBody({super.key, required this.icon});
  final AppIconData icon;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return SizedBox(
      height: 92,
      width: double.infinity,
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          AppIcon(icon),
          const SizedBox(height: 6),
          Text('Coming soon', style: TextStyle(fontSize: 12, color: cs.onSurfaceVariant)),
        ],
      ),
    );
  }
}
