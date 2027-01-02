import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/color/paint_field.dart';
import '../../shared/color/paint_slot.dart';
import '../../shared/resize/resize_panel.dart';
import '../../shared/widgets/panel_actions.dart';
import '../../shared/widgets/property_slider.dart';
import 'bezier_edit_tool.dart';
import 'bezier_geometry.dart';
import 'bezier_path.dart';
import 'bezier_pen.dart';
import 'bezier_renderer.dart';

/// The panels of the Bezier feature.
///
///  - [penBody]        Elements > Bezier: draw the path, then Done / Close.
///  - [sizeBody]       a selected path > Size.
///  - [fillBody]       a selected path > Fill (colour / gradient + opacity).
///  - [strokeBody]     a selected path > Stroke (colour / gradient + opacity).
///  - [thicknessBody]  a selected path > Thickness.
///  - [pathBody]       a selected path > Path Editing (closed, handles, drag).
///  - [anchorBody]     a selected path > Anchor Point (add on a line, corner / smooth, delete).
///  - [handleBody]     a selected path > Control Handle (mirror, break, retract).
class BezierPanel {
  BezierPanel._();

  static Widget penBody(EditorHost host) => BezierPenBody(host: host);

  static Widget sizeBody(EditorHost host, EditorElement e) => ResizePanel(
        key: ValueKey('resize-${e.id}'),
        host: host,
        target: BezierResizeTarget(e),
      );

  static Widget fillBody(EditorHost host, EditorElement e) => PaintField.forElement(host: host, element: e, slot: PaintSlot.shapeFill, below: [
        _opacitySlider(host, 'Fill opacity', () => e.fillOp, (v) => e.fillOp = v),
      ]);

  static Widget strokeBody(EditorHost host, EditorElement e) => PaintField.forElement(host: host, element: e, slot: PaintSlot.stroke, below: [
        _opacitySlider(host, 'Stroke opacity', () => e.strokeOp, (v) => e.strokeOp = v),
      ]);

  static Widget thicknessBody(EditorHost host, EditorElement e) => StatefulBuilder(
        builder: (context, set) => StepSlider(
          label: 'Thickness',
          value: e.strokeW.clamp(0.0, 60.0).toDouble(),
          valueText: '${e.strokeW.round()} px',
          min: 0,
          max: 60,
          step: 1,
          onChangeStart: host.checkpoint,
          onChanged: (v) {
            e.strokeW = v.roundToDouble();
            // The box includes half the stroke on each side: refit it.
            BezierGeometry.fit(e, BezierData.pathOf(e));
            host.changed();
            set(() {});
          },
        ),
      );

  static Widget pathBody(EditorHost host, EditorElement e) =>
      _EditBody(host: host, elementId: e.id, mode: 'path_editing');

  static Widget anchorBody(EditorHost host, EditorElement e) =>
      _EditBody(host: host, elementId: e.id, mode: 'anchor');

  static Widget handleBody(EditorHost host, EditorElement e) =>
      _EditBody(host: host, elementId: e.id, mode: 'control_handle');
}

Widget _panelColumn(List<Widget> children) => SingleChildScrollView(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: children,
      ),
    );

/// A `- slider +` row in percent (0..100) that writes a 0..1 value.
Widget _opacitySlider(EditorHost host, String label, double Function() read, void Function(double) write) {
  return StatefulBuilder(
    builder: (context, set) {
      final pct = (read() * 100).clamp(0.0, 100.0).toDouble();
      return StepSlider(
        label: label,
        value: pct,
        valueText: '${pct.round()} %',
        min: 0,
        max: 100,
        step: 1,
        onChangeStart: host.checkpoint,
        onChanged: (v) {
          write(v / 100);
          host.changed();
          set(() {});
        },
      );
    },
  );
}

// ───────────────────────── Elements > Bezier (pen) ─────────────────────────

/// The pen panel. Its own Close / Done: Close throws the draft away, Done
/// adds the finished path as ONE layer (one Undo step).
class BezierPenBody extends StatefulWidget {
  const BezierPenBody({super.key, required this.host});

  final EditorHost host;

  @override
  State<BezierPenBody> createState() => _PenBodyState();
}

class _PenBodyState extends State<BezierPenBody> {
  @override
  void dispose() {
    BezierDraft.clear();
    super.dispose();
  }

  void _closePath() {
    setState(() {
      BezierDraft.closed = true;
    });
  }

  /// Undo the last anchor, or reopen a closed shape.
  void _undo() {
    setState(() {
      if (BezierDraft.closed) {
        BezierDraft.closed = false;
      } else if (BezierDraft.nodes.isNotEmpty) {
        BezierDraft.nodes.removeLast();
      }
    });
  }

  void _discard() {
    BezierDraft.clear();
    final acts = PanelActions.maybeOf(context);
    if (acts != null) {
      acts.onClose();
    } else {
      widget.host.closePanel();
    }
  }

  void _done() {
    final layer = BezierDraft.buildLayer();
    if (layer != null) widget.host.add(layer);
    BezierDraft.clear();
    final acts = PanelActions.maybeOf(context);
    if (acts != null) {
      acts.onDone();
    } else {
      widget.host.closePanel();
    }
  }

