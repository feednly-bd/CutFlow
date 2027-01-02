import 'package:flutter/material.dart';
import '../icons/icons.dart';
import '../../app/theme/colors.dart';

/// Close / Done of the option panel that hosts a widget. Panels that draw their
/// OWN Close / Done buttons (e.g. the Color / Gradient panel) read them here.
class PanelActions extends InheritedWidget {
  const PanelActions({
    super.key,
    required this.onClose,
    required this.onDone,
    required super.child,
  });

  final VoidCallback onClose;
  final VoidCallback onDone;

  static PanelActions? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<PanelActions>();

  @override
  bool updateShouldNotify(PanelActions old) =>
      old.onClose != onClose || old.onDone != onDone;
}

/// Size of the icon inside the Close / Done buttons (the 38px app icon is too big for a button).
const double kPanelButtonIconSize = 18;

/// ONE size for every panel header button, everywhere: Close, Done and any
/// switch beside them (color | Gradient) share this height, width and font,
/// so no button ever looks bigger or smaller than another.
const double kPanelButtonHeight = 32;
const double kPanelButtonWidth = 84;
const double kPanelButtonFontSize = 17;

/// ✓ of every Done button. It is drawn in `onPrimary` (white), because the button is filled with
/// the primary colour and the normal grey icon colour is almost invisible on it.
class PanelDoneIcon extends StatelessWidget {
  const PanelDoneIcon({super.key, this.icon, this.enabled = true});
  final AppIconData? icon;
  final bool enabled;

  @override
  Widget build(BuildContext context) => AppIcon(
        icon ?? AppIcons.check,
        size: kPanelButtonIconSize,
        // Disabled: no explicit colour, so the button's own dimming applies.
        color: enabled ? Theme.of(context).colorScheme.onPrimary : null,
      );
}

/// THE Close / Done buttons of every option panel: always at the TOP of the
/// panel, always in the same order (Close first, Done last, on the right) and
/// always the same look. Panels that draw their own buttons use this widget so
/// that Close / Done never differ from one option to another.
class PanelActionButtons extends StatelessWidget {
  const PanelActionButtons({
    super.key,
    required this.onClose,
    required this.onDone,
    this.doneLabel = 'Done',
    this.doneIcon,
    this.closeEnabled = true,
    this.doneEnabled = true,
  });

  final VoidCallback? onClose;
  final VoidCallback? onDone;
  final String doneLabel;
  final AppIconData? doneIcon;
  final bool closeEnabled;
  final bool doneEnabled;

  @override
  Widget build(BuildContext context) {
    // Reference design: "× Close" in indigo-grey, then a filled indigo
    // "✓ Done" button with lightly rounded corners.
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        TextButton.icon(
          style: TextButton.styleFrom(
            foregroundColor: AppPalette.of(context).primaryButton,
            visualDensity: VisualDensity.compact,
            fixedSize: const Size(kPanelButtonWidth, kPanelButtonHeight),
            padding: const EdgeInsets.symmetric(horizontal: 4),
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
          ),
          onPressed: closeEnabled ? onClose : null,
          icon: AppIcon(
            AppIcons.close,
            size: 18,
            color: AppPalette.of(context).primaryButton,
          ),
          label: const Text(
            'Close',
            style: TextStyle(
              fontSize: kPanelButtonFontSize,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
        const SizedBox(width: 8),
        FilledButton.icon(
          style: FilledButton.styleFrom(
            backgroundColor: AppPalette.of(context).primaryButton,
            foregroundColor: AppColors.white,
            visualDensity: VisualDensity.compact,
            // "Done" has the common width; a longer label (Remove) grows.
            fixedSize: doneLabel == 'Done'
                ? const Size(kPanelButtonWidth, kPanelButtonHeight)
                : const Size.fromHeight(kPanelButtonHeight),
            minimumSize: const Size(kPanelButtonWidth, kPanelButtonHeight),
            padding: EdgeInsets.symmetric(horizontal: doneLabel == 'Done' ? 4 : 10),
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(8),
            ),
          ),
          onPressed: doneEnabled ? onDone : null,
          icon: PanelDoneIcon(icon: doneIcon, enabled: doneEnabled),
          label: Text(
            doneLabel,
            style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
          ),
        ),
      ],
    );
  }
}

/// Top row of a panel that brings its own Close / Done: [title] on the left
/// (optional), Close and Done on the right - same place as the header of every
/// other option.
class PanelActionBar extends StatelessWidget {
  const PanelActionBar({
    super.key,
    required this.onClose,
    required this.onDone,
    this.icon,
    this.title,
    this.doneLabel = 'Done',
    this.doneIcon,
    this.doneEnabled = true,
    this.closeEnabled = true,
    this.padding = const EdgeInsets.fromLTRB(12, 0, 8, 0),
  });

  final VoidCallback? onClose;
  final VoidCallback? onDone;
  final AppIconData? icon;
  final String? title;
  final String doneLabel;
  final AppIconData? doneIcon;
  final bool doneEnabled;
  final bool closeEnabled;
  final EdgeInsetsGeometry padding;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: kPanelButtonHeight + 4,
      child: Padding(
        padding: padding,
        child: Row(
          children: [
            if (icon != null) ...[AppIcon(icon!), const SizedBox(width: 8)],
            Expanded(
              child: title == null
                  ? const SizedBox.shrink()
                  : Text(
                      title!,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 13,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
            ),
            PanelActionButtons(
              onClose: onClose,
              onDone: onDone,
              doneLabel: doneLabel,
              doneIcon: doneIcon,
              doneEnabled: doneEnabled,
              closeEnabled: closeEnabled,
            ),
          ],
        ),
      ),
    );
  }
}
