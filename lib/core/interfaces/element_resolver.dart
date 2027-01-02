import '../models/editor_element_model.dart';

/// Implemented by an `EditorHost` that edits a COPY of a layer (for example the
/// letters picked inside a text layer): code that looks a layer up by id
/// (Texture picker ...) asks it first, so the edit goes to the copy.
abstract class ElementResolver {
  EditorElement? resolveElement(String id);
}
