import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/widgets/property_input.dart';
import '../editor/editor_controller.dart';
import 'layer_controller.dart';
import 'layer_edit_menu.dart';
import 'layer_thumb.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Bottom sheet listing all layers: live preview, drag to reorder, hide, lock,
/// delete, Edit popup, tick boxes for bulk delete / Merge / Group.
/// A group shows as ONE combined row (like a merged layer, but not merged);
/// tap its chevron to expand the members, Ungroup splits it back apart.
/// (Long-press a layer or group to rename it.)
void showLayerPanel(BuildContext context, EditorController c) {
  showModalBottomSheet(
    context: context,
    isScrollControlled: true,
    builder: (ctx) => _LayerSheet(c: c),
  );
}

class _LayerSheet extends StatefulWidget {
  const _LayerSheet({required this.c});
  final EditorController c;

  @override
  State<_LayerSheet> createState() => _LayerSheetState();
}

class _LayerSheetState extends State<_LayerSheet> {
  EditorController get c => widget.c;
  late final LayerController layers = LayerController(c);

  /// Layers ticked for bulk actions (UI only, never saved).
  final Set<String> _checked = {};
  String? _notice;
  bool _busy = false;

  /// Groups expanded in the list (UI only); groups start collapsed.
  final Set<String> _expanded = {};

  /// One display row: a single layer, a collapsed group, or a group member.
  /// [members] is set for group rows (stack order), [e] for layer rows.
  List<({EditorElement? e, List<EditorElement>? members, bool member})>
  _rows() {
    final out =
        <({EditorElement? e, List<EditorElement>? members, bool member})>[];
    final seen = <String>{};
    for (final e in c.project.elements.reversed) {
      final gid = groupIdOf(e);
      if (gid == null) {
        out.add((e: e, members: null, member: false));
      } else if (seen.add(gid)) {
        final members = groupMembers(c.project, e);
        out.add((e: null, members: members, member: false));
        if (_expanded.contains(gid)) {
          for (final m in members.reversed) {
            out.add((e: m, members: null, member: true));
          }
        }
      }
    }
    return out;
  }

  void _reorderRows(int oldI, int newI) {
    final rows = _rows();
    if (newI > oldI) newI -= 1;
    final moved = rows.removeAt(oldI);
    rows.insert(newI, moved);
    // Flatten back to element order (display is top-first, stack bottom-first).
    final display = <EditorElement>[];
    for (final r in rows) {
      if (r.members != null) {
        if (!_expanded.contains(groupIdOf(r.members!.first))) {
          display.addAll(r.members!.reversed);
        }
      } else if (r.e != null) {
        display.add(r.e!);
      }
    }
    c.checkpoint();
    // A member dragged away from its group leaves the group.
    final me = moved.e;
    if (moved.member && me != null) {
      final gid = groupIdOf(me);
      final idx = display.indexWhere((e) => e.id == me.id);
      final near = [idx - 1, idx + 1]
          .where((i) => i >= 0 && i < display.length)
          .any((i) => groupIdOf(display[i]) == gid);
      if (!near) {
        me.ext.remove('grp');
        me.ext.remove('grpName');
      }
    }
    c.project.elements = display.reversed.toList();
    c.changed();
  }

  List<String> _checkedInOrder() => c.project.elements
      .where((e) => _checked.contains(e.id))
      .map((e) => e.id)
      .toList();

  void _toggleChecked(String id, bool on) => setState(() {
    _notice = null;
    if (on) {
      _checked.add(id);
    } else {
      _checked.remove(id);
    }
  });

  void _toggleAll(int total) => setState(() {
    _notice = null;
    if (_checked.length == total) {
      _checked.clear();
    } else {
      _checked
        ..clear()
        ..addAll(c.project.elements.map((e) => e.id));
    }
  });

  Future<void> _rename(BuildContext ctx, EditorElement e) async {
    final t = await askText(ctx, 'Layer name', e.name);
    if (t != null) layers.rename(e.id, t);
  }

