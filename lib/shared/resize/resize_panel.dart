import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import 'resize_math.dart';
import 'resize_settings.dart';
import 'resize_slider.dart';
import 'resize_target.dart';

/// THE Resize panel (Relative Size): the `Maintain Ratio` switch (default
/// OFF, only here — never in the top navigation bar) + Width / Height sliders.
///
/// Image, Shape, Text and Ambient Mode (and the shape setup screen) all use
/// this one widget with a different [ResizeTarget]; nobody writes a second
/// resize slider. Every change shows on the canvas immediately.
///
/// [host] records Undo steps / repaints. Pass a host whose `checkpoint` is a
/// no-op when the owner has its own Apply / Cancel (shape setup).
class ResizePanel extends StatefulWidget {
  const ResizePanel({super.key, required this.host, required this.target, this.widthOnly = false});

  /// Only the Width slider (the ratio is kept).
  final bool widthOnly;

  final EditorHost host;
  final ResizeTarget target;

  @override
  State<ResizePanel> createState() => _ResizePanelState();
}

class _ResizePanelState extends State<ResizePanel> {
  /// height / width at the start of the current interaction.
  double? _ratio;

  ResizeAxis get _wAxis =>
      ResizeAxis(canvasLen: widget.host.project.cw, otherLen: widget.host.project.ch);
  ResizeAxis get _hAxis =>
      ResizeAxis(canvasLen: widget.host.project.ch, otherLen: widget.host.project.cw);

  bool get _keepRatio => widget.widthOnly || !widget.target.independentAxes || ResizeSettings.instance.maintainRatio;

  void _begin() {
    final s = widget.target.size;
    _ratio = (s.width > 0 && s.height > 0) ? s.height / s.width : null;
    widget.host.checkpoint();
  }

  void _set(bool widthSlider, double px) {
    final t = widget.target;
    final next = resizeFromSlider(
      wAxis: _wAxis,
      hAxis: _hAxis,
      current: t.size,
      widthSlider: widthSlider,
      px: px,
      keepRatio: _keepRatio,
      ratio: _ratio,
    );
    t.apply(next);
    widget.host.changed();
  }

  @override
  Widget build(BuildContext context) {
    final t = widget.target;
    final size = t.size;
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (widget.widthOnly)
          const SizedBox.shrink()
        else if (t.independentAxes)
          // Maintain Ratio lives ONLY in this panel (Relative Size) and is
          // OFF by default: Width and Height sliders then move independently.
          ListenableBuilder(
            listenable: ResizeSettings.instance,
            builder: (context, _) {
              final on = ResizeSettings.instance.maintainRatio;
              return Row(
                children: [
                  Expanded(
                    child: Text(
                      'Maintain Ratio: ${on ? 'Enabled' : 'Disabled'}',
                      style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600),
                    ),
                  ),
                  Switch(
                    value: on,
                    onChanged: (v) => ResizeSettings.instance.maintainRatio = v,
                  ),
                ],
              );
            },
          ),
        const SizedBox(height: 4),
        ResizeSliderRow(
          label: 'Width',
          axis: _wAxis,
          px: size.width,
          onBegin: _begin,
          onSet: (px) => _set(true, px),
        ),
        if (!widget.widthOnly) ResizeSliderRow(
          label: 'Height',
          axis: _hAxis,
          px: size.height,
          onBegin: _begin,
          onSet: (px) => _set(false, px),
        ),
      ],
    );
  }
}
