import 'package:flutter/gestures.dart' show DragStartBehavior, HorizontalDragGestureRecognizer, LongPressGestureRecognizer;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show HapticFeedback;

/// Gesture rule shared by EVERY slider of the app:
///
/// - Press the round handle (thumb) and drag  -> the value changes.
/// - Press anywhere else on the track         -> nothing happens, unless the
///   finger is held (long press) - then (after 250 ms) the value jumps under the
///   finger and follows it until the finger is lifted.
///
/// A plain tap or a quick swipe away from the handle never changes a value, so
/// the panel can still be scrolled with a finger that starts on a slider.
///
/// [thumbX] returns the handle centre (x, in this widget's own coordinates)
/// for the current width. [onMove] gets the wanted handle centre x (already
/// corrected for where the handle was grabbed) and the width.
class ThumbDrag extends StatefulWidget {
  const ThumbDrag({
    super.key,
    required this.child,
    required this.thumbX,
    required this.onMove,
    this.onStart,
    this.onEnd,
    this.enabled = true,
    this.hitRadius = 28,
  });

  final Widget child;
  final double Function(double width) thumbX;
  final void Function(double x, double width) onMove;
  final VoidCallback? onStart;
  final VoidCallback? onEnd;
  final bool enabled;

  /// Touch size of the handle (logical pixels from its centre).
  final double hitRadius;

  @override
  State<ThumbDrag> createState() => _ThumbDragState();
}

/// How long the finger must rest on the track before the value follows it
/// (Flutter's own default is 500 ms).
const Duration kSliderHoldTime = Duration(milliseconds: 250);

class _ThumbDragState extends State<ThumbDrag> {
  bool _active = false;
  double _grab = 0;

  void _begin(double dx, double w, {required bool needThumb}) {
    if (!widget.enabled) return;
    final tx = widget.thumbX(w);
    final off = dx - tx;
    if (needThumb && off.abs() > widget.hitRadius) return;
    // Grabbed on the handle: keep the offset so the handle does not jump.
    _grab = off.abs() <= widget.hitRadius ? off : 0;
    _active = true;
    widget.onStart?.call();
  }

  void _finish() {
    if (!_active) return;
    _active = false;
    widget.onEnd?.call();
  }

  @override
  void dispose() {
    _active = false;
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(builder: (context, cons) {
      final w = cons.maxWidth;
      return RawGestureDetector(
        behavior: HitTestBehavior.opaque,
        gestures: <Type, GestureRecognizerFactory>{
          // 1) drag that starts ON the handle
          HorizontalDragGestureRecognizer: GestureRecognizerFactoryWithHandlers<HorizontalDragGestureRecognizer>(
            () => HorizontalDragGestureRecognizer(),
            (r) {
              r
                ..dragStartBehavior = DragStartBehavior.down
                ..onStart = (d) {
                  _begin(d.localPosition.dx, w, needThumb: true);
                }
                ..onUpdate = (d) {
                  if (_active) widget.onMove(d.localPosition.dx - _grab, w);
                }
                ..onEnd = (_) {
                  _finish();
                }
                ..onCancel = _finish;
            },
          ),
          // 2) hold anywhere else for [kSliderHoldTime], then drag
          LongPressGestureRecognizer: GestureRecognizerFactoryWithHandlers<LongPressGestureRecognizer>(
            () => LongPressGestureRecognizer(duration: kSliderHoldTime),
            (r) {
              r
                ..onLongPressStart = (d) {
                  _begin(d.localPosition.dx, w, needThumb: false);
                  if (_active) {
                    HapticFeedback.selectionClick();
                    widget.onMove(d.localPosition.dx - _grab, w);
                  }
                }
                ..onLongPressMoveUpdate = (d) {
                  if (_active) widget.onMove(d.localPosition.dx - _grab, w);
                }
                ..onLongPressEnd = (_) {
                  _finish();
                }
                ..onLongPressCancel = _finish;
            },
          ),
        },
        child: widget.child,
      );
    });
  }
}
