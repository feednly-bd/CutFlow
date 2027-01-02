import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/font_service.dart';
import '../../../shared/widgets/option_tile.dart';
import '../my_fonts_panel.dart';
import '../text_model.dart';
import '../../../shared/icons/icons.dart';

/// Font family: the built-in fonts and the "My Fonts" entry (the user's own
/// uploaded fonts, see `my_fonts_panel.dart`).
class TextFont extends PropertyDefinition {
  const TextFont();

  @override
  String get toolId => 'font';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      TextFontPanel(key: ValueKey('text-font-${element.id}'), host: host, element: element);
}

class TextFontPanel extends StatefulWidget {
  const TextFontPanel({super.key, required this.host, required this.element});
  final EditorHost host;
  final EditorElement element;

  @override
  State<TextFontPanel> createState() => _TextFontPanelState();
}

class _TextFontPanelState extends State<TextFontPanel> {
  /// true = the "My Fonts" list is open instead of the built-in fonts.
  bool _showMine = false;

  @override
  Widget build(BuildContext context) {
    final host = widget.host;
    final element = widget.element;

    if (_showMine) {
      return MyFontsPanel(
        host: host,
        element: element,
        onBack: () => setState(() => _showMine = false),
      );
    }

    return OptionChipRow(chips: [
      for (final f in kTextFonts)
        Padding(
          padding: const EdgeInsets.only(right: 8),
          child: ChoiceChip(
            label: Text(f.label),
            selected: element.font == f.family,
            onSelected: (_) {
              host.checkpoint();
              element.font = f.family;
              host.changed();
            },
          ),
        ),
      Padding(
        padding: const EdgeInsets.only(right: 8),
        child: ChoiceChip(
          avatar: const AppIcon(AppIcons.folder),
          label: const Text('My Fonts'),
          selected: isUserFontFamily(element.font),
          showCheckmark: false,
          onSelected: (_) => setState(() => _showMine = true),
        ),
      ),
    ]);
  }
}
