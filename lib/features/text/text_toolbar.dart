import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../app/theme/colors.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/panel_actions.dart';
import 'text_controller.dart';

/// "Add Text" button: adds a layer, then opens the text editor dialog.
Future<void> addTextWithDialog(BuildContext context, EditorHost host) async {
  final e = TextController.addText(host);
  await editTextDialog(context, host, e);
}

/// "Edit" button on a selected text layer.
Future<void> editTextDialog(BuildContext context, EditorHost host, EditorElement e) async {
  final t = await showDialog<String>(
    context: context,
    builder: (_) => _TextEditDialog(initial: e.text),
  );
  if (t != null && t.isNotEmpty) {
    TextController.setText(host, e, t);
  }
}

/// Text input: one row of four buttons  [Tt] [Delete] [CANCEL] [OK]  above a big
/// rounded writing area. The buttons look like the Done button of the option panels
/// (same primary colour, white content) with a lightly rounded corner. CANCEL and OK
/// carry an icon plus their name.
///  - Tt     switches English letters between small (abc) and CAPITAL (ABC):
///           the selected part, or the whole text when nothing is selected.
///  - Delete clears the whole text.
class _TextEditDialog extends StatefulWidget {
  const _TextEditDialog({required this.initial});
  final String initial;

  @override
  State<_TextEditDialog> createState() => _TextEditDialogState();
}

class _TextEditDialogState extends State<_TextEditDialog> {
  late final TextEditingController tc = TextEditingController(text: widget.initial);

  static const double _btn = 46;

  /// Small <-> CAPITAL. If every English letter of the target part is already
  /// capital it becomes small, otherwise it becomes capital. Other scripts
  /// (Bangla, digits, symbols) are not touched.
  void _toggleCase() {
    final text = tc.text;
    final sel = tc.selection;
    final part = sel.isValid && !sel.isCollapsed;
    final start = part ? sel.start : 0;
    final end = part ? sel.end : text.length;
    final target = text.substring(start, end);
    if (!RegExp(r'[A-Za-z]').hasMatch(target)) return;
    final allCaps = target == target.toUpperCase();
    final changed = allCaps ? target.toLowerCase() : target.toUpperCase();
    tc.value = TextEditingValue(
      text: text.replaceRange(start, end, changed),
      selection: part ? TextSelection(baseOffset: start, extentOffset: end) : sel,
    );
  }

  @override
  void dispose() {
    tc.dispose();
    super.dispose();
  }

  /// Light corner of every button of this dialog (same as the app's buttons).
  static const double _radius = 8;

  /// One button: the Done button's colour (the theme's primary) with `onPrimary` content.
  /// Without [label] it is a square icon button; with [label] it is icon + name.
  Widget _action({required Widget icon, String? label, required VoidCallback onTap, required String tooltip}) {
    final cs = Theme.of(context).colorScheme;
    final onPrimary = cs.onPrimary;
    return Tooltip(
      message: tooltip,
      child: Material(
        color: cs.primary,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(_radius)),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          child: SizedBox(
            height: _btn,
            width: label == null ? _btn : null,
            child: Padding(
              padding: EdgeInsets.symmetric(horizontal: label == null ? 0 : 12),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  icon,
                  if (label != null) ...[
                    const SizedBox(width: 6),
                    Text(
                      label,
                      style: TextStyle(
                        color: onPrimary,
                        fontSize: 13,
                        fontWeight: FontWeight.w700,
                        letterSpacing: 0.4,
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final mq = MediaQuery.of(context);
    final free = mq.size.height - mq.viewInsets.bottom;
    final fieldH = (free * 0.55).clamp(150.0, 440.0).toDouble();
    final onPrimary = Theme.of(context).colorScheme.onPrimary;
    return Dialog(
      backgroundColor: AppPalette.of(context).popupBackground,
      surfaceTintColor: Colors.transparent,
      insetPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 16),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                _action(
                  tooltip: 'abc / ABC',
                  onTap: _toggleCase,
                  icon: Text.rich(
                    const TextSpan(children: [
                      TextSpan(text: 'T', style: TextStyle(fontSize: 22)),
                      TextSpan(text: 't', style: TextStyle(fontSize: 15)),
                    ]),
                    style: TextStyle(color: onPrimary, fontFamily: 'serif'),
                  ),
                ),
                _action(
                  tooltip: 'Delete all text',
                  onTap: () => tc.clear(),
                  icon: AppIcon(AppIcons.trash, size: kPanelButtonIconSize, color: onPrimary),
                ),
                _action(
                  tooltip: 'Cancel',
                  label: 'CANCEL',
                  onTap: () => Navigator.pop(context),
                  icon: AppIcon(AppIcons.close, size: kPanelButtonIconSize, color: onPrimary),
                ),
                _action(
                  tooltip: 'OK',
                  label: 'OK',
                  onTap: () => Navigator.pop(context, tc.text),
                  icon: const PanelDoneIcon(),
                ),
              ],
            ),
            const SizedBox(height: 14),
            Container(
              height: fieldH,
              decoration: BoxDecoration(
                color: AppPalette.of(context).inputBackground,
                borderRadius: BorderRadius.circular(24),
                border: Border.all(color: AppPalette.of(context).border, width: 2),
              ),
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
              child: TextField(
                controller: tc,
                autofocus: true,
                expands: true,
                minLines: null,
                maxLines: null,
                textAlignVertical: TextAlignVertical.top,
                style: TextStyle(fontSize: 18),
                decoration: const InputDecoration(
                  border: InputBorder.none,
                  enabledBorder: InputBorder.none,
                  focusedBorder: InputBorder.none,
                  isCollapsed: true,
                  hintText: 'Type your text',
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
