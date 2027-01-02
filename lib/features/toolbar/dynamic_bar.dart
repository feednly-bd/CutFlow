import 'package:flutter/material.dart';
import 'toolbar_registry.dart';
import 'toolbar_view.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/panel_actions.dart';

/// Total height of Toolbar + Bottom Navigation (incl. the system inset).
/// The dynamic sheet below uses EXACTLY this space, so the canvas above never
/// changes its size or place.
double barsHeight(BuildContext context) =>
    ToolBarView.height + 66 + MediaQuery.of(context).padding.bottom;

/// Shown INSTEAD of the Toolbar and the Navigation Bar while an option is open:
/// header (option name, Close, Done) and the option's sub-tools / controls,
/// scrollable when they do not fit.
///
/// [bare] panels (Position, Relative Position) bring their own Close / Done at the top,
/// so they get no header.
class DynamicBarSheet extends StatelessWidget {
  const DynamicBarSheet({
    super.key,
    required this.height,
    required this.spec,
    required this.body,
    required this.onClose,
    required this.onDone,
    this.bare = false,
    this.doneLabel = 'Done',
    this.scrollBody = true,
  });

  final double height;
  final ToolSpec spec;
  final Widget body;
  final bool bare;

  /// Text of the Done button (Erase Color: "Remove" once a colour is picked).
  final String doneLabel;

  /// false = the panel keeps its own header fixed and scrolls only its
  /// controls (Position / Relative Position), so Close / Done never move.
  final bool scrollBody;
  final VoidCallback onClose, onDone;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final inset = MediaQuery.of(context).padding.bottom;
    return Container(
      height: height,
      width: double.infinity,
      clipBehavior: Clip.antiAlias,
      decoration: toolbarDecoration(cs, cs.surfaceContainerHighest),
      child: Column(
        children: [
          if (!bare) ...[
            SizedBox(
              height: 40,
              child: Padding(
                padding: const EdgeInsets.fromLTRB(12, 0, 8, 0),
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
                    PanelActionButtons(onClose: onClose, onDone: onDone, doneLabel: doneLabel),
                  ],
                ),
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
                      inset + (bare ? 0 : 6),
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
