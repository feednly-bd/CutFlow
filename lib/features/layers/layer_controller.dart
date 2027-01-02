import 'dart:ui' show Rect;
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/element_bounds.dart';
import '../../core/utils/id_generator.dart';
import '../editor/editor_controller.dart';
import 'layer_geometry.dart';
import 'layer_merge.dart';

/// Layer operations: delete, duplicate, reorder, rename, visibility, lock,
/// centre, flip, bulk delete and merge.
class LayerController {
  LayerController(this.c);
  final EditorController c;

  void remove(String id) {
    c.checkpoint();
    c.project.elements.removeWhere((e) => e.id == id);
    if (c.selectedId == id) c.selectedId = null;
    c.changed();
  }

  void duplicate(String id) {
    final i = c.project.elements.indexWhere((e) => e.id == id);
    if (i < 0) return;
    final src = c.project.elements[i];
    final n = EditorElement.fromJson(src.toJson());
    n.id = uid();
    // Every copy lands in the same place: the top-left corner of the canvas
    // (its visible box, rotation and scale included, touches that corner).
    final b = elementCanvasExtent(n);
    n.x = -b.left;
    n.y = -b.top;
    c.checkpoint();
    c.project.elements.insert(i + 1, n);
    c.selectedId = n.id;
    c.changed();
  }

  void moveLayer(String id, int delta) {
    final l = c.project.elements;
    final i = l.indexWhere((e) => e.id == id);
    if (i < 0) return;
    final j = (i + delta).clamp(0, l.length - 1).toInt();
    if (j == i) return;
    c.checkpoint();
    final e = l.removeAt(i);
    l.insert(j, e);
    c.changed();
  }

  /// Reorders from the layers list (shown top layer first).
  void reorder(int oldI, int newI) {
    if (newI > oldI) newI -= 1;
    final d = c.project.elements.reversed.toList();
    final e = d.removeAt(oldI);
    d.insert(newI, e);
    c.checkpoint();
    c.project.elements = d.reversed.toList();
    c.changed();
  }

  void rename(String id, String name) {
    for (final e in c.project.elements) {
      if (e.id == id) {
        c.checkpoint();
        e.name = name;
        c.changed();
        return;
      }
    }
  }

  void toggleVisible(EditorElement e) {
    c.checkpoint();
    e.visible = !e.visible;
    c.changed();
  }

  void toggleLock(EditorElement e) {
    c.checkpoint();
    e.locked = !e.locked;
    // Locking drops the selection at once: no outline, handles or toolbar.
    if (e.locked && c.selectedId == e.id) c.selectedId = null;
    c.changed();
  }

  /// Deletes several layers as ONE undo step.
  void removeMany(Iterable<String> ids) {
    final set = ids.toSet();
    if (!c.project.elements.any((e) => set.contains(e.id))) return;
    c.checkpoint();
    c.project.elements.removeWhere((e) => set.contains(e.id));
    if (set.contains(c.selectedId)) c.selectedId = null;
    c.changed();
  }

  /// Puts the layer's visible box in the middle of the canvas (both axes).
  void centerOnCanvas(String id) {
    for (final e in c.project.elements) {
      if (e.id != id) continue;
      final h = alignedCenter(
        e,
        PositionAnchor.hCenter,
        c.project.cw,
        c.project.ch,
      );
      final v = alignedCenter(
        e,
        PositionAnchor.vCenter,
        c.project.cw,
        c.project.ch,
      );
      c.checkpoint();
      e.x = h.dx;
      e.y = v.dy;
      c.changed();
      return;
    }
  }

  /// Mirrors a picture layer.
  static bool canFlip(EditorElement e) =>
      e.type == ElementType.image ||
      e.type == ElementType.arrow ||
      e.type == ElementType.bezier ||
      e.type == ElementType.draw;

