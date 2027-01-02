import 'package:flutter/widgets.dart';
import '../models/editor_element_model.dart';
import 'editor_host.dart';

/// One customisation option (size, fill, stroke, ...).
///
/// Each option lives in its own file and is registered by its feature
/// module. [toolId] ties it to the matching toolbar button.
abstract class PropertyDefinition {
  const PropertyDefinition();

  /// Toolbar id (see `toolbar_registry.dart`) this option answers to.
  String get toolId;

  /// false = reserved placeholder; the toolbar shows "coming soon".
  bool get isImplemented => true;

  /// Panel body for [element], or null when nothing is available.
  Widget? build(BuildContext context, EditorHost host, EditorElement element);
}
