import 'package:flutter/material.dart';
import '../../core/models/project_model.dart';
import '../../core/services/project_service.dart';
import 'project_actions.dart';
import 'project_list.dart';
import '../../shared/icons/icons.dart';

/// "See All": every saved project in a grid, with duplicate / delete.
class AllProjectsPage extends StatefulWidget {
  const AllProjectsPage({super.key, required this.onOpen});

  /// Opens the editor for a project (the home screen owns navigation).
  final Future<void> Function(ProjectInfo) onOpen;

  @override
  State<AllProjectsPage> createState() => _AllProjectsPageState();
}

class _AllProjectsPageState extends State<AllProjectsPage> {
  List<ProjectInfo>? items;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final l = await ProjectService.history();
    PaintingBinding.instance.imageCache.clear();
    if (mounted) setState(() => items = l);
    if (await ProjectService.ensureThumbs(l) && mounted) {
      final fresh = await ProjectService.history();
      if (mounted) setState(() => items = fresh);
    }
  }

  @override
  Widget build(BuildContext context) {
    final list = items;
    return Scaffold(
      appBar: AppBar(
        leading: const AppBackButton(),
        scrolledUnderElevation: 0,
        surfaceTintColor: Colors.transparent,
        title: const Text('Project History', style: TextStyle(fontWeight: FontWeight.w700)),
      ),
      body: list == null
          ? const Center(child: CircularProgressIndicator())
          : list.isEmpty
              ? const Center(child: Text('No projects yet.'))
              : ProjectList(
                  items: list,
                  onOpen: (p) async {
                    await widget.onOpen(p);
                    _load();
                  },
                  onAction: (p, a) async {
                    if (await runProjectAction(context, p, a)) _load();
                  },
                ),
    );
  }
}