  void flip(String id, {required bool horizontal}) {
    for (final e in c.project.elements) {
      if (e.id != id || !canFlip(e)) continue;
      c.checkpoint();
      if (horizontal) {
        e.flipH = !e.flipH;
      } else {
        e.flipV = !e.flipV;
      }
      c.changed();
      return;
    }
  }

  /// Why [ids] cannot be merged (shown to the user), or null when they can.
  String? mergeBlocker(Iterable<String> ids) =>
      mergeBlockReason(c.project.elements, ids.toSet());

  /// Merges [ids] into one layer (see [mergeLayers]); null = nothing changed.
  Future<EditorElement?> merge(Iterable<String> ids) => mergeLayers(c, ids);

  // ───────────────────────── Layer grouping ─────────────────────────
  // Photoshop-style: members keep their own layers (fully editable), they
  // just carry the same group id in ext['grp'] (+ name in ext['grpName']),
  // sit together in the stack, and move / resize / rotate as one.

  /// Groups [ids] into one group (one Undo step). Returns the group name,
  /// or null when fewer than two layers were given.
  String? groupLayers(Iterable<String> ids) {
    final set = ids.toSet();
    final members = c.project.elements
        .where((e) => set.contains(e.id))
        .toList();
    if (members.length < 2) return null;
    c.checkpoint();
    final existing = <String>{
      for (final e in c.project.elements)
        if (groupNameOf(e) != null) groupNameOf(e)!,
    };
    var n = 1;
    while (existing.contains('Group $n')) {
      n++;
    }
    final name = 'Group $n';
    final gid = uid();
    for (final e in members) {
      e.ext['grp'] = gid;
      e.ext['grpName'] = name;
    }
    // Members sit together in the stack, at the topmost member's place.
    final rest = c.project.elements.where((e) => !set.contains(e.id)).toList();
    var at = 0;
    for (var i = 0; i < c.project.elements.length; i++) {
      if (set.contains(c.project.elements[i].id)) at = i;
    }
    final insertAt = at - (members.length - 1);
    rest.insertAll(insertAt.clamp(0, rest.length).toInt(), members);
    c.project.elements = rest;
    c.selectedId = members.last.id;
    c.changed();
    return name;
  }

  /// Copies the whole group of [e] as a new group (one Undo step). Like
  /// [duplicate], the copy lands in the top-left corner of the canvas.
  void duplicateGroup(EditorElement e) {
    final members = groupMembers(c.project, e);
    final bounds = groupBounds(members);
    final names = {for (final x in c.project.elements) groupNameOf(x)};
    var n = 1;
    while (names.contains('Group $n')) {
      n++;
    }
    final gid = uid();
    final copies = [
      for (final m in members)
        EditorElement.fromJson(m.toJson())
          ..id = uid()
          ..x = m.x - bounds.left
          ..y = m.y - bounds.top
          // fromJson already made the copy its own data; only the group changes
          ..ext['grp'] = gid
          ..ext['grpName'] = 'Group $n',
    ];
    c.checkpoint();
    final at = c.project.elements.indexOf(members.last);
    c.project.elements.insertAll(at + 1, copies);
    c.selectedId = copies[members.indexWhere((m) => m.id == e.id)].id;
    c.changed();
  }

  /// Locks every member of [e]'s group (never unlocks), as one Undo step.
  void lockGroup(EditorElement e) {
    final members = groupMembers(c.project, e);
    c.checkpoint();
    for (final m in members) {
      m.locked = true;
    }
    if (members.any((m) => m.id == c.selectedId)) c.selectedId = null;
    c.changed();
  }

  /// Puts [e], or its whole group (kept together), in the middle of the canvas.
  void centerWithGroup(EditorElement e) {
    final members = groupMembers(c.project, e).where((m) => !m.locked).toList();
    if (members.length < 2) {
      centerOnCanvas(e.id);
      return;
    }
    final center = groupBounds(members).center;
    final dx = c.project.cw / 2 - center.dx;
    final dy = c.project.ch / 2 - center.dy;
    c.checkpoint();
    for (final m in members) {
      m.x += dx;
      m.y += dy;
    }
    c.changed();
  }

