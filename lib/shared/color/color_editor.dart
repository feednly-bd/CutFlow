import 'package:flutter/material.dart';
import 'color_math.dart';
import 'color_wheel.dart';
import 'rgb_hex_dialog.dart';
import 'track_slider.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Design width of the colour popup. Narrower screens scale the whole card
/// down, so it looks the same on every phone.
const double kColorPopupWidth = 395;

/// Solid colour picker (reference design): HEX / RGB label, eyedropper (filled
/// with the current colour), manual input, colour field, then Saturation,
/// Brightness and Opacity bars.
///
/// Give it a new `key` to reset it from outside (e.g. after a preset tap).
class ColorEditor extends StatefulWidget {
  const ColorEditor({
    super.key,
    required this.initial,
    required this.onChanged,
    this.onEyedropper,
  });

  /// Starting ARGB colour.
  final int initial;
  final ValueChanged<int> onChanged;

  /// Opens the canvas eyedropper; returns the picked ARGB or null.
  final Future<int?> Function()? onEyedropper;

  @override
  State<ColorEditor> createState() => _ColorEditorState();
}

class _ColorEditorState extends State<ColorEditor> {
  late HSVColor _hsv = hsvOfArgb(widget.initial);

  int get _argb => argbOfHsv(_hsv);

  void _set(HSVColor h) {
    setState(() => _hsv = h);
    widget.onChanged(_argb);
  }

  void _setArgb(int argb) {
    final n = hsvOfArgb(argb);
    // keep the hue when the colour has none (grey / black / white)
    final keepHue = n.saturation == 0 || n.value == 0;
    _set(HSVColor.fromAHSV(
        n.alpha, keepHue ? _hsv.hue : n.hue, n.saturation, n.value));
  }

  @override
  Widget build(BuildContext context) {
    final argb = _argb;
    final opaque = _hsv.withAlpha(1).toColor();
    final onColor =
        opaque.computeLuminance() > 0.6 ? AppColors.inkGrey : Colors.white;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        SizedBox(
          height: 42,
          child: Row(children: [
            Expanded(
              child: Container(
                height: 42,
                alignment: Alignment.center,
                padding: const EdgeInsets.symmetric(horizontal: 12),
                decoration: BoxDecoration(
                  color: AppPalette.of(context).inputBackground,
                  borderRadius: BorderRadius.circular(6),
                ),
                child: FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Text(
                    '#${hex6(argb)} - (${chA(argb)},${chR(argb)},${chG(argb)},${chB(argb)})',
                    style: TextStyle(
                        fontSize: 18, color: AppPalette.of(context).primaryText),
                  ),
                ),
              ),
            ),
            if (widget.onEyedropper != null) ...[
              const SizedBox(width: 7),
              _RoundBtn(
                icon: AppIcons.pipette,
                tooltip: 'Eyedropper',
                color: opaque,
                iconColor: onColor,
                onTap: () async {
                  final v = await widget.onEyedropper!();
                  if (v != null && mounted) _setArgb(v);
                },
              ),
            ],
            const SizedBox(width: 8),
            _RoundBtn(
              icon: AppIcons.edit,
              tooltip: 'HEX / RGB',
              color: AppColors.grey6B,
              iconColor: Colors.white,
              onTap: () async {
                final v = await showRgbHexDialog(context, argb);
                if (v != null && mounted) _setArgb(v);
              },
            ),
          ]),
        ),
        const SizedBox(height: 30),
        ColorWheel(hsv: _hsv, onChanged: _set),
        const SizedBox(height: 31),
        TrackSlider(
          key: const ValueKey('sat'),
          value: _hsv.saturation,
          colors: [
            _hsv.withSaturation(0).withAlpha(1).toColor(),
            _hsv.withSaturation(1).withAlpha(1).toColor(),
          ],
          onChanged: (v) => _set(_hsv.withSaturation(v)),
        ),
        TrackSlider(
          key: const ValueKey('val'),
          value: _hsv.value,
          colors: [Colors.black, _hsv.withValue(1).withAlpha(1).toColor()],
          onChanged: (v) => _set(_hsv.withValue(v)),
        ),
        TrackSlider(
          key: const ValueKey('alpha'),
          value: _hsv.alpha,
          checker: true,
          colors: [opaque.withValues(alpha: 0), opaque],
          onChanged: (v) => _set(_hsv.withAlpha(v)),
        ),
      ],
    );
  }
}

