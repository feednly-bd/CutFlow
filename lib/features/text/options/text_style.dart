import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/option_tile.dart';
import '../../../shared/icons/icons.dart';

/// Bold / italic / underline.
class TextStyleOption extends PropertyDefinition {
  const TextStyleOption();

  @override
  String get toolId => 'style';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    return Row(children: [
      OptionToggle(
          host: host, icon: AppIcons.bold, on: element.bold, onTap: () => element.bold = !element.bold),
      OptionToggle(
          host: host,
          icon: AppIcons.italic,
          on: element.italic,
          onTap: () => element.italic = !element.italic),
      OptionToggle(
          host: host,
          icon: AppIcons.underline,
          on: element.underline,
          onTap: () => element.underline = !element.underline),
    ]);
  }
}