  @override
  Widget build(BuildContext context) {
    final n = BezierDraft.nodes.length;
    return Column(
      children: [
          PanelActionBar(
            onClose: _discard,
            onDone: _done,
            doneEnabled: n >= 2,
            padding: const EdgeInsets.fromLTRB(12, 4, 12, 4),
          ),
        Expanded(
          child: SingleChildScrollView(
            padding: EdgeInsets.fromLTRB(
                16, 4, 16, 8 + MediaQuery.of(context).padding.bottom),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
          Wrap(
            spacing: 8,
            runSpacing: 6,
            children: [
              OutlinedButton(
                onPressed: (!BezierDraft.closed && n >= 3) ? _closePath : null,
                child: const Text('Close path'),
              ),
              OutlinedButton(
                onPressed: n > 0 ? _undo : null,
                child: const Text('Undo anchor'),
              ),
            ],
          ),
          const SizedBox(height: 4),
          StepSlider(
            label: 'Thickness',
            value: BezierSettings.thickness,
            valueText: '${BezierSettings.thickness.round()} px',
            min: BezierSettings.minThickness,
            max: BezierSettings.maxThickness,
            onChanged: (v) => setState(() => BezierSettings.setThickness(v.roundToDouble())),
          ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

// ───────────────────── Path Editing / Anchor Point / Control Handle ─────────────────────

class _EditBody extends StatefulWidget {
  const _EditBody({required this.host, required this.elementId, required this.mode});

  final EditorHost host;
  final String elementId;

  /// 'path_editing' | 'anchor' | 'control_handle'
  final String mode;

  @override
  State<_EditBody> createState() => _EditBodyState();
}

class _EditBodyState extends State<_EditBody> {
  int _token = 0;

  @override
  void initState() {
    super.initState();
    _token = BezierEditState.open(widget.host, widget.elementId);
  }

  @override
  void didUpdateWidget(covariant _EditBody old) {
    super.didUpdateWidget(old);
    if (old.elementId != widget.elementId) {
      _token = BezierEditState.open(widget.host, widget.elementId);
    }
  }

  @override
  void dispose() {
    BezierEditState.close(_token);
    super.dispose();
  }


  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final host = widget.host;
    final e = BezierEditState.find(host, widget.elementId);
    if (e == null) return const SizedBox.shrink();
    final bp = BezierData.pathOf(e);
    final sel = BezierEditState.anchor;
    final node = (sel >= 0 && sel < bp.nodes.length) ? bp.nodes[sel] : null;
    final status = node == null
        ? 'No anchor selected'
        : 'Anchor ${sel + 1} of ${bp.nodes.length} · ${node.smooth ? 'Smooth' : 'Corner'}';

    final controls = <Widget>[];
    if (widget.mode == 'path_editing') {
      controls.add(
        Row(
          children: [
            const Text('Closed path', style: TextStyle(fontSize: 13)),
            const Spacer(),
            Switch(
              value: bp.closed,
              onChanged: (bp.closed || bp.nodes.length >= 3)
                  ? (v) {
                      BezierEditActions.setClosed(host, e, v);
                      setState(() {});
                    }
                  : null,
            ),
          ],
        ),
      );
    }
    if (widget.mode == 'anchor') {
      controls.add(
        Wrap(
          spacing: 8,
          runSpacing: 6,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            ChoiceChip(
              label: const Text('Corner'),
              selected: node != null && !node.smooth,
              onSelected: node == null
                  ? null
                  : (_) {
                      BezierEditActions.setSmooth(host, e, sel, false);
                      setState(() {});
                    },
            ),
            ChoiceChip(
              label: const Text('Smooth'),
              selected: node != null && node.smooth,
              onSelected: node == null
                  ? null
                  : (_) {
                      BezierEditActions.setSmooth(host, e, sel, true);
                      setState(() {});
                    },
            ),
            OutlinedButton(
              onPressed: (node != null && BezierEditActions.canDelete(e))
                  ? () {
                      BezierEditActions.deleteAnchor(host, e, sel);
                      setState(() {});
                    }
                  : null,
              child: const Text('Delete anchor'),
            ),
          ],
        ),
      );
    }
    if (widget.mode == 'control_handle') {
      controls.add(
        Wrap(
          spacing: 8,
          runSpacing: 6,
          children: [
            OutlinedButton(
              onPressed: node == null
                  ? null
                  : () {
                      BezierEditActions.setSmooth(host, e, sel, true);
                      setState(() {});
                    },
              child: const Text('Mirror'),
            ),
            OutlinedButton(
              onPressed: node == null
                  ? null
                  : () {
                      BezierEditActions.setSmooth(host, e, sel, false);
                      setState(() {});
                    },
              child: const Text('Break'),
            ),
            OutlinedButton(
              onPressed: node == null
                  ? null
                  : () {
                      BezierEditActions.retract(host, e, sel);
                      setState(() {});
                    },
              child: const Text('Retract'),
            ),
          ],
        ),
      );
    }

    return SingleChildScrollView(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(status, style: TextStyle(fontSize: 12.5, fontWeight: FontWeight.w600, color: cs.primary)),
          const SizedBox(height: 6),
          ...controls,
          Row(
            children: [
              const Text('Show handles', style: TextStyle(fontSize: 13)),
              const Spacer(),
              Switch(
                value: BezierEditState.showHandles,
                onChanged: (v) => setState(() => BezierEditState.showHandles = v),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
