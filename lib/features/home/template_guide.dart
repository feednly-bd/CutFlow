import 'package:flutter/material.dart';
import 'home_design.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Home page > Quick Tip: a short, general guide on how to use ready-made
/// templates and how to make (and share) your own.
///
/// [onBrowse] is offered as a second button ("Browse templates").
Future<void> showTemplateGuide(BuildContext context, {VoidCallback? onBrowse}) {
  return showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    isScrollControlled: true,
    backgroundColor: HomeColors.of(context).page,
    constraints: BoxConstraints(maxHeight: MediaQuery.of(context).size.height * 0.88),
    builder: (ctx) => _TemplateGuide(
      onBrowse: onBrowse == null
          ? null
          : () {
              Navigator.pop(ctx);
              onBrowse();
            },
      onClose: () => Navigator.pop(ctx),
    ),
  );
}

class _TemplateGuide extends StatelessWidget {
  const _TemplateGuide({required this.onClose, this.onBrowse});
  final VoidCallback onClose;
  final VoidCallback? onBrowse;

  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    return SafeArea(
      top: false,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(
            child: ListView(
              padding: const EdgeInsets.fromLTRB(20, 0, 20, 8),
              shrinkWrap: true,
              children: [
                Row(
                  children: [
                    Container(
                      width: 40,
                      height: 40,
                      decoration: BoxDecoration(color: hc.badge, shape: BoxShape.circle),
                      child: const AppIcon(AppIcons.lightbulb),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        'Templates: Quick Guide',
                        style: TextStyle(fontSize: 20, fontWeight: FontWeight.w800, color: hc.ink),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 6),
                Text(
                  'A template is a saved project you can start new projects from.',
                  style: TextStyle(fontSize: 14, height: 1.35, color: hc.muted),
                ),
                const _Section(title: 'Use a template', steps: [
                  'Tap Template on the home page.',
                  'Tap a template. A new project opens with the same canvas size, background and every layer, picture and setting of that design.',
                  'Edit it with the normal tools. The original template is never changed.',
                ]),
                const _Section(title: 'Make your own template', steps: [
                  'On the home page, tap the 3-dot menu on a project in Project History (or See All).',
                  'Choose Add to Templates.',
                  'The whole project is saved as a template and appears in the Template list.',
                ]),
                const _Section(title: 'Download and re-use', steps: [
                  'Long-press a template and choose Download template. The file is protected and encrypted: it cannot be opened or extracted outside PixeLor. Design, layers, pictures and fonts are all kept inside.',
                  'To bring it back, open Template and tap Upload File, then pick the file.',
                  'The template appears exactly as it was, ready to use.',
                ]),
                const SizedBox(height: 6),
                Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: hc.card,
                    borderRadius: BorderRadius.circular(14),
                    border: Border.all(color: hc.cardBorder),
                  ),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const AppIcon(AppIcons.info),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          'A template keeps the complete design: all layers, pictures, drawings, background and custom fonts.',
                          style: TextStyle(fontSize: 13, height: 1.35, color: hc.ink),
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 8),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 4, 20, 12),
            child: Row(
              children: [
                if (onBrowse != null) ...[
                  Expanded(
                    child: OutlinedButton(
                      onPressed: onBrowse,
                      style: OutlinedButton.styleFrom(
                        foregroundColor: hc.purple,
                        side: BorderSide(color: hc.purpleSoft, width: 1.5),
                        padding: const EdgeInsets.symmetric(vertical: 14),
                      ),
                      child: const Text('Browse templates'),
                    ),
                  ),
                  const SizedBox(width: 12),
                ],
                Expanded(
                  child: FilledButton(
                    onPressed: onClose,
                    style: FilledButton.styleFrom(
                      backgroundColor: hc.purple,
                      padding: const EdgeInsets.symmetric(vertical: 14),
                    ),
                    child: const Text('Got it'),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _Section extends StatelessWidget {
  const _Section({required this.title, required this.steps});
  final String title;
  final List<String> steps;

  @override
  Widget build(BuildContext context) {
    final hc = HomeColors.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: 18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            title,
            style: TextStyle(fontSize: 16, fontWeight: FontWeight.w800, color: hc.purpleDeep),
          ),
          const SizedBox(height: 8),
          for (var i = 0; i < steps.length; i++)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Container(
                    width: 22,
                    height: 22,
                    alignment: Alignment.center,
                    decoration: BoxDecoration(color: hc.purple, shape: BoxShape.circle),
                    child: Text(
                      '${i + 1}',
                      style: const TextStyle(color: Colors.white, fontSize: 12, fontWeight: FontWeight.w700),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      steps[i],
                      style: TextStyle(fontSize: 14, height: 1.35, color: hc.ink),
                    ),
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}
