import 'package:flutter/material.dart';
import '../../core/models/project_model.dart';
import 'project_actions.dart';
import '../../shared/icons/icons.dart';
import '../../shared/widgets/file_thumb.dart';

/// Two-column list of saved projects. Actions are reported through callbacks.
class ProjectList extends StatelessWidget {
  const ProjectList({
    super.key,
    required this.items,
    required this.onOpen,
    required this.onAction,
  });

  final List<ProjectInfo> items;
  final void Function(ProjectInfo) onOpen;
  final void Function(ProjectInfo, ProjectMenuAction) onAction;

  static String ago(DateTime t) {
    final d = DateTime.now().difference(t);
    if (d.inMinutes < 1) return 'Just now';
    if (d.inMinutes < 60) return '${d.inMinutes} min ago';
    if (d.inHours < 24) return '${d.inHours} h ago';
    return '${d.inDays} d ago';
  }

  @override
  Widget build(BuildContext context) {
    // Two columns; every card is as tall as its design needs, so the preview
    // fills the card completely (no grey bars, no border, no inner margin).
    final left = <Widget>[], right = <Widget>[];
    for (var i = 0; i < items.length; i++) {
      (i.isEven ? left : right).add(Padding(
        padding: const EdgeInsets.only(bottom: 12),
        child: _card(items[i]),
      ));
    }
    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(12, 12, 12, 90),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(child: Column(children: left)),
          const SizedBox(width: 12),
          Expanded(child: Column(children: right)),
        ],
      ),
    );
  }

  Widget _card(ProjectInfo p) {
    return Card(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: () => onOpen(p),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            FileThumb(
              path: p.thumb,
              version: '${p.updated.millisecondsSinceEpoch}_${p.thumbStamp}',
              placeholder: const AspectRatio(
                aspectRatio: 1,
                child: Center(child: AppIcon(AppIcons.image)),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(10, 6, 0, 6),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(p.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                        Text(ago(p.updated), style: const TextStyle(fontSize: 11)),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: p.saved ? 'Saved' : 'Save project',
                    visualDensity: VisualDensity.compact,
                    padding: EdgeInsets.zero,
                    constraints: const BoxConstraints(minWidth: 32, minHeight: 32),
                    icon: AppIcon(p.saved ? AppIcons.bookmarkFilled : AppIcons.bookmarkAdd),
                    onPressed: () => onAction(p, ProjectMenuAction.toggleSave),
                  ),
                  PopupMenuButton<ProjectMenuAction>(
                    icon: const AppIcon(AppIcons.moreVertical),
                    onSelected: (v) => onAction(p, v),
                    itemBuilder: (_) => projectMenuItems(p.saved),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