  /// Moves [e], or its whole group (order kept), to the top or bottom of the stack.
  void moveWithGroup(EditorElement e, {required bool toFront}) {
    final members = groupMembers(c.project, e);
    final ids = {for (final m in members) m.id};
    final rest = c.project.elements.where((x) => !ids.contains(x.id)).toList();
    final next = toFront ? [...rest, ...members] : [...members, ...rest];
    var same = true;
    for (var i = 0; i < next.length; i++) {
      if (!identical(next[i], c.project.elements[i])) same = false;
    }
    if (same) return;
    c.checkpoint();
    c.project.elements = next;
    c.changed();
  }

  /// Shows/hides every member of [e]'s group together (one Undo step).
  void toggleGroupVisible(EditorElement e) {
    final members = groupMembers(c.project, e);
    final show = members.every((m) => !m.visible);
    c.checkpoint();
    for (final m in members) {
      m.visible = show;
    }
    c.changed();
  }

  /// Locks/unlocks every member of [e]'s group together (one Undo step).
  void toggleGroupLock(EditorElement e) {
    final members = groupMembers(c.project, e);
    final lock = members.every((m) => !m.locked);
    c.checkpoint();
    for (final m in members) {
      m.locked = lock;
    }
    if (lock && members.any((m) => m.id == c.selectedId)) c.selectedId = null;
    c.changed();
  }

  /// Renames [e]'s group (one Undo step).
  void renameGroup(EditorElement e, String name) {
    if (name.trim().isEmpty) return;
    c.checkpoint();
    for (final m in groupMembers(c.project, e)) {
      m.ext['grpName'] = name.trim();
    }
    c.changed();
  }

  /// Ungroups the group [e] belongs to (one Undo step). Layers stay as they are.
  bool ungroup(EditorElement e) {
    final members = groupMembers(c.project, e);
    if (members.length < 2) return false;
    c.checkpoint();
    for (final m in members) {
      m.ext.remove('grp');
      m.ext.remove('grpName');
    }
    c.changed();
    return true;
  }
}

/// Group id of [e], or null when it is not grouped.
String? groupIdOf(EditorElement e) {
  final v = e.ext['grp'];
  return v is String && v.isNotEmpty ? v : null;
}

/// Group name of [e] ("Group 1"), or null when it is not grouped.
String? groupNameOf(EditorElement e) {
  if (groupIdOf(e) == null) return null;
  final v = e.ext['grpName'];
  return v is String && v.isNotEmpty ? v : 'Group';
}

/// Every member of [e]'s group in stack order (just [e] when ungrouped).
List<EditorElement> groupMembers(Project p, EditorElement e) {
  final gid = groupIdOf(e);
  if (gid == null) return [e];
  return p.elements.where((x) => groupIdOf(x) == gid).toList();
}

/// Canvas bounds of one layer (its visible box, rotation included).
Rect elementCanvasBounds(EditorElement e) {
  final b = elementCanvasExtent(e);
  return Rect.fromLTRB(
    e.x + b.left,
    e.y + b.top,
    e.x + b.right,
    e.y + b.bottom,
  );
}

/// Combined canvas bounds of [members].
Rect groupBounds(List<EditorElement> members) {
  var r = elementCanvasBounds(members.first);
  for (final e in members.skip(1)) {
    r = r.expandToInclude(elementCanvasBounds(e));
  }
  return r;
}

/// Layers a marquee [rect] (canvas units) selects: every visible layer whose
/// box touches the marked area. Locked layers are left out.
List<EditorElement> layersInMarquee(Project p, Rect rect) => [
  for (final e in p.elements)
    if (e.visible && !e.locked && elementCanvasBounds(e).overlaps(rect)) e,
];
