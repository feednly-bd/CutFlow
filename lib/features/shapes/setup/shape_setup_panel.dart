import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/models/project_model.dart';
import '../../../core/utils/snap_guides.dart';
import '../../../shared/resize/resize_panel.dart';
import '../../../shared/resize/resize_settings.dart';
import '../../../shared/resize/resize_target.dart';
import '../options/shape_fill.dart';
import '../options/shape_opacity.dart';
import '../options/shape_radius.dart';
import '../options/shape_stroke.dart';
import '../shape_toolbar.dart';
import 'shape_setup_session.dart';
import '../../../shared/icons/icons.dart';
import '../../../shared/widgets/panel_actions.dart';

/// Host used by the settings in the setup panel: they edit the session's
/// working copy (no Undo steps, nothing reaches the project until Apply).
class _SetupHost implements EditorHost {
  _SetupHost(this.base, this.session);
  final EditorHost base;
  final ShapeSetupSession session;

  @override
  Project get project => base.project;
  @override
  String get assets => base.assets;
  @override
  void checkpoint() {}
  @override
  void changed() => session.touch();
  @override
  void setCompare(bool v) {}
  @override
  void add(EditorElement e) {}
  @override
  void closePanel() {}
  @override
  void showGuides(SnapGuides g) {}
}

/// Bottom panel of the shape setup screen. Header row: Shapes, ratio lock (free),
/// Cancel and Apply. Below it, scrollable, every setting of the shape:
/// Radius, Opacity (inside only), Shape Color, Stroke Width, Stroke Opacity,
/// Stroke Color.
///
/// The canvas above keeps its place; only this panel is new.
class ShapeSetupPanel extends StatelessWidget {
  const ShapeSetupPanel({
    super.key,
    required this.host,
    required this.session,
    required this.onApply,
    required this.onCancel,
    this.height,
  });

  final EditorHost host;
  final ShapeSetupSession session;
  final VoidCallback onApply;
  final VoidCallback onCancel;

  /// Locked-canvas mode: the panel fills exactly this height (the space of the
  /// Toolbar + Navigation Bar) and its settings scroll; null = natural height.
  final double? height;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final maxBody = (MediaQuery.of(context).size.height * 0.34).clamp(160.0, 300.0).toDouble();
    return Container(
      width: double.infinity,
      height: height,
      decoration: BoxDecoration(
        color: cs.surface,
        border: Border(top: BorderSide(color: cs.outlineVariant, width: 0.6)),
      ),
      child: SafeArea(
        top: false,
        child: ListenableBuilder(
          listenable: Listenable.merge([session, ResizeSettings.instance]),
          builder: (context, _) {
            final setupHost = _SetupHost(host, session);
            final e = session.preview;
            // Two separate colours: the inside of the shape and its border.
            final fillBody = const ShapeFill().build(context, setupHost, e);
            final strokeBody = const ShapeStroke().build(context, setupHost, e);
            return Column(
              mainAxisSize: height == null ? MainAxisSize.min : MainAxisSize.max,
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(12, 6, 8, 4),
                  child: Row(
                    children: [
                      // Shapes sits just left of the ratio lock. The two chips scroll
                      // sideways on very narrow screens instead of overflowing.
                      Expanded(
                        child: SingleChildScrollView(
                          scrollDirection: Axis.horizontal,
                          child: Row(
                            children: [
                            ActionChip(
                              avatar: const AppIcon(AppIcons.shapes),
                              label: const Text('Shapes'),
                              onPressed: () => showShapePicker(
                                context,
                                session.changeShape,
                                current: session.preview.shape,
                              ),
                            ),
                            ],
                          ),
                        ),
                      ),
                      PanelActionButtons(onClose: onCancel, onDone: onApply),
                    ],
                  ),
                ),
                Divider(height: 1, thickness: 0.6, color: cs.outlineVariant),
                _body(
                  maxBody,
                  Container(
                    color: cs.surfaceContainerHighest,
                    width: double.infinity,
                    child: SingleChildScrollView(
                      padding: const EdgeInsets.fromLTRB(12, 8, 12, 8),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          // Same Resize panel as the Size option (Width / Height sliders).
                          ResizePanel(
                            key: const ValueKey('setup-resize'),
                            host: setupHost,
                            target: ElementResizeTarget(e),
                          ),
                          const Divider(height: 16),
                          for (final w in [
                            const ShapeRadius().build(context, setupHost, e),
                            const ShapeOpacity().build(context, setupHost, e),
                          ])
                            if (w != null) Padding(padding: const EdgeInsets.only(bottom: 4), child: w),
                          const _Label('shape color :'),
                          if (fillBody != null) Padding(padding: const EdgeInsets.only(bottom: 8), child: fillBody),
                          for (final w in [
                            const ShapeStrokeWidth().build(context, setupHost, e),
                            const ShapeStrokeOpacity().build(context, setupHost, e),
                          ])
                            if (w != null) Padding(padding: const EdgeInsets.only(bottom: 4), child: w),
                          const _Label('stroke color :'),
                          if (strokeBody != null) strokeBody,
                        ],
                      ),
                    ),
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }

  Widget _body(double maxBody, Widget child) => height == null
      ? ConstrainedBox(constraints: BoxConstraints(maxHeight: maxBody), child: child)
      : Expanded(child: child);
}

class _Label extends StatelessWidget {
  const _Label(this.text);
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.only(bottom: 4),
        child: Text(
          text,
          style: TextStyle(fontSize: 14, color: Theme.of(context).colorScheme.onSurfaceVariant),
        ),
      );
}