  Future<void> _merge(BuildContext ctx) async {
    final ids = _checkedInOrder();
    final why = layers.mergeBlocker(ids);
    if (why != null) {
      setState(() => _notice = why);
      return;
    }
    final ok = await showDialog<bool>(
      context: ctx,
      builder: (dctx) => AlertDialog(
        title: const Text('Confirmation'),
        content: const Text(
          'Are you sure you want to merge the selected objects?',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dctx, false),
            child: const Text('CANCEL'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(dctx, true),
            child: const Text('OK'),
          ),
        ],
      ),
    );
    if (ok != true || !mounted) return;
    setState(() {
      _busy = true;
      _notice = null;
    });
    final merged = await layers.merge(ids);
    if (!mounted) return;
    setState(() {
      _busy = false;
      if (merged != null) {
        _checked.clear();
      } else {
        _notice =
            'Could not merge — there may be no visible part inside the canvas';
      }
    });
  }

  void _deleteChecked() {
    final ids = _checkedInOrder();
    setState(() {
      _notice = null;
      _checked.clear();
    });
    layers.removeMany(ids);
  }

  Future<void> _openEditMenu(BuildContext cellCtx, EditorElement e) async {
    final box = cellCtx.findRenderObject() as RenderBox?;
    if (box == null) return;
    final anchor = box.localToGlobal(Offset.zero) & box.size;
    final item = await showLayerEditMenu(cellCtx, anchor, layerMenuItems(e));
    if (item == null || !mounted) return;
    if (item.id == 'group' && groupMembers(c.project, e).length > 1) {
      layers.ungroup(e); // Ungroup stays in the Layers panel
      setState(() => _notice = 'Ungrouped');
      return;
    }
    if (isDirectLayerAction(item.id)) {
      switch (item.id) {
        case 'copy':
          layers.duplicate(e.id);
        case 'center':
          layers.centerOnCanvas(e.id);
        case 'flip_h':
          layers.flip(e.id, horizontal: true);
        case 'flip_v':
          layers.flip(e.id, horizontal: false);
        case 'to_front':
          layers.moveLayer(e.id, 1 << 20);
        case 'to_back':
          layers.moveLayer(e.id, -(1 << 20));
      }
      return;
    }
    // Needs the editor's own panel / dialog: close the list, open the tool.
    Navigator.pop(context);
    c.openTool(e.id, item.id);
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: c,
      builder: (ctx, _) {
        _checked.removeWhere(
          (id) => !c.project.elements.any((e) => e.id == id),
        );
        final list = c.project.elements.reversed.toList();
        final rows = _rows();
        final cs = Theme.of(ctx).colorScheme;
        return SafeArea(
          child: SizedBox(
            height: MediaQuery.of(ctx).size.height * 0.6,
            child: Column(
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 4, 8, 0),
                  child: Row(
                    children: [
                      const Text(
                        'Layers',
                        style: TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const Spacer(),
                      if (list.isNotEmpty)
                        TextButton(
                          onPressed: () => _toggleAll(list.length),
                          child: Text(
                            _checked.length == list.length
                                ? 'Deselect All'
                                : 'Select All',
                          ),
                        ),
                    ],
                  ),
                ),
                if (_checked.isNotEmpty) _bulkBar(ctx, cs),
                if (_busy) const LinearProgressIndicator(minHeight: 2),
                if (_notice != null)
                  Container(
                    width: double.infinity,
                    color: cs.errorContainer,
                    padding: const EdgeInsets.symmetric(
                      horizontal: 16,
                      vertical: 8,
                    ),
                    child: Text(
                      _notice!,
                      style: TextStyle(
                        fontSize: 13,
                        color: cs.onErrorContainer,
                      ),
                    ),
                  ),
                Expanded(
                  child: list.isEmpty
                      ? const Center(child: Text('No layers'))
                      : ReorderableListView.builder(
                          buildDefaultDragHandles: false,
                          itemCount: rows.length,
                          onReorder: _reorderRows,
                          itemBuilder: (ctx, i) => rows[i].members != null
                              ? _groupRow(ctx, rows[i].members!, i, cs)
                              : _row(
                                  ctx,
                                  rows[i].e!,
                                  i,
                                  cs,
                                  member: rows[i].member,
                                ),
                        ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }

  Widget _bulkBar(BuildContext ctx, ColorScheme cs) {
    final n = _checked.length;
    return Container(
      color: cs.primaryContainer,
      padding: const EdgeInsets.symmetric(horizontal: 4),
      child: Row(
        children: [
          IconButton(
            tooltip: 'Clear selection',
            icon: const AppIcon(AppIcons.close),
            onPressed: _busy ? null : () => setState(() => _checked.clear()),
          ),
          Text(
            '$n selected',
            style: TextStyle(
              fontWeight: FontWeight.w600,
              color: cs.onPrimaryContainer,
            ),
          ),
          const Spacer(),
          TextButton.icon(
            onPressed: (_busy || n < 2)
                ? null
                : () {
                    final name = layers.groupLayers(_checkedInOrder());
                    setState(() {
                      _checked.clear();
                      _notice = name == null ? null : '$name created';
                    });
                  },
            icon: const AppIcon(AppIcons.group),
            label: const Text('Group'),
          ),
          if (c.project.elements.any(
            (e) => _checked.contains(e.id) && groupIdOf(e) != null,
          ))
            TextButton.icon(
              onPressed: _busy
                  ? null
                  : () {
                      for (final e in c.project.elements.toList()) {
                        if (_checked.contains(e.id)) layers.ungroup(e);
                      }
                      setState(() {
                        _checked.clear();
                        _notice = 'Ungrouped';
                      });
                    },
              icon: const AppIcon(AppIcons.unlink),
              label: const Text('Ungroup'),
            ),
          TextButton.icon(
            onPressed: (_busy || n < 2) ? null : () => _merge(ctx),
            icon: const AppIcon(AppIcons.merge),
            label: const Text('Merge'),
          ),
          IconButton(
            tooltip: 'Delete selected layers',
            icon: const AppIcon(AppIcons.trash),
            onPressed: _busy ? null : _deleteChecked,
          ),
        ],
      ),
    );
  }

  /// A group as ONE combined row (like Merge, but the layers stay separate).
  Widget _groupRow(
    BuildContext ctx,
    List<EditorElement> members,
    int index,
    ColorScheme cs,
  ) {
    final top = members.last;
    final gid = groupIdOf(top)!;
    final expanded = _expanded.contains(gid);
    final checked = members.every((m) => _checked.contains(m.id));
    final current = members.any((m) => m.id == c.selectedId);
    final anyVisible = members.any((m) => m.visible);
    final allLocked = members.every((m) => m.locked);

    Widget cell(AppIconData icon, VoidCallback? onTap, {String? tip}) =>
        Expanded(
          child: Tooltip(
            message: tip ?? '',
            child: InkWell(
              onTap: onTap,
              child: Center(child: AppIcon(icon)),
            ),
          ),
        );

    Future<void> rename() async {
      final t = await askText(ctx, 'Group name', groupNameOf(top) ?? 'Group');
      if (t != null) layers.renameGroup(top, t);
    }

    return Container(
      key: ValueKey('grp-$gid'),
      height: 72,
      margin: const EdgeInsets.fromLTRB(8, 3, 8, 3),
      decoration: BoxDecoration(
        color: checked
            ? cs.primaryContainer
            : cs.secondaryContainer.withValues(alpha: 0.55),
        border: Border.all(
          color: checked ? cs.primary : cs.outlineVariant,
          width: checked ? 2 : 1,
        ),
      ),
      child: Stack(
        children: [
          Row(
            children: [
              ReorderableDragStartListener(
                index: index,
                child: SizedBox(
                  width: 34,
                  height: double.infinity,
                  child: Center(
                    child: CustomPaint(
                      size: const Size(14, 40),
                      painter: _DotsPainter(cs.outline),
                    ),
                  ),
                ),
              ),
              SizedBox(
                width: 36,
                child: Center(
                  child: Checkbox(
                    value: checked,
                    materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    visualDensity: VisualDensity.compact,
                    onChanged: (v) => setState(() {
                      _notice = null;
                      for (final m in members) {
                        if (v ?? false) {
                          _checked.add(m.id);
                        } else {
                          _checked.remove(m.id);
                        }
                      }
                    }),
                  ),
                ),
              ),
              // Stacked thumbnails: one combined entry for the whole group.
              InkWell(
                onTap: () => c.selectLayer(top.id),
                onLongPress: rename,
                child: Opacity(
                  opacity: anyVisible ? 1 : 0.4,
                  child: SizedBox(
                    width: 64,
                    height: 64,
                    child: Stack(
                      children: [
                        Positioned(
                          left: 10,
                          top: 10,
                          child: LayerThumb(
                            element: members.first,
                            assetsDir: c.assets,
                          ),
                        ),
                        Positioned(
                          left: 0,
                          top: 0,
                          child: LayerThumb(element: top, assetsDir: c.assets),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              Expanded(
                child: InkWell(
                  onTap: () => c.selectLayer(top.id),
                  onLongPress: rename,
                  child: Padding(
                    padding: const EdgeInsets.only(left: 8),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            AppIcon(
                              AppIcons.group,
                              size: 16,
                              color: cs.onSecondaryContainer,
                            ),
                            const SizedBox(width: 5),
                            Flexible(
                              child: Text(
                                groupNameOf(top) ?? 'Group',
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                  fontSize: 14,
                                ),
                              ),
                            ),
                          ],
                        ),
                        Text(
                          '${members.length} layers',
                          style: TextStyle(
                            fontSize: 12,
                            color: cs.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              IconButton(
                tooltip: expanded ? 'Collapse group' : 'Expand group',
                icon: AppIcon(
                  expanded ? AppIcons.chevronUp : AppIcons.chevronDown,
                ),
                onPressed: () => setState(() {
                  if (expanded) {
                    _expanded.remove(gid);
                  } else {
                    _expanded.add(gid);
                  }
                }),
              ),
              Container(
                width: 84,
                decoration: BoxDecoration(
                  border: Border(left: BorderSide(color: cs.outlineVariant)),
                ),
                child: Column(
                  children: [
                    Expanded(
                      child: Row(
                        children: [
                          cell(
                            allLocked ? AppIcons.lock : AppIcons.unlock,
                            () => layers.toggleGroupLock(top),
                            tip: 'Lock group',
                          ),
                          cell(AppIcons.unlink, () {
                            layers.ungroup(top);
                            setState(() => _notice = 'Ungrouped');
                          }, tip: 'Ungroup'),
                        ],
                      ),
                    ),
                    Divider(height: 1, thickness: 1, color: cs.outlineVariant),
                    Expanded(
                      child: Row(
                        children: [
                          cell(
                            anyVisible ? AppIcons.eye : AppIcons.eyeOff,
                            () => layers.toggleGroupVisible(top),
                            tip: 'Show / Hide group',
                          ),
                          cell(
                            AppIcons.trash,
                            () => layers.removeMany(members.map((m) => m.id)),
                            tip: 'Delete group',
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          if (current)
            const Positioned(
              left: 0,
              right: 0,
              bottom: 0,
              height: 3,
              child: ColoredBox(color: AppColors.blue),
            ),
        ],
      ),
    );
  }

  Widget _row(
    BuildContext ctx,
    EditorElement e,
    int index,
    ColorScheme cs, {
    bool member = false,
  }) {
    final checked = _checked.contains(e.id);
    final current = e.id == c.selectedId;
    final iconColor = cs.onSurfaceVariant;

    Widget cell(AppIconData icon, VoidCallback? onTap, {String? tip}) =>
        Expanded(
          child: Tooltip(
            message: tip ?? '',
            child: InkWell(
              onTap: onTap,
              child: Center(
                child: AppIcon(
                  icon,
                  color: onTap == null
                      ? AppColors.iconFor(
                          Theme.of(context).brightness,
                        ).withValues(alpha: 0.35)
                      : null,
                ),
              ),
            ),
          ),
        );

    return Container(
      key: ValueKey(e.id),
      height: 72,
      margin: EdgeInsets.fromLTRB(member ? 36 : 8, 3, 8, 3),
      decoration: BoxDecoration(
        // ticked rows are clearly different from the others
        color: checked
            ? cs.primaryContainer
            : cs.surfaceContainerHighest.withOpacity(0.5),
        border: Border.all(
          color: checked ? cs.primary : cs.outlineVariant,
          width: checked ? 2 : 1,
        ),
      ),
      child: Stack(
        children: [
          Row(
            children: [
              ReorderableDragStartListener(
                index: index,
                child: SizedBox(
                  width: 34,
                  height: double.infinity,
                  child: Center(
                    child: CustomPaint(
                      size: const Size(14, 40),
                      painter: _DotsPainter(cs.outline),
                    ),
                  ),
                ),
              ),
              SizedBox(
                width: 36,
                child: Center(
                  child: Checkbox(
                    value: checked,
                    materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    visualDensity: VisualDensity.compact,
                    onChanged: (v) => _toggleChecked(e.id, v ?? false),
                  ),
                ),
              ),
              InkWell(
                onTap: () => c.selectLayer(e.id),
                onLongPress: () => _rename(ctx, e),
                child: Opacity(
                  opacity: e.visible ? 1 : 0.4,
                  child: LayerThumb(element: e, assetsDir: c.assets),
                ),
              ),
              Expanded(
                child: InkWell(
                  onTap: () => c.selectLayer(e.id),
                  onLongPress: () => _rename(ctx, e),
                  child: const SizedBox.expand(),
                ),
              ),
              Container(
                width: 84,
                decoration: BoxDecoration(
                  border: Border(left: BorderSide(color: cs.outlineVariant)),
                ),
                child: Column(
                  children: [
                    Expanded(
                      child: Row(
                        children: [
                          cell(
                            e.locked ? AppIcons.lock : AppIcons.unlock,
                            () => layers.toggleLock(e),
                            tip: 'Lock',
                          ),
                          Builder(
                            // Edit stays enabled for a locked layer too.
                            builder: (cellCtx) => cell(
                              AppIcons.edit,
                              () => _openEditMenu(cellCtx, e),
                              tip: 'Edit',
                            ),
                          ),
                        ],
                      ),
                    ),
                    Divider(height: 1, thickness: 1, color: cs.outlineVariant),
                    Expanded(
                      child: Row(
                        children: [
                          cell(
                            e.visible ? AppIcons.eye : AppIcons.eyeOff,
                            () => layers.toggleVisible(e),
                            tip: 'Show / Hide',
                          ),
                          cell(
                            AppIcons.trash,
                            () => layers.remove(e.id),
                            tip: 'Delete',
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          if (current)
            const Positioned(
              left: 0,
              right: 0,
              bottom: 0,
              height: 3,
              child: ColoredBox(color: AppColors.blue),
            ),
        ],
      ),
    );
  }
}

/// The 2 x 4 grip dots on the left of a layer row (drag handle).
class _DotsPainter extends CustomPainter {
  _DotsPainter(this.color);
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final p = Paint()..color = color;
    for (var r = 0; r < 4; r++) {
      for (var col = 0; col < 2; col++) {
        canvas.drawCircle(
          Offset(3 + col * 8.0, 4 + r * (size.height - 8) / 3),
          2.2,
          p,
        );
      }
    }
  }

  @override
  bool shouldRepaint(covariant _DotsPainter old) => old.color != color;
}
