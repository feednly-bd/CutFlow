import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/option_tile.dart';
import '../text_model.dart';
import '../../../shared/icons/icons.dart';

/// Left / centre / right alignment.
class TextAlignment extends PropertyDefinition {
  const TextAlignment();

  @override
  String get toolId => 'align';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    return Row(children: [
      OptionToggle(
          host: host,
          icon: AppIcons.alignLeft,
          on: element.align == kAlignLeft,
          onTap: () => element.align = kAlignLeft),
      OptionToggle(
          host: host,
          icon: AppIcons.alignCenter,
          on: element.align == kAlignCenter,
          onTap: () => element.align = kAlignCenter),
      OptionToggle(
          host: host,
          icon: AppIcons.alignRight,
          on: element.align == kAlignRight,
          onTap: () => element.align = kAlignRight),
    ]);
  }
}
