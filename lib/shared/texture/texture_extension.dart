import '../../core/interfaces/element_extension.dart';
import '../../core/models/editor_element_model.dart';
import 'texture_spec.dart';

/// Keeps the texture picture of a layer loaded and listed among the project's
/// files (preload, Undo, cache trimming and Export all see it).
///
/// Also covers the textures of single letters / words of a text layer (kept in
/// `ext['text_styles']`, key `t` of each run).
class TextureExtension extends ElementExtension {
  const TextureExtension();

  @override
  String get id => TextureSpec.key;

  @override
  Iterable<String> files(EditorElement e) sync* {
    final t = TextureSpec.of(e);
    if (t != null) yield t.file;
    final runs = e.ext['text_styles'];
    if (runs is List) {
      for (final r in runs) {
        if (r is! Map) continue;
        final tex = r['t'];
        final f = tex is Map ? tex['file'] : null;
        if (f is String && f.isNotEmpty) yield f;
      }
    }
  }
}
