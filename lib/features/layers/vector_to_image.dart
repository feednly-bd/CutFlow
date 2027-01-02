import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../images/erase_color_session.dart';
import '../images/erase_stroke.dart';
import 'layer_merge.dart';

/// `ext` key of a picture that was made from a shape / arrow: what it was made from, so the
/// Edit (shape) / Type (arrow) option can change it again.
const String kVecKey = 'vec';

/// 'shape' / 'arrow' when [e] is a picture made from one, else null.
String? vectorKindOf(EditorElement e) {
  if (e.type != ElementType.image) return null;
  final m = e.ext[kVecKey];
  if (m is! Map || m['src'] is! Map) return null;
  final k = m['k'];
  return (k == 'shape' || k == 'arrow') ? k as String : null;
}

/// The shape / arrow behind picture [e], placed and sized like the picture is NOW
/// (moves and resizes since Apply are followed). Null for any other layer.
EditorElement? vectorSource(EditorElement e) {
  if (vectorKindOf(e) == null) return null;
  final m = e.ext[kVecKey] as Map;
  double n(String k, double d) => m[k] is num ? (m[k] as num).toDouble() : d;
  final bw = n('bw', e.w), bh = n('bh', e.h);
  final rx = bw > 0 ? e.w * e.scale / bw : 1.0;
  final ry = bh > 0 ? e.h * e.scale / bh : 1.0;
  final src = EditorElement.fromJson(Map<String, dynamic>.from(m['src'] as Map));
  src
    ..id = e.id
    ..x = e.x + (src.x - n('bx', e.x)) * rx
    ..y = e.y + (src.y - n('by', e.y)) * ry
    ..w = src.w * rx
    ..h = src.h * ry
    ..strokeW = src.strokeW * rx;
  return src;
}

/// Shapes and Arrows are only drawn with their OWN tools until the user taps
/// Apply / the tick. After that they are an ordinary picture (PIP) layer, so
/// they use exactly the same editing options and rules as an imported picture.
///
/// Paints [src] (not touched) into a transparent PNG - rotation, border, colours
/// and the part past the canvas edge included - and returns the new picture
/// layer (not yet in the project), or null when it failed.
Future<EditorElement?> bakeVectorToImage(EditorHost host, EditorElement src, {String? name}) async {
  final copy = EditorElement.fromJson(src.toJson());
  copy.opacity = 1;
  copy.blend = 'Normal';
  final img = await bakeLayersToPicture(host, [copy], clipToCanvasArea: false, name: name ?? src.name);
  if (img == null) return null;
  // Remember the source (without effects) for Edit / Type.
  final stored = EditorElement.fromJson(copy.toJson());
  stored.ext = {
    for (final en in stored.ext.entries)
      if (en.key == 'arrow') en.key: en.value,
  };
  img.ext[kVecKey] = {
    'k': src.type == ElementType.arrow ? 'arrow' : 'shape',
    'src': stored.toJson(),
    'bx': img.x,
    'by': img.y,
    'bw': img.w,
    'bh': img.h,
  };
  return img;
}

/// Edit (shape) / Type (arrow): bakes [newSrc] again and puts the new picture into the
/// SAME layer. Everything else of the layer (filters, opacity, shadow, blend ...) stays.
/// One Undo step. Returns false when nothing could be changed.
Future<bool> updateVectorImage(EditorHost host, String id, EditorElement newSrc) async {
  final baked = await bakeVectorToImage(host, newSrc);
  if (baked == null) return false;
  EditorElement? e;
  for (final x in host.project.elements) {
    if (x.id == id) e = x;
  }
  if (e == null) return false;
  host.checkpoint();
  EraserSessions.drop(id);
  ColorEraseSession.discard(id);
  e
    ..file = baked.file
    ..origFile = ''
    ..imgW = baked.imgW
    ..imgH = baked.imgH
    ..cropL = 0
    ..cropR = 0
    ..cropT = 0
    ..cropB = 0
    ..flipH = false
    ..flipV = false
    ..imgTurns = 0
    ..x = baked.x
    ..y = baked.y
    ..w = baked.w
    ..h = baked.h
    ..scale = 1;
  e.ext[kVecKey] = baked.ext[kVecKey];
  host.changed();
  ImageStore.retainOnly(referencedImagePaths(host.project, host.assets));
  return true;
}

/// Projects made before this change (and the default templates) still hold shape /
/// arrow layers. They are turned into picture layers once, looking exactly the
/// same, so every layer in the app has ONE editing system. No Undo step.
/// Returns true when something was converted.
Future<bool> convertVectorLayersToImages(EditorHost host) async {
  final ids = <String>[
    for (final e in host.project.elements)
      if (e.type == ElementType.shape || e.type == ElementType.arrow) e.id,
  ];
  var any = false;
  for (final id in ids) {
    final i = host.project.elements.indexWhere((x) => x.id == id);
    if (i < 0) continue;
    final old = host.project.elements[i];
    final img = await bakeVectorToImage(host, old);
    if (img == null) continue;
    // The project may have changed while the picture was being made.
    final j = host.project.elements.indexWhere((x) => x.id == id);
    if (j < 0) continue;
    img
      ..id = old.id
      ..name = old.name
      ..visible = old.visible
      ..locked = old.locked
      ..opacity = old.opacity
      ..blend = old.blend;
    host.project.elements[j] = img;
    any = true;
  }
  if (any) host.changed();
  return any;
}