class _RoundBtn extends StatelessWidget {
  const _RoundBtn({
    required this.icon,
    required this.onTap,
    required this.tooltip,
    required this.color,
    required this.iconColor,
  });
  final AppIconData icon;
  final VoidCallback onTap;
  final String tooltip;
  final Color color, iconColor;

  @override
  Widget build(BuildContext context) => Tooltip(
        message: tooltip,
        child: GestureDetector(
          onTap: onTap,
          child: Container(
            width: 42,
            height: 42,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
              // keeps a white / very light colour visible on the white card
              border: Border.all(color: AppColors.black20),
            ),
            child: AppIcon(icon, size: 28, color: iconColor),
          ),
        ),
      );
}

/// The white rounded popup card with "Cancel" / "Ok" at the bottom.
class ColorPopupCard extends StatelessWidget {
  const ColorPopupCard({
    super.key,
    required this.child,
    required this.onCancel,
    required this.onOk,
    this.expand = false,
  });

  final Widget child;
  final VoidCallback onCancel;
  final VoidCallback onOk;

  /// true when [child] fills the height that is left (gradient / image mode).
  final bool expand;

  @override
  Widget build(BuildContext context) {
    return Theme(
      data: Theme.of(context), // follows Light / Dark mode
      child: Material(
        color: AppPalette.of(context).popupBackground,
        borderRadius: BorderRadius.circular(25),
        clipBehavior: Clip.antiAlias,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(11.5, 15.5, 11.5, 3.5),
          child: Column(
            mainAxisSize: expand ? MainAxisSize.max : MainAxisSize.min,
            children: [
              if (expand) Expanded(child: child) else child,
              const SizedBox(height: 10),
              Row(children: [
                Expanded(
                  child: _DialogButton(
                    label: 'Cancel',
                    color: AppColors.cancelPink,
                    onPressed: onCancel,
                  ),
                ),
                const SizedBox(width: 15),
                Expanded(
                  child: _DialogButton(
                    label: 'Ok',
                    color: AppColors.teal,
                    onPressed: onOk,
                  ),
                ),
              ]),
            ],
          ),
        ),
      ),
    );
  }
}

/// Places a popup card (and optional [header] chips above it) in the middle of
/// the screen. With [height] null the card is scaled down to fit.
class ColorPopupFrame extends StatelessWidget {
  const ColorPopupFrame({super.key, required this.card, this.header, this.height});

  final Widget card;
  final Widget? header;
  final double? height;

  @override
  Widget build(BuildContext context) {
    final box = SizedBox(width: kColorPopupWidth, height: height, child: card);
    return Dialog(
      backgroundColor: Colors.transparent,
      elevation: 0,
      insetPadding: const EdgeInsets.symmetric(horizontal: 9, vertical: 16),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (header != null) ...[header!, const SizedBox(height: 10)],
          Flexible(child: FittedBox(fit: BoxFit.scaleDown, child: box)),
        ],
      ),
    );
  }
}

/// Popup used to edit one gradient stop's colour.
Future<int?> showColorDialog(
  BuildContext context, {
  required int initial,
  Future<int?> Function()? onEyedropper,
}) {
  var value = initial;
  return showDialog<int>(
    context: context,
    builder: (ctx) => ColorPopupFrame(
      card: ColorPopupCard(
        onCancel: () => Navigator.pop(ctx),
        onOk: () => Navigator.pop(ctx, value),
        child: ColorEditor(
          initial: initial,
          onChanged: (v) => value = v,
          onEyedropper: onEyedropper,
        ),
      ),
    ),
  );
}

/// Light grey button of the colour popup.
class _DialogButton extends StatelessWidget {
  const _DialogButton(
      {required this.label, required this.color, required this.onPressed});
  final String label;
  final Color color;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: 50,
      child: FilledButton(
        style: FilledButton.styleFrom(
          backgroundColor: AppPalette.of(context).inputBackground,
          foregroundColor: color,
          shape:
              RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
        ),
        onPressed: onPressed,
        child: Text(label,
            style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w700)),
      ),
    );
  }
}
